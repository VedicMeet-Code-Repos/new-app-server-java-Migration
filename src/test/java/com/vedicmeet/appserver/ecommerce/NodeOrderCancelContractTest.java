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
class NodeOrderCancelContractTest {
    static Stream<JsonNode> normal(){return CancelFixture.cases().filter(c->!List.of("provider reject is not success","source fractional provider id","source refund ledger failure partial wallet").contains(c.path("name").asText()));}
    @ParameterizedTest(name="{index} source cancel") @MethodSource("normal") void sourceOrderHistoryVersionRefundLedgerAndPipelineMatch(JsonNode c){var rig=new CancelFixture.Rig(c);assertEquals(c.get("expected"),NodeOrderHistoryContractTest.serialized(rig.call()),c.path("name").asText());List<Document> added=rig.core.rows("wallet_transactions").subList(c.path("opening").size(),rig.core.rows("wallet_transactions").size());assertEquals(c.path("created").size(),added.size());for(int i=0;i<added.size();i++){Document row=EcommerceOnlinePlan.copy(added.get(i));assertInstanceOf(ObjectId.class,row.remove("_id"));assertInstanceOf(Date.class,row.get("createdAt"));var expected=c.get("created").get(i).deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)expected).remove("_id");assertEquals(expected,OnlineFixture.json(row),c.path("name").asText());}int refund=0;for(JsonNode trace:c.path("trace"))if("user-refund".equals(trace.path("kind").asText())){assertEquals(trace.get("query"),OnlineFixture.json(rig.refundQueries.get(refund)));assertEquals(trace.get("pipeline"),OnlineFixture.json(rig.refundPipelines.get(refund)));refund++;}assertEquals(refund,rig.refundCalls);assertEquals(c.path("consultantDelta").asDouble(),((Number)rig.core.first("consultants").get("wallet")).doubleValue()-100);}
}
