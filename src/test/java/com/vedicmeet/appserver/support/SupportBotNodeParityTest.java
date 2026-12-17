package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real cached Node function outputs with synthetic read dependencies; NOT running-server/DB evidence. */
class SupportBotNodeParityTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-14T12:34:00.000Z"), ZoneOffset.UTC);
    private JsonNode fixtures() throws Exception {
        JsonNode data = mapper.readTree(getClass().getResourceAsStream("/support-bot-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", data.get("sourceCommit").asText());
        return data;
    }
    private Stream<JsonNode> stream(JsonNode node) { return StreamSupport.stream(node.spliterator(), false); }
    @TestFactory Stream<DynamicTest> actualReadOnlyChecksAndEngineMatchCachedNode() throws Exception {
        return stream(fixtures().get("cases")).flatMap(fixture -> Stream.of(
                DynamicTest.dynamicTest(fixture.get("name").asText() + " handler", () -> {
                    SupportBotStore store = store(fixture.get("records")); var reads = reads(store); var checks = new SupportBotChecks(store, reads, clock);
                    String key = fixture.get("key").asText();
                    if (checks.supported(key)) same(fixture.get("expected"), checks.run(key, "000000000000000000000011", input(fixture.get("input"))));
                    else assertTrue(fixture.get("expected").isNull());
                }),
                DynamicTest.dynamicTest(fixture.get("name").asText() + " query engine", () -> {
                    SupportBotStore store = store(fixture.get("records")); var checks = new SupportBotChecks(store, reads(store), clock);
                    SupportCheckExecutor executor = mock(SupportCheckExecutor.class);
                    when(executor.run(any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
                    same(fixture.get("checked"), new SupportBotQueryService(store, checks, executor)
                            .check("Q", input(fixture.get("input")), "000000000000000000000011", "user"));
                })));
    }
    @TestFactory Stream<DynamicTest> catalogsHaveSourceGroupingHashAndWeakEtagBehavior() throws Exception {
        return stream(fixtures().get("catalogs")).map(fixture -> DynamicTest.dynamicTest("catalog " + fixture.toString().hashCode(), () -> {
            SupportBotStore store = mock(SupportBotStore.class); CacheService cache = mock(CacheService.class);
            when(store.find(eq(SupportBotStore.QUERY_MASTERS), any(), any(), eq(0), isNull())).thenReturn(docs(fixture.get("rows")));
            var actual = new SupportBotCatalogService(store, cache, mapper).catalog("user", "en", fixture.path("clientEtag").asText(""));
            same(fixture.get("expected"), actual);
            verify(cache).set(eq("support:catalog:user:en"), any(), eq(3600L));
        }));
    }
    @TestFactory Stream<DynamicTest> recentSessionAndLedgerDisplayMatchSource() throws Exception {
        return stream(fixtures().get("recents")).map(fixture -> DynamicTest.dynamicTest("recent " + fixture.toString().hashCode(), () -> {
            var service = reads(store(fixture.get("records")));
            same(fixture.get("expected"), fixture.get("kind").asText().equals("consultation")
                    ? service.consultations("000000000000000000000011", fixture.path("mode").asText())
                    : service.payments("000000000000000000000011"));
        }));
    }
    private SupportBotReadsService reads(SupportBotStore store) { return new SupportBotReadsService(store, new AppConstants("test-bucket", "test-region")); }
    private SupportBotStore store(JsonNode records) {
        SupportBotStore store = mock(SupportBotStore.class);
        when(store.find(anyString(), any(), nullable(Document.class), anyInt(), nullable(Document.class))).thenAnswer(call -> {
            String collection = call.getArgument(0); Document filter = call.getArgument(1);
            String field = switch (collection) {
                case Collections.WAITLISTS -> "sessions"; case Collections.TRANSACTIONS -> "transactions";
                case Collections.WALLET_TRANSACTIONS -> "wallets";
                case Collections.USER_OFFER_STATES -> filter.containsKey("isActive") ? "activeStates" : "usedStates";
                default -> "missing";
            };
            return docs(records.get(field));
        });
        when(store.first(anyString(), any(), nullable(Document.class))).thenAnswer(call -> {
            String field = switch ((String) call.getArgument(0)) {
                case SupportBotStore.QUERY_MASTERS -> "query"; case Collections.WAITLISTS -> "session"; case Collections.CONSULTANTS -> "consultant";
                case Collections.CONSULTANT_FORM_REQUESTS -> "form"; case Collections.WALLET_TRANSACTIONS -> "refundTx";
                case Collections.OFFER_RULES -> "rule"; case Collections.OFFER_VARIANTS -> "variant"; default -> "missing";
            };
            JsonNode record = records.get(field); return record == null || record.isNull() ? null : Document.parse(record.toString());
        });
        return store;
    }
    private List<Document> docs(JsonNode node) { return node == null ? List.of() : stream(node).map(row -> Document.parse(row.toString())).toList(); }
    @SuppressWarnings("unchecked") private Map<String, Object> input(JsonNode node) { return mapper.convertValue(node, LinkedHashMap.class); }
    private void same(JsonNode expected, Object actual) throws Exception {
        JSONAssert.assertEquals(expected.toString(), mapper.writeValueAsString(actual), JSONCompareMode.STRICT);
    }
}
