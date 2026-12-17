package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.web.ValidationException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.*;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SupportBotIsolationTest {
    private final SupportBotStore store = mock(SupportBotStore.class);
    private final ObjectId actor = new ObjectId("000000000000000000000011");
    private final SupportBotReadsService reads = new SupportBotReadsService(store, new AppConstants("test", "test"));
    private final SupportBotChecks checks = new SupportBotChecks(store, reads,
            Clock.fixed(Instant.parse("2026-11-14T12:34:00Z"), ZoneOffset.UTC));
    @Test void callSelectionKeepsOwnerConstraintInsteadOfNodeSpreadOverwrite() {
        when(store.find(anyString(), any(), any(), anyInt(), any())).thenReturn(List.of());
        assertTrue(checks.options("CALL_DURATION_MISMATCH", actor).isEmpty());
        verify(store).find(eq(Collections.WAITLISTS), argThat(filter -> {
            List<?> clauses = (List<?>) filter.get("$and");
            return clauses != null && clauses.size() == 2
                    && ((Document) clauses.get(0)).getList("$or", Document.class).get(0).get("user_id").equals(actor.toHexString())
                    && ((Document) clauses.get(1)).containsKey("$or");
        }), any(), eq(5), isNull());
    }
    @Test void selectedSessionAndRefundQueriesAlwaysBindActorAndExactId() {
        String id = "000000000000000000000021";
        checks.run("REFUND_STATUS", actor, Map.of("consultationId", id));
        checks.run("CHAT_HISTORY", actor, Map.of("consultationId", id));
        verify(store, times(2)).first(eq(Collections.WAITLISTS), argThat(filter -> filter.get("_id").equals(new ObjectId(id))
                && ((Document) filter.getList("$or", Document.class).get(0)).get("user_id").equals(actor.toHexString())), isNull());
    }
    @Test void queryMasterIsScopedToNormalizedRoleAndUnregisteredHandlersNeverExecute() {
        SupportCheckExecutor executor = mock(SupportCheckExecutor.class);
        when(store.first(eq(SupportBotStore.QUERY_MASTERS), any(), isNull())).thenReturn(new Document("type", "system_check").append("checkKey", "java.lang.Runtime"));
        var result = new SupportBotQueryService(store, checks, executor).check("Q", Map.of("userId", "OTHER"), actor, "consultant");
        assertEquals("unsupported", result.data().get("outcome"));
        verify(store).first(eq(SupportBotStore.QUERY_MASTERS), eq(new Document("queryCode", "Q").append("status", true).append("userType", "cons")), isNull());
        verifyNoInteractions(executor);
    }
    @Test void executorFailureIsEscalationNotAFabricatedSuccessfulCheck() {
        SupportCheckExecutor executor = mock(SupportCheckExecutor.class);
        when(store.first(eq(SupportBotStore.QUERY_MASTERS), any(), isNull())).thenReturn(new Document("type", "system_check").append("checkKey", "PAYMENT_STATUS"));
        when(executor.run(any())).thenThrow(new RejectedExecutionException("synthetic-queue-full"));
        var result = new SupportBotQueryService(store, checks, executor).check("Q", Map.of(), actor, "user");
        assertEquals("error", result.data().get("outcome")); assertEquals(true, result.data().get("canRaiseTicket"));
    }
    @Test void inputRequiredAndNoDataDoNotPretendToVerifyAConsultation() {
        SupportCheckExecutor executor = mock(SupportCheckExecutor.class); SupportBotChecks checks = mock(SupportBotChecks.class);
        when(store.first(eq(SupportBotStore.QUERY_MASTERS), any(), isNull())).thenReturn(new Document("type", "system_check").append("checkKey", "CHAT_HISTORY"));
        when(checks.supported("CHAT_HISTORY")).thenReturn(true); when(checks.requiresSelection("CHAT_HISTORY")).thenReturn(true);
        when(checks.options("CHAT_HISTORY", actor)).thenReturn(List.of());
        var service = new SupportBotQueryService(store, checks, executor);
        assertEquals("no_data", service.check("Q", Map.of("input", Map.of("consultationId", "nested-only")), actor, "user").data().get("outcome"));
        when(checks.options("CHAT_HISTORY", actor)).thenReturn(List.of(Map.of("id", "TEST"))); when(checks.label("CHAT_HISTORY")).thenReturn("Select");
        assertEquals("input_required", service.check("Q", Map.of(), actor, "user").data().get("outcome")); verifyNoInteractions(executor);
    }
    @Test void categoryCacheSeparatesRoleAndLanguageAndHasBoundedLifetime() {
        CacheService cache = mock(CacheService.class); when(store.distinct(anyString(), any())).thenReturn(List.of("Help"));
        SupportBotCatalogService service = new SupportBotCatalogService(store, cache, new ObjectMapper());
        service.categories("user", "en"); service.categories("user", "hi"); service.categories("cons", "en");
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class); verify(cache, times(3)).set(keys.capture(), any(), eq(3600L));
        assertEquals(3, new HashSet<>(keys.getAllValues()).size());
        verify(store).distinct("mainCategory", new Document("userType", "user").append("status", true).append("lang", "hi"));
    }
    @Test void warmCatalogEtagAvoidsDatabaseAndKeepsNodePayload() {
        CacheService cache = mock(CacheService.class);
        when(cache.get("support:catalog:cons:hi", Document.class)).thenReturn(new Document("etag", "abc").append("payload", Map.of("version", "abc", "categories", List.of())));
        var result = new SupportBotCatalogService(store, cache, new ObjectMapper()).catalog("consultant", "hi", "W/\"abc\"");
        assertTrue(result.notModified()); assertEquals("\"abc\"", result.etag()); assertNull(result.payload()); verifyNoInteractions(store);
    }
    @Test void recentLivekitFilteringRemainsDifferentFromLegacyCheckOptions() {
        when(store.find(anyString(), any(), any(), anyInt(), any())).thenReturn(List.of());
        reads.consultations(actor, "chat");
        verify(store).find(eq(Collections.WAITLISTS), argThat(filter -> filter.get("user_id").equals(actor.toHexString())
                && ((Document) filter.get("session_info.callModeCourier")).getList("$nin", String.class).contains("livekit")), any(), eq(5), isNull());
        checks.options("CHAT_HISTORY", actor);
        verify(store).find(eq(Collections.WAITLISTS), argThat(filter -> filter.containsKey("$and")
                && ((Document) filter.getList("$and", Document.class).get(1)).get("session_info.callModeCourier").equals(new Document("$ne", "exotel"))), any(), eq(5), isNull());
    }
    @Test void defaultLocaleAndZoneAreExplicitlyControllable() {
        Instant date = Instant.parse("2026-01-06T23:59:00Z");
        assertEquals("1/6/2026", SupportBotValues.shortDate(date.toString(), Locale.US, ZoneOffset.UTC));
        assertEquals("7/1/2026", SupportBotValues.shortDate(date.toString(), Locale.forLanguageTag("en-IN"), ZoneId.of("Asia/Kolkata")));
        assertEquals("6 Sept 2026, 03:04 am", SupportBotValues.indiaDate("2026-09-06T03:04:00Z"));
    }
    @Test void ticketValidatorRetainsRequiredOrderNullableIdsAndUnknownRejection() {
        assertEquals("\"mainCategory\" is required", assertThrows(ValidationException.class, () -> SupportBotValidation.ticket(Map.of())).getMessage());
        Map<String, Object> body = new LinkedHashMap<>(Map.of("mainCategory", "A", "subCategory", "B", "selectedQuery", "Q", "selectedQueryCode", "CODE"));
        body.put("associatedPaymentId", null); body.put("associatedWaitlistId", ""); SupportBotValidation.ticket(body);
        body.put("unknown", "X"); assertEquals("\"unknown\" is not allowed", assertThrows(ValidationException.class, () -> SupportBotValidation.ticket(body)).getMessage());
    }
    @ParameterizedTest @ValueSource(strings = {"REFUND_STATUS", "PAYMENT_STATUS", "OFFER_STATUS", "CHAT_HISTORY", "CALL_DURATION_MISMATCH"})
    void dependencyFailuresUseSourceErrorOutcomes(String handler) {
        when(store.find(anyString(), any(), any(), anyInt(), nullable(Document.class))).thenThrow(new IllegalStateException("test-db-failure"));
        when(store.first(anyString(), any(), nullable(Document.class))).thenThrow(new IllegalStateException("test-db-failure"));
        var result = checks.run(handler, actor, Map.of("consultationId", "000000000000000000000021"));
        assertEquals("error", result.get("outcome")); assertFalse(String.valueOf(result).contains("test-db-failure"));
    }
}
