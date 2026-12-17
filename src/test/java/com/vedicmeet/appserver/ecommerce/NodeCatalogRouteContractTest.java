package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.JsonNode;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.LinkedMultiValueMap;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CatalogFixture.*;

/** Actual controller/service/model JSON compared to cached Node handlers; mocked model selection. */
class NodeCatalogRouteContractTest {
    static Stream<JsonNode> routes(){return cases("cases");}
    @ParameterizedTest(name="{index} cached catalog handler") @MethodSource("routes")
    void actualSourceRouteAndJavaControllerOutputs(JsonNode c)throws Exception{
        var selected=c.get("selected");var refs=references(c.path("data").get("category"));var store=mock(EcommerceCatalogStore.class);Document product=null;if(c.get("kind").asText().equals("storefront"))when(store.storefront(anyMap(),any(),any())).thenReturn(new EcommerceCatalogStore.Catalog(rows(selected.get("category")),rows(selected.get("banner")),rows(selected.get("product")),rows(selected.get("offer")),refs));else{product=doc(selected.get("product"));when(store.product(any())).thenReturn(product);when(store.detail(any(),any())).thenReturn(new EcommerceCatalogStore.Detail(product,rows(selected.get("offer")),rows(selected.get("review")),refs));}
        var users=mock(AuthUserService.class);var revoked=mock(TokenRevocationService.class);AuthPrincipal principal=null;if(!c.get("actor").isNull()){principal=new AuthPrincipal(Map.of("role","user"));when(users.loadForHttp(principal)).thenReturn(new Document("_id",new ObjectId(c.get("actor").asText())));}
        var service=new EcommerceCatalogService(store,new EcommerceCatalogModels(MEDIA),CLOCK);var controller=new EcommerceCatalogController(service,users,revoked);var query=new LinkedMultiValueMap<String,String>();map(c.get("query")).forEach((k,v)->{if(v instanceof List<?> list)list.forEach(x->query.add(k,EcommerceValues.string(x)));else query.add(k,EcommerceValues.string(v));});var request=new MockHttpServletRequest();map(c.get("headers")).forEach((k,v)->request.addHeader(k,v));
        var actual=c.get("kind").asText().equals("storefront")?controller.storefront(principal,query,map(c.get("body")),request):controller.product(c.path("params").get("id").asText(),principal,query,map(c.get("body")),request);
        assertEquals(c.get("expected"),canonical(actual),c.get("name").asText());
    }
}
