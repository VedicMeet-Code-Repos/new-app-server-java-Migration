package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.*;
import static com.vedicmeet.appserver.ecommerce.ShipmentFixture.*;

class NodeShippingContractTest {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();
    static JsonNode load(){try(var in=NodeShippingContractTest.class.getResourceAsStream("/ecommerce-shipping-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(){List<JsonNode> rows=new ArrayList<>();ROOT.path("cases").forEach(rows::add);return rows.stream();}
    @ParameterizedTest(name="{index} Node shipment route/save contract") @MethodSource("cases")
    void publicResponsesAndPersistedHistoryMatchActualNodeSaveHooks(JsonNode c){
        var r=new Rig();r.core.rows("ecommerce_orders").clear();if(!c.path("missing").asBoolean())r.core.rows("ecommerce_orders").add(r.models.document(OnlineFixture.map(c.get("before")),NOW));r.core.rows("users").clear();if(!c.path("user").isNull())r.core.rows("users").add(new Document(OnlineFixture.map(c.get("user"))).append("_id",USER));
        Operation op=Operation.valueOf(c.path("operation").asText());Document ack=new Document(OnlineFixture.map(c.get("response")));
        doReturn(ack).when(r.gateway).dispatch(any(),any(),any());
        doAnswer(i->{Document command=i.getArgument(0),order=i.getArgument(1);var p=r.proof(command,order,"VERIFIED");Document tracking=op==Operation.SYNC?EcommerceShipmentPlan.extract(OnlineFixture.map(c.get("response"))):p.tracking();if("CANCELLED".equals(EcommerceShipmentPlan.status(tracking.get("status")).get("orderStatus")))tracking.put("parentCancellationConfirmed",true);return new EcommerceShipmentGateway.Proof("VERIFIED",p.providerId(),p.shipmentId(),p.channelId(),p.awb(),tracking,ack,NOW);}).when(r.gateway).inspect(any(),any());
        var auth=mock(AuthUserService.class);when(auth.loadForHttp(any())).thenReturn(new Document("_id",ADMIN));var controller=new EcommerceShipmentController(r.service,auth,mock(TokenRevocationService.class));AuthPrincipal admin=new AuthPrincipal(Map.of("role","admin"));Map<String,Object> input=OnlineFixture.map(c.get("input"));
        Map<String,Object> actual=switch(op){case CREATE->controller.create(admin,input,null);case AWB->controller.awb(admin,input,null);case PICKUP->controller.pickup(admin,input,null);case SYNC->controller.sync(admin,input,null);};
        if(!c.path("protectedDifference").asText().isBlank()){assertFalse((Boolean)actual.get("success"),c.path("name").asText());assertTrue(r.core.rows("wallet_transactions").isEmpty());return;}
        assertEquals(c.get("expected"),OnlineFixture.json(actual),c.path("name").asText());
        if(c.path("requests").isEmpty())verify(r.gateway,never()).dispatch(any(),any(),any());else verify(r.gateway,times(1)).dispatch(any(),any(),any());
    }
}
