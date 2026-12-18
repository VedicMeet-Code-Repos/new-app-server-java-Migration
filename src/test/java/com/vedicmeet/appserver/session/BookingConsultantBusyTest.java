package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static com.vedicmeet.appserver.session.BookingCommitFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Node production 97c7dd7+: CONSULTANT_BUSY (409) for remedy calls and remedy-aware duplicate-waitlist check. */
class BookingConsultantBusyTest {
    Rig r;

    @BeforeEach void setup() { r = new Rig(); }
    @AfterEach void cleanup() { r.close(); }

    private Document remedy(String status, String mode, Date createdAt, String userId) {
        return new Document("_id", new org.bson.types.ObjectId())
                .append("user_id", userId).append("consultant_id", CONSULTANT.toHexString())
                .append("status", status).append("used_for", "remedy_session")
                .append("session_info", new Document("mode", mode)).append("createdAt", createdAt);
    }

    private String otherUser() { return new org.bson.types.ObjectId().toHexString(); }

    @Test void remedyAudioInProgressMakesConsultantBusyBeforeAnyThreadIsCreated() {
        r.rows(Collections.WAITLISTS).add(remedy("progress", "audio", r.now(), otherUser()));
        SessionBookingService.ConsultantBusyException busy = assertThrows(
                SessionBookingService.ConsultantBusyException.class,
                () -> r.service.book(r.user(), r.request()));
        assertEquals("Consultant is busy on another session. Please be patient or connect with another consultant.",
                busy.getMessage());
        verifyNoInteractions(r.outbox);
        verify(r.chat, never()).createThread(anyMap());
        assertEquals(1, r.rows(Collections.WAITLISTS).size());
    }

    @Test void remedyVideoInitiatedAlsoMakesConsultantBusy() {
        r.rows(Collections.WAITLISTS).add(remedy("initiated", "video", r.now(), otherUser()));
        assertThrows(SessionBookingService.ConsultantBusyException.class,
                () -> r.service.book(r.user(), r.request()));
    }

    @Test void remedyOlderThanFourHoursDoesNotBlock() {
        Date old = new Date(r.now().getTime() - 4L * 60 * 60 * 1000 - 1000);
        r.rows(Collections.WAITLISTS).add(remedy("progress", "audio", old, otherUser()));
        assertEquals("waiting", r.service.book(r.user(), r.request()).data().get("status"));
    }

    @Test void remedyChatOrNonActiveRowDoesNotBlock() {
        r.rows(Collections.WAITLISTS).add(remedy("progress", "chat", r.now(), otherUser()));
        r.rows(Collections.WAITLISTS).add(remedy("waiting", "audio", r.now(), otherUser()));
        assertEquals("waiting", r.service.book(r.user(), r.request()).data().get("status"));
    }

    @Test void usersOwnWaitingRemedyRowDoesNotCountAsActiveWaitlist() {
        r.rows(Collections.WAITLISTS).add(remedy("waiting", "chat", r.now(), USER.toHexString()));
        assertFalse(r.store.hasActiveWaitlist(USER.toHexString()) );
    }

    @Test void usersOwnInitiatedOrProgressRemedyRowStillCountsAsActive() {
        r.rows(Collections.WAITLISTS).add(remedy("initiated", "chat", r.now(), USER.toHexString()));
        assertTrue(r.store.hasActiveWaitlist(USER.toHexString()));
    }

    @Test void nonRemedyRowsKeepBlockingAtEveryActiveStatus() {
        for (String status : new String[]{"waiting", "blocked", "missed", "progress", "initiated"}) {
            r.rows(Collections.WAITLISTS).clear();
            r.rows(Collections.WAITLISTS).add(r.waitlist().append("status", status));
            assertTrue(r.store.hasActiveWaitlist(USER.toHexString()), status);
        }
    }
}
