package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.JsonNode;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.LinkedMultiValueMap;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

@SuppressWarnings("unchecked") class NodeCodContractTest {
    static Stream<JsonNode> source(){return cases("cases").filter(c->!c.path("policy").asBoolean());}
    record Result(Map<String,Object> response,List<Document> orders,List<Document> events,MongoCollection<Document> coupons,EcommerceCartStore carts){}
    Result run(JsonNode c){MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> order=mock(MongoCollection.class),coupon=mock(MongoCollection.class),event=mock(MongoCollection.class);when(mongo.getCollection("ecommerce_orders")).thenReturn(order);when(mongo.getCollection("ecommerce_coupons")).thenReturn(coupon);when(mongo.getCollection("ecommerce_events")).thenReturn(event);when(order.countDocuments(any(Bson.class),any(CountOptions.class))).thenReturn(1L);when(coupon.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(c.path("consumeAllowed").asBoolean()?1:0,1L,null));var constants=new AppConstants("test-bucket","ap-south-1");var engine=mock(EcommerceCartEngine.class);var carts=spy(new EcommerceCartStore(mongo,mock(EcommerceCatalogStore.class),mock(EcommerceCatalogService.class),constants,engine));if(c.path("summaryError").asText().isEmpty())doReturn(map(c.get("summary"))).when(carts).execute(eq("checkout-summary"),anyMap(),any(),any());else doThrow(new EcommerceValues.Rejected(c.get("summaryError").asText())).when(carts).execute(eq("checkout-summary"),anyMap(),any(),any());doReturn(Map.of()).when(carts).execute(eq("clear"),anyMap(),any(),any());if(c.path("couponError").asText().isEmpty())when(engine.quote(anyMap(),any(),any(),any())).thenReturn(map(c.get("quote")));else when(engine.quote(anyMap(),any(),any(),any())).thenThrow(new EcommerceValues.Rejected(c.get("couponError").asText()));
        List<Document> orders=new ArrayList<>(),events=new ArrayList<>();doAnswer(i->{orders.add(i.getArgument(0));return null;}).when(order).insertOne(any(Document.class));doAnswer(i->{events.add(i.getArgument(0));return null;}).when(event).insertOne(any(Document.class));var models=new EcommerceOrderModels();var store=new EcommerceCodStore(mongo,carts,engine,models);var service=mock(EcommerceCodService.class);when(service.create(anyMap(),any())).thenAnswer(i->store.commit(i.getArgument(0),i.getArgument(1),NOW,number(),ORDER));var users=mock(AuthUserService.class);when(users.loadForHttp(any())).thenReturn(new Document("_id",USER));var controller=new EcommerceOrderController(service,users,mock(TokenRevocationService.class));var query=new LinkedMultiValueMap<String,String>();map(c.get("query")).forEach((k,v)->query.add(k,String.valueOf(v)));var request=new MockHttpServletRequest();map(c.get("headers")).forEach(request::addHeader);Map<String,Object> response=controller.create(new AuthPrincipal(Map.of("role","user")),map(c.get("input")),query,request);return new Result(response,orders,events,coupon,carts);
    }
    @ParameterizedTest(name="{index} actual Node COD handler and order schema") @MethodSource("source")
    void fullControllerStorePlanAndBsonResponseMatchPinnedSource(JsonNode c){var r=run(c);assertEquals(c.get("expected"),canonical(r.response()),c.get("name").asText());if(c.path("expected").path("success").asBoolean()){assertEquals(1,r.orders().size());Document order=r.orders().get(0);assertInstanceOf(org.bson.types.ObjectId.class,order.get("_id"));assertInstanceOf(Date.class,order.get("createdAt"));assertEquals("PENDING",order.get("paymentStatus"));assertEquals(1,r.events().size());Document event=new Document(r.events().get(0));for(String key:List.of("_id","createdAt","updatedAt","__v"))event.remove(key);JsonNode expectedEvent=c.path("trace").findValues("kind").isEmpty()?null:null;for(JsonNode trace:c.path("trace"))if(trace.path("kind").asText().equals("event"))expectedEvent=trace.get("input");assertNotNull(expectedEvent);assertEquals(expectedEvent,canonical(event),"source order event");verify(r.carts()).execute("clear",Map.of(),new EcommerceCartEngine.Actor(USER,"user"),NOW);}else{assertTrue(r.orders().isEmpty());assertTrue(r.events().isEmpty());}}
    @Test void bodyFlagsCannotSkipCouponConsumptionOrPersistFakePaymentProof(){JsonNode c=cases("cases").filter(n->n.path("policy").asBoolean()).findFirst().orElseThrow();var actual=run(c);assertEquals(true,actual.response().get("success"));var result=(Map<?,?>)actual.response().get("result");assertEquals("",result.get("paymentGateway"));assertEquals("",result.get("merchantOrderId"));assertNull(result.get("paymentIntentId"));assertNull(result.get("paidAt"));assertNotEquals(c.get("expected"),canonical(actual.response()),"Explicit security delta,NOT weakened source parity");var update=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(actual.coupons(),times(2)).updateOne(any(Bson.class),update.capture());assertTrue(update.getAllValues().stream().anyMatch(u->((Document)u).containsKey("$inc")),"server must consume coupon despite malicious source-private flag");}
}
