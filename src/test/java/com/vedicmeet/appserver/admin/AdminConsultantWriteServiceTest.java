package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.auth.service.RegistrationIntegrationService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminConsultantWriteServiceTest {
    private AdminConsultantProfileStore store;
    private MediaUploadService media;
    private AuthDocumentCache cache;
    private RegistrationIntegrationService integrations;
    private AdminConsultantWriteService service;
    private final ObjectId id = new ObjectId();
    private final Map<String, Object> create = Map.of("email", "test@example.com", "userName", "TestProfile");
    private final MockMultipartFile image = new MockMultipartFile("profileImage", "sample.png", "image/png", new byte[]{1});
    private final Document before = new Document("_id", id).append("wallet", 500).append("details", new Document("email", "old@example.com"));
    private final Document after = new Document("_id", id).append("wallet", 500).append("details", new Document("email", "new@example.com"));
    @BeforeEach void setup() {
        store = mock(AdminConsultantProfileStore.class); media = mock(MediaUploadService.class);
        cache = mock(AuthDocumentCache.class); integrations = mock(RegistrationIntegrationService.class);
        service = new AdminConsultantWriteService(store, media, cache, integrations, true,
                Clock.fixed(Instant.parse("2026-11-12T10:20:30Z"), ZoneOffset.UTC));
        when(store.existing(id.toHexString())).thenReturn(before);
        when(store.create(anyMap(), any(), any())).thenReturn(after);
        when(store.update(anyMap(), any(), any())).thenReturn(after);
        when(media.upload(image, "general")).thenReturn("Vedic_Meet/general/new-1.png", "Vedic_Meet/general/new-2.png");
    }
    @Test void defaultIndependentGateRejectsBeforeValidationS3OrDatabase() {
        var off = new AdminConsultantWriteService(store, media, cache, integrations, false);
        assertEquals("Java admin consultant profile execution is disabled", assertThrows(IllegalStateException.class, () -> off.create(create, image)).getMessage());
        verifyNoInteractions(store, media, cache, integrations);
    }
    @Test void createPreflightsUploadsThenCommitsTheAccount() {
        assertSame(after, service.create(create, image));
        var ordered = inOrder(store, media, integrations);
        ordered.verify(store).preflight(create, null, true);
        ordered.verify(media).upload(image, "general");
        ordered.verify(store).create(eq(create), eq("Vedic_Meet/general/new-1.png"), eq(java.util.Date.from(Instant.parse("2026-11-12T10:20:30Z"))));
        ordered.verify(integrations).consultantRegistered(after, null);
    }
    @Test void jsonCreateWithoutImageNeedsNoS3Call() {
        assertSame(after, service.create(create, null)); verifyNoInteractions(media);
    }
    @Test void duplicateIdentityIsRejectedBeforeS3Upload() {
        doThrow(new IllegalArgumentException("EMAIL_EXIST")).when(store).preflight(create, null, true);
        assertThrows(IllegalArgumentException.class, () -> service.create(create, image)); verifyNoInteractions(media, integrations);
    }
    @Test void invalidInputCannotTouchStorage() {
        assertThrows(com.vedicmeet.appserver.web.ValidationException.class, () -> service.create(Map.of("wallet", 100), image));
        verifyNoInteractions(store, media, integrations);
    }
    @Test void committedAccountIsNotReportedFailedWhenNotificationIsDown() {
        doThrow(new IllegalStateException("test provider down")).when(integrations).consultantRegistered(after, null);
        assertSame(after, service.create(create, null)); verify(store, never()).reconcileMedia(anyList(), anyString());
    }
    @Test void failedCommitRetainsNewKeysForReferenceReconciliationWithoutDeletingOldMedia() {
        when(store.create(anyMap(), any(), any())).thenThrow(new IllegalStateException("uncertain commit"));
        assertThrows(IllegalStateException.class, () -> service.create(create, image));
        verify(store).reconcileMedia(List.of("Vedic_Meet/general/new-1.png"), "ADMIN_CONSULTANT_CREATE"); verifyNoInteractions(integrations);
    }
    @Test void updatePreservesBothNodeImagePutsAndInvalidatesOldAndNewAuthKeys() {
        Map<String, Object> input = Map.of("consultantId", id.toHexString(), "email", "new@example.com");
        assertSame(after, service.update(input, image));
        verify(media, times(2)).upload(image, "general");
        verify(store).update(input, "Vedic_Meet/general/new-1.png", "Vedic_Meet/general/new-2.png");
        verify(cache).invalidate(Role.CONSULTANT, before); verify(cache).invalidate(Role.CONSULTANT, after);
    }
    @Test void secondUploadFailureDoesNotRunAnyDatabaseMutation() {
        when(media.upload(image, "general")).thenReturn("Vedic_Meet/general/new-1.png").thenThrow(new IllegalStateException("S3 rejected"));
        assertThrows(IllegalStateException.class, () -> service.update(Map.of("consultantId", id.toHexString()), image));
        verify(store, never()).update(anyMap(), any(), any());
        verify(store).reconcileMedia(List.of("Vedic_Meet/general/new-1.png"), "ADMIN_CONSULTANT_UPDATE");
    }
}
