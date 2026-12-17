package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class ConsultantAvailabilityAtomicityTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final MongoCollection<Document> consultants = mock(MongoCollection.class);
    private final MongoCollection<Document> online = mock(MongoCollection.class);
    private final MongoCollection<Document> daily = mock(MongoCollection.class);
    private final FindIterable<Document> sessions = mock(FindIterable.class, RETURNS_SELF);
    private final CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
    private final ObjectId id = new ObjectId();
    private final Document actor = new Document("_id", id);
    private final Date now = new Date(1_794_900_000_000L);
    private final ConsultantOnlineTimeStore store = new ConsultantOnlineTimeStore(mongo);

    @BeforeEach void setup() {
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.ONLINE_RECORDS)).thenReturn(online);
        when(mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY)).thenReturn(daily);
        when(consultants.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", id)
                .append("sessionsStatus", new Document()));
        when(online.find(any(Bson.class))).thenReturn(sessions);
    }

    @Test void trackingMustJoinAvailabilityRatherThanCommitAnIndependentTransaction() throws Exception {
        var tx = ConsultantOnlineTimeStore.class.getMethod("reconcileAvailability", ObjectId.class,
                Document.class, Date.class).getAnnotation(Transactional.class);
        assertNotNull(tx);
        assertEquals("mongoTransactionManager", tx.transactionManager());
        assertEquals(Propagation.REQUIRED, tx.propagation());
    }

    @Test void preferenceTransactionMustEncloseTrackingAndOutbox() throws Exception {
        var tx = ConsultantPreferenceService.class.getMethod("updateSessionStatus", Document.class,
                String.class, Object.class, String.class).getAnnotation(Transactional.class);
        assertNotNull(tx);
        assertEquals("mongoTransactionManager", tx.transactionManager());
        assertEquals(Propagation.REQUIRED, tx.propagation());
    }

    @Test void staleCallerStatusCannotOpenAnOfflinePersistedMode() {
        store.reconcileAvailability(id, new Document("isChatLive", true), now);
        verify(online, never()).insertOne(any(Document.class));
        verifyNoInteractions(daily);
        var order = inOrder(consultants, online);
        order.verify(consultants).findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class));
        order.verify(online, atLeastOnce()).find(any(Bson.class));
    }

    @Test void persistedChatAndCallStillOpenExactlyFourSourceModes() {
        when(consultants.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id", id)
                .append("sessionsStatus", new Document("isChatLive", true).append("isVoiceLive", true)));
        store.reconcileAvailability(id, new Document(), now);
        ArgumentCaptor<Document> rows = ArgumentCaptor.forClass(Document.class);
        verify(online, times(4)).insertOne(rows.capture());
        assertEquals(Set.of("CHAT", "CALL", "BOTH", "ANY"), rows.getAllValues().stream()
                .map(row -> row.getString("type")).collect(java.util.stream.Collectors.toSet()));
        assertTrue(rows.getAllValues().stream().allMatch(row -> id.equals(row.get("consultantId"))));
    }

    @Test void missingOrBlockedPersistedAccountStopsBeforeAnyTrackingAccess() {
        when(consultants.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(IllegalStateException.class, () -> store.reconcileAvailability(id, new Document(), now));
        verifyNoInteractions(online, daily);
    }

    @Test void accountWriteFenceIsActorBoundAndDoesNotTouchMoneyOrAvailability() {
        store.reconcileAvailability(id, new Document(), now);
        ArgumentCaptor<Bson> query = ArgumentCaptor.forClass(Bson.class), update = ArgumentCaptor.forClass(Bson.class);
        verify(consultants).findOneAndUpdate(query.capture(), update.capture(), any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("_id", id).append("status", true).append("isAdminVerify", true)
                .append("isDeleted", new Document("$ne", true)), query.getValue());
        assertEquals(new Document("$inc", new Document("__v", 1)), update.getValue());
        verify(mongo, never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }

    @Test void enabledTrackingFailureEscapesAndDoesNotExposeDatabaseDetails() {
        var brokenStore = mock(ConsultantOnlineTimeStore.class);
        var cause = new IllegalStateException("synthetic-database-internal-detail");
        doThrow(cause).when(brokenStore).reconcileAvailability(any(), any(), any());
        var service = new ConsultantOnlineTimeService(brokenStore, true, true, true, true, "java");
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> service.handleAvailabilityToggle(id.toHexString(), "isChatLive", true, new Document()));
        assertEquals("Internal server error", error.getMessage());
        assertSame(cause, error.getCause());
    }

    static Stream<Arguments> trackingGates() {
        var cases = new java.util.ArrayList<Arguments>();
        for (boolean enabled : List.of(false, true)) for (boolean writes : List.of(false, true))
            for (boolean review : List.of(false, true)) for (boolean reconcile : List.of(false, true))
                for (String owner : List.of("", "node", "java", "JAVA"))
                    cases.add(Arguments.of(enabled, writes, review, reconcile, owner));
        return cases.stream();
    }

    @ParameterizedTest @MethodSource("trackingGates")
    void everyTrackingGateIsRequiredBeforeAnyStoreAccess(boolean enabled, boolean writes,
            boolean review, boolean reconcile, String owner) {
        var isolated = mock(ConsultantOnlineTimeStore.class);
        var service = new ConsultantOnlineTimeService(isolated, enabled, writes, review, reconcile, owner);
        service.handleAvailabilityToggle(id.toHexString(), "isChatLive", true, new Document());
        if (enabled && writes && review && reconcile && "java".equals(owner))
            verify(isolated).reconcileAvailability(eq(id), any(), any());
        else verifyNoInteractions(isolated);
    }

    @Test void trackingFailurePreventsOutboxAndSuccessFromThePreferenceService() {
        var tracking = mock(ConsultantOnlineTimeService.class);
        doThrow(new IllegalStateException("Internal server error")).when(tracking)
                .handleAvailabilityToggle(anyString(), anyString(), anyBoolean(), any());
        var preferences = new ConsultantPreferenceService(mongo, outbox, tracking);
        assertThrows(IllegalStateException.class, () -> preferences.updateSessionStatus(actor, "isChatLive", true, null));
        verifyNoInteractions(outbox);
    }

    @Test void distinctOperationsReceiveDistinctOutboxIdentitiesWithUnchangedPayload() {
        var preferences = new ConsultantPreferenceService(mongo, outbox);
        for (int i = 0; i < 256; i++) preferences.updateSessionStatus(actor, "isChatLive", (i & 1) == 0, null);
        ArgumentCaptor<String> ids = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Document> bodies = ArgumentCaptor.forClass(Document.class);
        verify(outbox, times(256)).enqueue(ids.capture(), eq("CONSULTANT_AVAILABILITY_CHANGED"), bodies.capture());
        assertEquals(256, new HashSet<>(ids.getAllValues()).size());
        String prefix = "CONSULTANT_AVAILABILITY:" + id + ":isChatLive:";
        for (String eventId : ids.getAllValues()) {
            assertTrue(eventId.startsWith(prefix));
            assertDoesNotThrow(() -> UUID.fromString(eventId.substring(prefix.length())));
        }
        for (int i = 0; i < 256; i++) assertEquals(new Document("consultantId", id.toHexString())
                .append("key", "isChatLive").append("value", (i & 1) == 0), bodies.getAllValues().get(i));
    }

    @Test void nonLivePreferenceKeysDoNotCreateTrackingOrAvailabilityWork() {
        var tracking = mock(ConsultantOnlineTimeService.class);
        var preferences = new ConsultantPreferenceService(mongo, outbox, tracking);
        for (String key : List.of("canGoOffline", "isGoLive"))
            preferences.updateSessionStatus(actor, key, true, null);
        verifyNoInteractions(tracking, outbox);
    }

    @Test void httpFailureRetains200EnvelopeAndDoesNotLeakTheTrackingCause() throws Exception {
        var auth = mock(com.vedicmeet.appserver.security.AuthUserService.class);
        var preferences = mock(ConsultantPreferenceService.class);
        when(auth.load(any())).thenReturn(actor);
        when(preferences.updateSessionStatus(any(), anyString(), any(), anyString()))
                .thenThrow(new ConsultantOnlineTimeService.TrackingFailure(
                        new IllegalStateException("synthetic-internal-database-detail")));
        var controller = new ConsultantOperationsController(auth, preferences,
                mock(ConsultantFeedbackService.class), mock(ConsultantSupportService.class),
                mock(ConsultantAnalyticsService.class));
        var http = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new com.vedicmeet.appserver.security.CurrentUserArgumentResolver()).build();
        var principal = new com.vedicmeet.appserver.security.AuthPrincipal(java.util.Map.of("role", "consultant"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/v2/cons/availability/sessions-status")
                        .requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"isChatLive\",\"value\":true}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.success").value(false))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value("Internal server error"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data").doesNotExist());
    }
}
