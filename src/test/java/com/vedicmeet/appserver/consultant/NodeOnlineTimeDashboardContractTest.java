package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class NodeOnlineTimeDashboardContractTest {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();
    static JsonNode load(){try(var in=NodeOnlineTimeDashboardContractTest.class.getResourceAsStream("/online-time-node-735a12d.json")){return JSON.readTree(in);}catch(Exception error){throw new ExceptionInInitializerError(error);}}
    static Stream<JsonNode> cases(){List<JsonNode> cases=new ArrayList<>();ROOT.get("cases").forEach(cases::add);return cases.stream();}
    @ParameterizedTest(name="{index} cached dashboard") @MethodSource("cases")
    void actualCachedSourceCalculationsAndResponseShape(JsonNode c)throws Exception{
        var data=ConsultantOnlineTimeDashboard.build(ConsultantOnlineTimeDashboard.range(map(c.get("query")).get("range")),Date.from(Instant.parse(c.get("time").asText())),rows(c.get("selectedOnline")),rows(c.get("selectedProgress")));
        assertEquals(c.get("expected").get("data"),JSON.readTree(JSON.writeValueAsString(data)),c.get("name").asText());
        assertTrue(c.get("expected").get("success").asBoolean());assertEquals("Online time fetched successfully",c.get("expected").get("message").asText());
    }
    static List<Document> rows(JsonNode values){List<Document> rows=new ArrayList<>();values.forEach(v->rows.add(Document.parse(v.toString())));return rows;}
    @SuppressWarnings("unchecked") static Map<String,Object> map(JsonNode n){return JSON.convertValue(n,LinkedHashMap.class);}
    private static final DateTimeFormatter ISO=new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    static JsonNode canonical(Object object)throws Exception{return JSON.readTree(JSON.writeValueAsString(scalar(object)));}
    static Object scalar(Object v){if(v instanceof ObjectId id)return id.toHexString();if(v instanceof Date date)return ISO.format(date.toInstant());if(v instanceof Map<?,?> map){Map<String,Object> result=new LinkedHashMap<>();map.forEach((k,x)->result.put(String.valueOf(k),scalar(x)));return result;}if(v instanceof List<?> list)return list.stream().map(NodeOnlineTimeDashboardContractTest::scalar).toList();return v;}
}
