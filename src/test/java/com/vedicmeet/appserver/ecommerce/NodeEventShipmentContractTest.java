package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NodeEventShipmentContractTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final JsonNode ROOT=load();
    static final Date NOW=Date.from(Instant.parse(ROOT.path("time").asText()));
    static JsonNode load(){try(var in=NodeEventShipmentContractTest.class.getResourceAsStream("/ecommerce-events-shipments-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(String key){List<JsonNode> out=new ArrayList<>();ROOT.path(key).forEach(out::add);return out.stream();}
    static Stream<JsonNode> events(){return cases("events");} static Stream<JsonNode> mappings(){return cases("mappings");}
    static Stream<JsonNode> extracts(){return cases("extracts");} static Stream<JsonNode> payloads(){return cases("payloads");} static Stream<JsonNode> updates(){return cases("updates");}
    static Map<String,Object> map(JsonNode node){return JSON.convertValue(node,LinkedHashMap.class);}
    static JsonNode view(Object value){return JSON.valueToTree(EcommerceAdminModels.publicValue(value));}
    @ParameterizedTest(name="{index} Node event route/schema") @MethodSource("events")
    void eventDefaultsAliasesCastsAndSuccessPayloadMatchActualNode(JsonNode c){
        var store=mock(EcommerceEventStore.class);var service=new EcommerceEventService(store,new EcommerceAdminModels("https://media.example.invalid/"),true,true,"java",Clock.fixed(NOW.toInstant(),ZoneOffset.UTC));
        Map<String,Object> body=map(c.get("input"));ObjectId actor=EcommerceValues.id(c.path("user").path("_id").asText(null));
        if(!c.path("expected").path("success").asBoolean()){
            assertThrows(EcommerceValues.Rejected.class,()->service.track(body,actor,c.path("headers").path("x-device-id").asText(null),c.path("headers").path("platform-type").asText(null)));
            verifyNoInteractions(store); // Raw Mongoose cast messages are deliberately not copied into public errors.
            return;
        }
        Map<String,Object> result=service.track(body,actor,c.path("headers").path("x-device-id").asText(null),c.path("headers").path("platform-type").asText(null));
        ObjectNode actual=(ObjectNode)view(result);assertTrue(ObjectId.isValid(actual.path("_id").asText()));actual.put("_id",c.path("expected").path("result").path("_id").asText());
        assertEquals(c.path("expected").get("result"),actual,c.path("name").asText());
        verify(store).insert(argThat(row->row.get("_id") instanceof ObjectId && row.get("createdAt") instanceof Date && Objects.equals(actor,row.get("userId"))));
    }
    @ParameterizedTest(name="{index} Node status mapping") @MethodSource("mappings")
    void sourceStateMappingDoesNotInventNumericStatusMeaning(JsonNode c){assertEquals(c.get("expected"),view(EcommerceShipmentPlan.status(JSON.convertValue(c.get("input"),Object.class))));}
    @ParameterizedTest(name="{index} Node shipment extraction") @MethodSource("extracts")
    void sourceEnvelopePrecedenceAndAliasesRemainExplicit(JsonNode c){assertEquals(c.get("expected"),view(EcommerceShipmentPlan.extract(map(c.get("input")))));}
    @ParameterizedTest(name="{index} Node outbound shipping payload") @MethodSource("payloads")
    void sourcePricingQuantityPhoneAndAddressFallbacksMatch(JsonNode c){var config=new EcommerceShipmentPlan.Config("SYNTHETIC_QA",42,"store@example.invalid",10,12,3,0.25);assertEquals(c.get("expected"),view(EcommerceShipmentPlan.payload(map(c.get("input")),config,NOW)));}
    @ParameterizedTest(name="{index} Node status/history mutation") @MethodSource("updates")
    void sourceOrderHistoryAndCancelledNoResurrectionMatch(JsonNode c){var models=new EcommerceOrderModels();Document row=models.document(map(c.get("before")),NOW);Document changes=EcommerceShipmentPlan.changes(row,map(c.get("input")),map(c.get("raw")),NOW,models);row.putAll(changes);assertEquals(c.get("expected"),view(models.json(row,NOW)),c.path("name").asText());}
}
