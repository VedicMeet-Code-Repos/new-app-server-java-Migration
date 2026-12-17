package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

class NodeOrderHistoryContractTest {
    static Stream<JsonNode> ordinary(){return HistoryFixture.cases().filter(c->!c.path("guest").asBoolean()&&!c.path("failLedger").asBoolean());}
    @ParameterizedTest(name="{index} actual source history") @MethodSource("ordinary")
    void actualSourceRouteHelpersOrderAndLedgerShapesMatch(JsonNode c){
        var rig=new HistoryFixture.Rig(c);assertEquals(c.get("expected"),serialized(rig.call()),c.path("name").asText());int opening=c.path("openingLedgers").size();List<Document> created=rig.ledger().subList(opening,rig.ledger().size());assertEquals(c.path("created").size(),created.size());
        for(int i=0;i<created.size();i++){Document row=EcommerceOnlinePlan.copy(created.get(i));assertInstanceOf(ObjectId.class,row.remove("_id"));assertInstanceOf(Date.class,row.get("createdAt"));assertInstanceOf(ObjectId.class,((Document)row.get("meta")).get("orderId"));var expected=c.get("created").get(i).deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)expected).remove("_id");assertEquals(expected,OnlineFixture.json(row),c.path("name").asText());}
        assertEquals(c.path("consultantDelta").asDouble(),((Number)rig.core.first("consultants").get("wallet")).doubleValue()-100);
        List<JsonNode> pushes=new ArrayList<>();for(JsonNode trace:c.path("trace"))if("push".equals(trace.path("kind").asText()))pushes.add(trace.get("args"));assertEquals(pushes.size(),rig.core.rows(EcommerceWalletStore.NOTICES).size());if(!pushes.isEmpty()){var notice=rig.core.first(EcommerceWalletStore.NOTICES);assertEquals(pushes.get(0).get(2).asText(),notice.get("message"));assertEquals(pushes.get(0).get(3),OnlineFixture.json(notice.get("data")));assertEquals(1L,notice.get("creditGeneration"));}
    }
    // Compare the actual JSON wire number,not Jackson's in-memory IntNode/LongNode subclass.
    static JsonNode serialized(Object value){try{return JSON.readTree(OnlineFixture.json(value).toString());}catch(Exception bad){throw new AssertionError(bad);}}
}
