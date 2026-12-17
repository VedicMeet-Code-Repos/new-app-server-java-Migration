package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.JsonNode;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.OnlineFixture.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.*;
class NodeOnlineCheckoutContractTest {
    static Stream<JsonNode> contracts(){return cases("cases").filter(c->!Set.of("init provider throws","init missing SDK token source weakness").contains(c.path("name").asText()));}
    @ParameterizedTest(name="{index} actual cached online HTTP/service/schema") @MethodSource("contracts")
    void exactSourcePublicContract(JsonNode c){var rig=new Rig(c);Map<String,Object> actual=rig.call();assertEquals(c.path("expected"),json(actual),c.path("name").asText());for(Document intent:rig.rows(INTENTS)){assertInstanceOf(ObjectId.class,intent.get("_id"));assertInstanceOf(Date.class,intent.get("createdAt"));assertInstanceOf(Date.class,intent.get("expiresAt"));}
        List<JsonNode> creates=new ArrayList<>();for(JsonNode trace:c.path("trace"))if("provider-create".equals(trace.path("kind").asText()))creates.add(trace.get("input"));assertEquals(creates.size(),rig.providerRequests.size());for(int i=0;i<creates.size();i++)assertEquals(creates.get(i),json(rig.providerRequests.get(i)),"source provider request,NOT actual provider execution");
        List<JsonNode> events=new ArrayList<>();for(JsonNode trace:c.path("trace"))if("event".equals(trace.path("kind").asText()))events.add(trace.get("input"));assertEquals(events.size(),rig.rows("ecommerce_events").size());for(int i=0;i<events.size();i++){Document event=new Document(rig.rows("ecommerce_events").get(i));for(String key:List.of("_id","createdAt","updatedAt","__v"))event.remove(key);assertEquals(events.get(i),json(event),c.path("name")+" event");}
    }
    @Test void uncertainProviderCreateAndInvalidSdkPayloadAreExplicitProtectedDifferences(){for(JsonNode c:cases("cases").filter(c->Set.of("init provider throws","init missing SDK token source weakness").contains(c.path("name").asText())).toList()){var rig=new Rig(c);var response=rig.call();assertEquals("PAYMENT_INIT_PENDING",response.get("message"));assertEquals(false,response.get("success"));assertNotEquals(c.get("expected"),json(response));assertEquals("UNKNOWN",rig.first(COMMANDS).get("createState"));assertEquals(1,rig.rows(INTENTS).size());}}
    static Stream<JsonNode> hashes(){return cases("hashes");}
    @ParameterizedTest @MethodSource("hashes") void actualSourceOrderedJsonCartHash(JsonNode c){assertEquals(c.get("expected").asText(),cartHash(map(c.get("summary"))));}
    static Stream<JsonNode> numbers(){return cases("numbers");}
    @ParameterizedTest @MethodSource("numbers") void exactEcmaNumberSerialization(JsonNode c){assertEquals(c.get("expected").asText(),EcommerceOnlinePlan.jsNumber(c.get("input").asDouble()));}
}
