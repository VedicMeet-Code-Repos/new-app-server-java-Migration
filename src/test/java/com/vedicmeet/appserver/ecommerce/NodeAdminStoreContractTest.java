package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class NodeAdminStoreContractTest {
    static Stream<JsonNode> cases(){return AdminStoreFixture.cases();}
    @ParameterizedTest(name="{index} actual Node admin contract") @MethodSource("cases")
    void sourceJoiNormalizersSchemasUpdateDefaultsAndWireShapesMatch(JsonNode c){var r=new AdminStoreFixture.Rig(c);var response=r.call();assertEquals(c.path("status").asInt(),response.getStatusCode().value(),c.path("name").asText());JsonNode actual=NodeOrderHistoryContractTest.serialized(response.getBody());JsonNode expected=c.get("expected").deepCopy();if("post".equals(c.path("method").asText())&&actual.path("success").asBoolean()){ObjectNode result=(ObjectNode)actual.get("result");assertTrue(org.bson.types.ObjectId.isValid(result.path("_id").asText()));result.put("_id",expected.path("result").path("_id").asText());if(result.has("id"))result.put("id",expected.path("result").path("id").asText());}assertEquals(expected,actual,c.path("name").asText());if("tracking".equals(c.path("query").path("type").asText()))assertEquals(c.path("after").get("pipelines"),OnlineFixture.json(r.pipelines));}
}
