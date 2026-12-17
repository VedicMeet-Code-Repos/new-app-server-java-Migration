package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Actual source transforms/validation over synthetic data, not running HTTP/Mongo parity. */
class NodeConsultantHistoryContractTest {
    static final ObjectMapper MAPPER=new ObjectMapper();static final JsonNode FIXTURE=fixture();
    static JsonNode fixture(){try(var in=NodeConsultantHistoryContractTest.class.getResourceAsStream("/consultant-history-node-735a12d.json")){return MAPPER.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> histories(){return stream("histories");}static Stream<JsonNode> followUps(){return stream("followUps");}static Stream<JsonNode> validation(){return stream("validation");}
    static Stream<JsonNode> stream(String key){List<JsonNode> out=new ArrayList<>();FIXTURE.get(key).forEach(out::add);return out.stream();}
    @ParameterizedTest @MethodSource("histories") void actualSourceRequestPayloadAndPaging(JsonNode c)throws Exception{
        Document row=Document.parse(c.get("raw").toString());var page=ConsultantHistoryInput.page(map(c.get("input")),false);
        assertEquals(c.get("skip").asInt(),page.skip());assertEquals(c.get("limit").asInt(),page.limit());
        var actual=ConsultantHistoryPayloads.request(row,c.get("bank").asBoolean(),FIXTURE.get("media").asText(),MAPPER);
        // Date/ObjectId comparison uses the same HTTP-style canonical scalar serialization.
        var http=new com.fasterxml.jackson.databind.ObjectMapper();http.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);http.setDateFormat(new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"));http.setTimeZone(TimeZone.getTimeZone("UTC"));
        assertEquals(c.get("expected").get("list").get(0),http.readTree(http.writeValueAsString(actual)));
    }
    @ParameterizedTest @MethodSource("followUps") void actualSourceFollowUpPayloadAndPaging(JsonNode c)throws Exception{
        var page=ConsultantHistoryInput.page(map(c.get("input")),true);assertEquals(c.get("skip").asInt(),page.skip());assertEquals(c.get("limit").asInt(),page.limit());
        var actual=ConsultantHistoryPayloads.followUp(Document.parse(c.get("raw").toString()),FIXTURE.get("media").asText());
        assertEquals(c.get("expected").get("result").get("list").get(0),MAPPER.readTree(MAPPER.writeValueAsString(actual)));
    }
    @ParameterizedTest @MethodSource("validation") void actualJoiListSchema(JsonNode c){
        var input=new ConsultantHistoryInput(org.mockito.Mockito.mock(com.vedicmeet.appserver.crypto.CryptoService.class));
        if(c.get("expected").isNull())assertDoesNotThrow(()->input.validateRequestHistory(map(c.get("input")),Map.of()));
        else assertEquals(c.get("expected").asText(),assertThrows(ConsultantHistoryInput.Invalid.class,()->input.validateRequestHistory(map(c.get("input")),Map.of())).getMessage());
    }
    @Test void actualModelCollectionAndUnsafeSourceRoleOverrideAreRecorded(){assertEquals("requests",FIXTURE.get("requestCollection").asText());assertTrue(FIXTURE.get("policyDifference").get("query").has("consultantId"));assertFalse(FIXTURE.get("policyDifference").get("query").has("userId"));}
    @SuppressWarnings("unchecked") static Map<String,Object> map(JsonNode value){return MAPPER.convertValue(value,LinkedHashMap.class);}
}
