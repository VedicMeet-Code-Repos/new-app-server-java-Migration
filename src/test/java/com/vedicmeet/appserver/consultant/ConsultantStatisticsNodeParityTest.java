package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.Period;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.*;

/** Pinned actual-source port observations,not Mongo/Mongoose/transaction execution. */
class ConsultantStatisticsNodeParityTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final DateTimeFormatter ISO=DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    static JsonNode fixture()throws Exception{try(var input=ConsultantStatisticsNodeParityTest.class.getResourceAsStream("/consultant-statistics-node-735a12d.json")){assertNotNull(input);return JSON.readTree(input);}}
    @TestFactory List<DynamicTest> sourceCases()throws Exception {
        List<DynamicTest> tests=new ArrayList<>();for(JsonNode item:fixture().path("cases"))tests.add(DynamicTest.dynamicTest(item.path("name").asText(),()->compare(item)));return tests;
    }
    @Test void provenanceAndCoverageLimitsAreExplicit()throws Exception {
        JsonNode f=fixture();assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",f.path("sourceCommit").asText());
        assertEquals("41bc64696e53bf5d38b471403a77532a70c87b2069b7a8daebf5b9c8f3d96229",f.path("sourceSha256").asText());
        assertEquals(42,f.path("cases").size());assertTrue(f.path("scope").asText().contains("Not real Mongo aggregation"));
    }
    void compare(JsonNode item) {
        Period period=Period.valueOf(item.path("period").asText().toUpperCase(Locale.ROOT));
        Window window=window(period,Instant.parse(item.path("now").asText()));
        assertEquals(item.path("start").asText(),ISO.format(window.start().toInstant()));assertEquals(item.path("end").asText(),ISO.format(window.end().toInstant()));
        List<Object> events=new ArrayList<>();events.add(List.of("aggregate","waitlists",waitlistPipeline(window)));
        if(period==Period.WEEKLY)events.add(List.of("aggregate","onlines",onlinePipeline(window)));
        events.add(List.of("bulkWrite","consultants",operations(period,documents(item.path("rows")),documents(item.path("online")))));
        assertEquals(item.path("events"),JSON.valueToTree(encode(events)),"complete ordered BSON pipelines and raw source bulk intents");
    }
    @Test void eachBuildReturnsFreshDatesAndDocuments() {
        Window w=window(Period.DAILY,Instant.parse("2026-11-17T03:00:00Z"));var first=waitlistPipeline(w);first.get(0).clear();
        assertFalse(waitlistPipeline(w).get(0).isEmpty());Date end=w.end();end.setTime(0);assertNotEquals(end,w.end());
    }
    @Test void persistedNonfiniteWeeklyValueFailsClosedRatherThanPublishingAnInfiniteRank() {
        assertThrows(IllegalArgumentException.class,()->operations(Period.WEEKLY,List.of(),List.of(new Document("_id",new ObjectId()).append("WeeklyChatOnline",Double.POSITIVE_INFINITY))));
    }
    @SuppressWarnings("unchecked")static List<Document> documents(JsonNode node){return node.isMissingNode()?List.of():(List<Document>)decode(node);}
    static Object decode(JsonNode node) {
        if(node.isNull())return null;if(node.isObject()){if(node.has("$oid"))return new ObjectId(node.path("$oid").asText());Document value=new Document();node.fields().forEachRemaining(e->value.put(e.getKey(),decode(e.getValue())));return value;}
        if(node.isArray()){List<Object> values=new ArrayList<>();node.forEach(n->values.add(decode(n)));return values;}
        if(node.isNumber())return node.numberValue();if(node.isBoolean())return node.asBoolean();return node.asText();
    }
    static Object encode(Object value) {
        if(value instanceof Date date)return Map.of("$date",ISO.format(date.toInstant()));if(value instanceof ObjectId id)return Map.of("$oid",id.toHexString());
        if(value instanceof Map<?,?> values){Map<String,Object> result=new LinkedHashMap<>();values.forEach((k,v)->result.put(String.valueOf(k),encode(v)));return result;}
        if(value instanceof Iterable<?> values){List<Object> result=new ArrayList<>();values.forEach(v->result.add(encode(v)));return result;}return value;
    }
}
