package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.JsonNode;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CartFixture.*;

class NodeCartContractTest {
    static Stream<JsonNode> source(){return cases();}
    @ParameterizedTest(name="{index} actual pinned cart/coupon handler") @MethodSource("source")
    void actualJavaControllerEngineAndSchemasMatchCachedNode(JsonNode c){var data=new Data(c.get("before"));var engine=new EcommerceCartEngine(new EcommerceCatalogModels(MEDIA));var service=mock(EcommerceCartService.class);when(service.execute(anyString(),anyMap(),any())).thenAnswer(i->engine.execute(i.getArgument(0),i.getArgument(1),i.getArgument(2),NOW,data));var users=mock(AuthUserService.class);AuthPrincipal actor=null;if(!c.get("actor").isNull()){actor=new AuthPrincipal(Map.of("role","user"));when(users.loadForHttp(actor)).thenReturn(new Document("_id",new ObjectId(c.get("actor").asText())));}var controller=new EcommerceCartController(service,users,mock(TokenRevocationService.class));String op=c.get("op").asText();Map<String,Object> input=EcommerceCartEngine.object(JSON.convertValue(c.get("input"),Map.class));if("summary".equals(op))input.put("platform",c.path("query").path("platform").asText(""));else if("quote".equals(op))input.put("platform",input.getOrDefault("platform",""));String message=switch(op){case "summary"->"Cart fetched successfully";case "add"->"Added to cart";case "update"->"Cart updated";case "remove"->"Removed from cart";default->"Coupon applied successfully";};var actual=controller.call(op,message,input,actor);assertEquals(c.get("expected"),canonical(actual),c.get("name").asText());assertEquals(c.path("after").get("events"),canonical(data.events),"source event payload");assertEquals(c.path("after").path("usageWrites").size(),data.syncs,"usage refresh calls");if(!data.pipelines.isEmpty())assertEquals(c.path("after").get("pipelines"),canonical(List.of(data.pipelines)),"actual source eligibility pipeline");}
}
