package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockHttpServletRequest;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.ShippingNoticeFixture.*;
import static com.vedicmeet.appserver.ecommerce.ShipmentFixture.NOW;

class NodeShippingNoticeContractTest {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();
    static JsonNode load(){try(var in=NodeShippingNoticeContractTest.class.getResourceAsStream("/shipping-notice-node-735a12d.json")){return JSON.readTree(in);}catch(Exception invalid){throw new ExceptionInInitializerError(invalid);}}
    static Stream<JsonNode> cases(){List<JsonNode> rows=new ArrayList<>();ROOT.path("cases").forEach(rows::add);return rows.stream();}
    @ParameterizedTest(name="{index} Node webhook/save contract") @MethodSource("cases")
    void sourceResponseAndHistoryMatchWithIndependentProviderProof(JsonNode fixture){
        var f=new ShippingNoticeFixture.Rig();f.base.core.rows("ecommerce_orders").clear();f.base.core.rows("ecommerce_orders").add(f.base.models.document(OnlineFixture.map(fixture.get("before")),NOW));Map<String,Object> body=OnlineFixture.map(fixture.get("body"));Document extracted=EcommerceShipmentPlan.extract(body);
        String status=String.valueOf(extracted.get("status"));if(status.isBlank())status="IN_TRANSIT";Document t=f.proof(status).tracking();for(String k:List.of("courierName","courierCompanyId","trackingUrl","estimatedDeliveryDate"))t.remove(k);
        var p=new EcommerceShipmentGateway.Proof("VERIFIED","1001","2001","QA-STORE","QA-AWB",t,new Document("synthetic",true),NOW);doReturn(p).when(f.base.gateway).inspect(any(),any());
        MockHttpServletRequest req=new MockHttpServletRequest();switch(fixture.path("credential").asText()){case "query"->req.setParameter("token",TOKEN);case "wrong"->req.addHeader("x-shiprocket-token","wrong");default->req.addHeader("x-shiprocket-token",TOKEN);}
        var result=new EcommerceShippingNoticeController(f.service,JSON).receive(fixture.get("body").toString(),req);
        assertEquals(fixture.path("httpStatus").asInt(),result.getStatusCode().value());assertEquals(fixture.get("expected"),OnlineFixture.json(result.getBody()),fixture.path("name").asText());
    }
}
