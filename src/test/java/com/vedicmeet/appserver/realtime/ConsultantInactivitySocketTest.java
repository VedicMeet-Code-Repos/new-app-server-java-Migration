package com.vedicmeet.appserver.realtime;

import com.vedicmeet.appserver.call.CallCompletionService;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Node 5c7e44d sockets/namespaces/app.js: end_call endReason, get-session-details and the two inactivity relays. */
class ConsultantInactivitySocketTest {
    private static final String USER = "507f1f77bcf86cd799439011";
    private static final String CONS = "507f1f77bcf86cd799439012";
    private static final String WAIT = "507f1f77bcf86cd799439013";

    // ---- end_call ------------------------------------------------------------------------------------------

    static class Backend extends CallSocketDispatcherTest.Fake {
        Document master;
        long completed;
        String endReason;
        double noResponseSeconds;
        @Override public Document masterChatControl() { return master; }
        @Override public long completedPrivateCount(String userId) { return completed; }
        @Override public Object handleCallTimeout(Document row, String cs, String by, String reason, double seconds) {
            endReason = reason; noResponseSeconds = seconds; return "NO_RESPONSE_SETTLED";
        }
    }

    private static Document privateCall(long startedMillisAgo) {
        return new Document("_id", "W").append("used_for", "private_call").append("status", "progress")
                .append("user_id", "U1").append("consultant_id", "C1")
                .append("timeLap", new Document("startTime", new Date(System.currentTimeMillis() - startedMillisAgo)));
    }

    @Test void consultantNoResponseEndIsHonouredForAnEligiblePrivateCall() {
        Backend b = new Backend();
        b.actorWaitlist = privateCall(40_000);
        var ack = new CallSocketDispatcher(b).endCall(CallSocketDispatcher.CONSULTANT, "C1", "W", 0,
                "consultant_no_response_35s", 35);
        assertTrue(ack.success);
        assertEquals("consultant_no_response_35s", b.endReason);
        assertEquals(35, b.noResponseSeconds);
        assertNull(b.timeout, "the ordinary settlement path must not also run");
    }

    @Test void userCannotClaimTheConsultantNoResponseRefund() {
        Backend b = new Backend();
        b.actorWaitlist = privateCall(40_000);
        new CallSocketDispatcher(b).endCall(CallSocketDispatcher.USER, "U1", "W", 0, "consultant_no_response_35s", 35);
        assertNull(b.endReason);
        assertEquals("W|U1|C1|ended|user", b.timeout);
    }

    @Test void endReasonIsIgnoredOutsideTheEligibilityWindowOrCap() {
        Backend late = new Backend();
        late.master = new Document("consultantOnGoingSessionControlChatProps",
                new Document("applicableForFirstSeconds", 30));
        late.actorWaitlist = privateCall(60_000);
        new CallSocketDispatcher(late).endCall(CallSocketDispatcher.CONSULTANT, "C1", "W", 0, "consultant_no_response_35s", 35);
        assertNull(late.endReason, "60 s elapsed is outside the 30 s (+5 s slack) window");
        assertEquals("W|U1|C1|ended|consultant", late.timeout);

        Backend capped = new Backend();
        capped.master = new Document("consultantOnGoingSessionControlChatProps", new Document("maxConsultationCount", 1));
        capped.completed = 1;
        capped.actorWaitlist = privateCall(10_000);
        new CallSocketDispatcher(capped).endCall(CallSocketDispatcher.CONSULTANT, "C1", "W", 0, "consultant_no_response_35s", 35);
        assertNull(capped.endReason);
    }

    @Test void disconnectValidationUsesClientElapsedTimeOnlyBeforeTheCallStarted() {
        Backend b = new Backend();
        b.master = new Document("consultantOnGoingSessionControlChatProps", new Document("applicableForFirstSeconds", 30));
        b.actorWaitlist = new Document("_id", "W").append("used_for", "private_call").append("status", "progress")
                .append("user_id", "U1").append("consultant_id", "C1");
        new CallSocketDispatcher(b).endCall(CallSocketDispatcher.CONSULTANT, "C1", "W", 34, "consultant_no_response_35s", 35);
        assertEquals("consultant_no_response_35s", b.endReason, "34 s <= 30 + 5 s slack");
        Backend over = new Backend();
        over.master = b.master;
        over.actorWaitlist = b.actorWaitlist;
        new CallSocketDispatcher(over).endCall(CallSocketDispatcher.CONSULTANT, "C1", "W", 36, "consultant_no_response_35s", 35);
        assertNull(over.endReason);
    }

    @Test void legacyBackendsStillSettleOrdinarilyWhenNoReasonIsSent() {
        CallSocketDispatcherTest.Fake b = new CallSocketDispatcherTest.Fake();
        b.actorWaitlist = privateCall(1_000);
        assertTrue(new CallSocketDispatcher(b).endCall(CallSocketDispatcher.CONSULTANT, "C1", "W", 0).success);
        assertEquals("W|U1|C1|ended|consultant", b.timeout);
    }

    // ---- get-session-details + relays ------------------------------------------------------------------------

    private static Document waitlist(String usedFor, String status, long startedMillisAgo) {
        return new Document("_id", WAIT).append("user_id", USER).append("consultant_id", CONS)
                .append("used_for", usedFor).append("status", status)
                .append("timeLap", new Document("startTime", new Date(System.currentTimeMillis() - startedMillisAgo)));
    }

    private record Fixture(AppSocketSessionService service, AppSocketSessionStore store, CallCompletionService settlement) {}

    private Fixture fixture(Document waitlist, Document master, long completed) {
        AppSocketSessionStore store = mock(AppSocketSessionStore.class);
        CallCompletionService settlement = mock(CallCompletionService.class);
        var participants = new AppSocketSessionStore.Participants(waitlist, USER, CONS);
        when(store.participants(WAIT, Role.USER, USER)).thenReturn(participants);
        when(store.participants(WAIT, Role.CONSULTANT, CONS)).thenReturn(participants);
        when(store.masterChatControl()).thenReturn(master);
        when(store.completedPrivateCount(USER)).thenReturn(completed);
        when(store.sessionUser(USER)).thenReturn(new Document("name", "Asha"));
        when(store.sessionConsultant(CONS)).thenReturn(new Document("accountName", "Guru"));
        return new Fixture(new AppSocketSessionService(store, settlement), store, settlement);
    }

    @Test void sessionDetailsReportTheCompletedCountAndTheEvaluatedControl() {
        Fixture f = fixture(waitlist("private_call", "progress", 10_000), null, 2);
        var result = f.service.sessionDetails(Role.CONSULTANT, CONS, WAIT);
        Document session = (Document) result.get("sessionDetails");
        assertEquals(2L, session.get("completedPrivateConsultationsCount"));
        assertEquals(0, session.get("userTotalLifeTimeMinutesOfConsultation"));
        @SuppressWarnings("unchecked") var control = (java.util.Map<String, Object>) result.get("consultantOnGoingSessionControlChatProps");
        assertEquals(true, control.get("isEligible"));
        assertEquals(25L, control.get("maximumTime"));
        assertEquals(10L, control.get("graceSeconds"));
        assertEquals(2L, control.get("completedPrivateConsultationsCount"));
    }

    @Test void nonPrivateSessionsSkipTheCompletedCountQuery() {
        Fixture f = fixture(waitlist("session", "progress", 10_000), null, 5);
        var result = f.service.sessionDetails(Role.USER, USER, WAIT);
        assertEquals(0L, ((Document) result.get("sessionDetails")).get("completedPrivateConsultationsCount"));
        verify(f.store, never()).completedPrivateCount(anyString());
        @SuppressWarnings("unchecked") var control = (java.util.Map<String, Object>) result.get("consultantOnGoingSessionControlChatProps");
        assertEquals(false, control.get("isEligible"));
    }

    @Test void warningRelaysTheRefundPreviewToTheUserRoom() {
        Fixture f = fixture(waitlist("private_call", "progress", 30_000).append("coupon", new Document("code", "X")), null, 0);
        when(f.settlement.previewNoResponseCredit(any(), any(), eq(CONS), anyDouble(), anyDouble())).thenReturn(5.83);
        var dispatch = f.service.inactivityWarning(Role.CONSULTANT, CONS, WAIT, 5);
        assertEquals(List.of(USER), dispatch.targets());
        assertEquals("warning", dispatch.payload().get("type"));
        assertEquals(WAIT, dispatch.payload().get("waitlistId"));
        assertEquals(5.0, dispatch.payload().get("remainingSeconds"));
        assertEquals(5.83, dispatch.payload().get("refundCoins"));
        assertEquals(true, dispatch.payload().get("sameOfferApplies"));
        assertEquals("Guru", dispatch.payload().get("consultantName"));
        // projected = max(35, elapsed(30) + 5) = 35 s against the 35 s window
        verify(f.settlement).previewNoResponseCredit(any(), any(), eq(CONS), eq(35.0), eq(35.0));
    }

    @Test void warningAndCancelAreIgnoredForTheWrongActorOrAnIneligibleSession() {
        Fixture user = fixture(waitlist("private_call", "progress", 30_000), null, 0);
        assertNull(user.service.inactivityWarning(Role.USER, USER, WAIT, 5), "only the consultant may relay");
        assertNull(user.service.inactivityCancelled(Role.USER, USER, WAIT));
        Fixture completed = fixture(waitlist("private_call", "completed", 30_000), null, 0);
        assertNull(completed.service.inactivityWarning(Role.CONSULTANT, CONS, WAIT, 5));
        assertNull(completed.service.inactivityCancelled(Role.CONSULTANT, CONS, WAIT));
        Fixture capped = fixture(waitlist("private_call", "progress", 30_000),
                new Document("consultantOnGoingSessionControlChatProps", new Document("maxConsultationCount", 1)), 1);
        assertNull(capped.service.inactivityWarning(Role.CONSULTANT, CONS, WAIT, 5));
        verifyNoInteractions(capped.settlement);
        assertNotNull(capped.service.inactivityCancelled(Role.CONSULTANT, CONS, WAIT),
                "cancelling only needs a progressing private call, exactly like Node");
    }

    @Test void cancelledRelayCarriesOnlyTheWaitlistAndType() {
        Fixture f = fixture(waitlist("private_call", "progress", 30_000), null, 0);
        var dispatch = f.service.inactivityCancelled(Role.CONSULTANT, CONS, WAIT);
        assertEquals(List.of(USER), dispatch.targets());
        assertEquals(List.of("waitlistId", "type"), List.copyOf(dispatch.payload().keySet()));
        assertEquals("cancelled", dispatch.payload().get("type"));
    }

    @Test void socketEventNamesMatchTheMobileContract() {
        assertEquals("consultant_inactivity_warning", SocketEvents.CONSULTANT_INACTIVITY_WARNING);
        assertEquals("consultant_inactivity_cancelled", SocketEvents.CONSULTANT_INACTIVITY_CANCELLED);
        assertEquals("consultant_inactivity_user_notice", SocketEvents.CONSULTANT_INACTIVITY_USER_NOTICE);
    }
}
