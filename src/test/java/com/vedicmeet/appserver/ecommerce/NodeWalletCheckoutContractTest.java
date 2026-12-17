package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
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

@SuppressWarnings("unchecked")
class NodeWalletCheckoutContractTest {
    static final JsonNode SOURCE=source();static final ObjectId DEBIT=new ObjectId("00000000000000000000005b");
    static JsonNode source(){try(var in=NodeWalletCheckoutContractTest.class.getResourceAsStream("/ecommerce-wallet-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> fixtures(){List<JsonNode> list=new ArrayList<>();SOURCE.path("cases").forEach(list::add);return list.stream();}
    record Run(Map<String,Object> response,List<Document> ledgers,List<Document> notices,List<Document> events,MongoCollection<Document> users){}
    Run run(JsonNode c){MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> users=mock(MongoCollection.class),orders=mock(MongoCollection.class),coupons=mock(MongoCollection.class),cons=mock(MongoCollection.class),ledger=mock(MongoCollection.class),notices=mock(MongoCollection.class),events=mock(MongoCollection.class);
        when(mongo.getCollection("users")).thenReturn(users);when(mongo.getCollection("consultants")).thenReturn(cons);when(mongo.getCollection("ecommerce_orders")).thenReturn(orders);when(mongo.getCollection("ecommerce_coupons")).thenReturn(coupons);when(mongo.getCollection("wallet_transactions")).thenReturn(ledger);when(mongo.getCollection(EcommerceWalletStore.NOTICES)).thenReturn(notices);when(mongo.getCollection("ecommerce_events")).thenReturn(events);
        FindIterable<Document> userQuery=mock(FindIterable.class,RETURNS_SELF);when(users.find(any(Bson.class))).thenReturn(userQuery);when(userQuery.first()).thenReturn(new Document("_id",USER).append("wallet",c.path("balance").isNull()?null:JSON.convertValue(c.path("balance"),Object.class)));
        Map<String,Object> summary=map(c.get("summary"));double amount=EcommerceWalletPlan.coins(summary.get("total")),balance=EcommerceWalletPlan.coins(JSON.convertValue(c.get("balance"),Object.class));
        double remaining=c.has("walletAfter")?c.get("walletAfter").asDouble():EcommerceWalletPlan.coins(EcommerceValues.number(JSON.convertValue(c.get("balance"),Object.class))-amount);
        when(users.findOneAndUpdate(any(Bson.class),anyList(),any(FindOneAndUpdateOptions.class))).thenReturn(c.path("rejectDebit").asBoolean()?null:new Document("_id",USER).append("wallet",remaining));
        FindIterable<Document> consQuery=mock(FindIterable.class,RETURNS_SELF);when(cons.find(any(Bson.class))).thenReturn(consQuery);when(consQuery.first()).thenReturn(new Document("wallet",0));when(cons.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(coupons.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(c.path("capacity").asBoolean()?1:0,1L,null));
        List<Document> insertedOrders=new ArrayList<>(),insertedLedgers=new ArrayList<>(),insertedNotices=new ArrayList<>(),insertedEvents=new ArrayList<>();
        doAnswer(i->{insertedOrders.add(i.getArgument(0));return null;}).when(orders).insertOne(any(Document.class));when(orders.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{Document copy=new Document(insertedOrders.get(0));copy.putAll(((Document)i.getArgument(1)).get("$set",Document.class));return copy;});
        doAnswer(i->{insertedLedgers.add(i.getArgument(0));return null;}).when(ledger).insertOne(any(Document.class));doAnswer(i->{insertedNotices.add(i.getArgument(0));return null;}).when(notices).insertOne(any(Document.class));doAnswer(i->{insertedEvents.add(i.getArgument(0));return null;}).when(events).insertOne(any(Document.class));
        EcommerceCartStore carts=spy(new EcommerceCartStore(mongo,mock(EcommerceCatalogStore.class),mock(EcommerceCatalogService.class),new AppConstants("test-bucket","ap-south-1"),mock(EcommerceCartEngine.class)));
        if(c.path("summaryError").asText().isEmpty())doReturn(summary).when(carts).execute(eq("checkout-summary"),anyMap(),any(),any());else doThrow(new EcommerceValues.Rejected(c.get("summaryError").asText())).when(carts).execute(eq("checkout-summary"),anyMap(),any(),any());
        doReturn(Map.of()).when(carts).execute(eq("clear"),anyMap(),any(),any());doReturn(1L).when(carts).syncUsage(any(),any());
        var models=new EcommerceOrderModels();var store=new EcommerceWalletStore(mongo,carts,new EcommerceCodStore(mongo,carts,mock(EcommerceCartEngine.class),models),models);var service=mock(EcommerceWalletService.class);when(service.pay(anyMap(),any())).thenAnswer(i->store.commit(i.getArgument(0),i.getArgument(1),NOW,number(),ORDER,DEBIT));
        var auth=mock(AuthUserService.class);when(auth.loadForHttp(any())).thenReturn(new Document("_id",USER));var controller=new EcommerceWalletController(service,auth,mock(TokenRevocationService.class));var query=new LinkedMultiValueMap<String,String>();map(c.get("query")).forEach((k,v)->query.add(k,String.valueOf(v)));var req=new MockHttpServletRequest();map(c.get("headers")).forEach(req::addHeader);
        return new Run(controller.pay(new AuthPrincipal(Map.of("role","user")),map(c.get("input")),query,req),insertedLedgers,insertedNotices,insertedEvents,users);
    }
    @ParameterizedTest(name="{index} pinned wallet journey") @MethodSource("fixtures")
    void actualSourceWalletHttpServiceAndSchemasMatch(JsonNode c){Run result=run(c);assertEquals(c.get("expected"),canonical(result.response()),c.get("name").asText());assertEquals(c.get("ledgers").size(),result.ledgers().size());
        for(int i=0;i<result.ledgers().size();i++){Document raw=new Document(result.ledgers().get(i));assertInstanceOf(ObjectId.class,raw.get("_id"));for(String field:List.of("createdAt","updatedAt")){assertInstanceOf(Date.class,raw.get(field));raw.put(field,new java.time.format.DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(((Date)raw.get(field)).toInstant()));}JsonNode expected=c.get("ledgers").get(i).deepCopy();if("cons".equals(raw.get("userType"))){raw.remove("_id");((com.fasterxml.jackson.databind.node.ObjectNode)expected).remove("_id");}assertEquals(expected,canonical(raw),c.get("name")+" ledger "+i);}
        List<JsonNode> sourceEvents=new ArrayList<>();for(JsonNode trace:c.path("trace"))if("event".equals(trace.path("kind").asText()))sourceEvents.add(trace.get("input"));assertEquals(sourceEvents.size(),result.events().size());for(int i=0;i<sourceEvents.size();i++){Document raw=new Document(result.events().get(i));for(String key:List.of("_id","createdAt","updatedAt","__v"))raw.remove(key);assertEquals(sourceEvents.get(i),canonical(raw));}
        List<JsonNode> pushes=new ArrayList<>();for(JsonNode trace:c.path("trace"))if("push".equals(trace.path("kind").asText()))pushes.add(trace.get("args"));assertEquals(pushes.size(),result.notices().size());if(!pushes.isEmpty()){assertEquals(pushes.get(0).get(2).asText(),result.notices().get(0).getString("message"));assertEquals(pushes.get(0).get(3),canonical(result.notices().get(0).get("data")));assertTrue(c.path("trace").findValuesAsText("kind").contains("notification-schema-rejected"),"Actual source history rejects type wallet");}
        for(JsonNode trace:c.path("trace"))if("user-debit".equals(trace.path("kind").asText())){var q=org.mockito.ArgumentCaptor.forClass(Bson.class);var pipeline=org.mockito.ArgumentCaptor.forClass(List.class);verify(result.users()).findOneAndUpdate(q.capture(),pipeline.capture(),any(FindOneAndUpdateOptions.class));assertEquals(trace.get("query"),canonical(q.getValue()));assertEquals(trace.get("pipeline"),canonical(pipeline.getValue()));}
    }
    @Test void onlySyntheticSourceFixturesAreClaimed(){assertTrue(SOURCE.get("evidence").asText().contains("synthetic"));assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",SOURCE.get("sourceCommit").asText());}
}
