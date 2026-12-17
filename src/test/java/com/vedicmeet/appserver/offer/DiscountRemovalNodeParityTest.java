package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual cached controller/Joi/Mongoose casting/timestamp observations; no native transaction proof. */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class DiscountRemovalNodeParityTest {
    static final ObjectMapper JSON=ActiveOfferNodeParityTest.JSON;
    static final JsonNode ROOT;
    static {try(var in=DiscountRemovalNodeParityTest.class.getResourceAsStream("/discount-cancel-node-735a12d.json")){
        ROOT=JSON.readTree(Objects.requireNonNull(in));
    }catch(Exception failure){throw new ExceptionInInitializerError(failure);}}
    static Stream<JsonNode> all(){return StreamSupport.stream(ROOT.path("cases").spliterator(),false);}
    static Stream<JsonNode> cases(){return all().filter(c->!"release".equals(c.path("op").asText()));}
    static Stream<JsonNode> releases(){return all().filter(c->"release".equals(c.path("op").asText()));}
    static JsonNode named(String name){return all().filter(c->name.equals(c.path("name").asText())).findFirst().orElseThrow();}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceHttpAndServiceContractsWithExplicitAtomicWritePlan(JsonNode c)throws Exception{
        var rig=new Fixture(c);try(var ignored=rig.bind()){
            assertEquals(c.path("expected"),rig.invoke(),c.path("name").asText());
        }
        // Deliberate improvement: malformed IDs cannot perform the source's incidental coupon write,
        // and first-write failure stops the second operation. Native rollback needs a real Mongo TX.
        var expected=c.path("queries");String error=c.path("expected").path("body").path("error").asText();
        if(error.startsWith("Cast to ObjectId failed"))expected=JSON.createArrayNode();
        else if("offers".equals(c.path("fail").asText())){var first=JSON.createArrayNode();first.add(expected.get(0));expected=first;}
        assertEquals(ActiveOfferNodeParityTest.canonical(expected),ActiveOfferNodeParityTest.canonical(JSON.valueToTree(rig.queries)),c.path("name").asText());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    }
    @ParameterizedTest(name="{index}") @MethodSource("releases")
    void sourceReleaseAndJavaWaitlistCancellationNeverReadOrRewriteDiscountUsage(JsonNode c){
        assertTrue(c.path("expected").path("success").asBoolean());
        assertEquals(1,c.path("queries").size());assertEquals("waitlists",c.path("queries").get(0).path("collection").asText());
        var rig=new DiscountCancellationRegressionTest.Rig();Object source=OfferSegmentRegressionTest.decode(c.path("waitlist"));
        if(source instanceof Document row&&row.containsKey("coupon"))rig.changed.put("coupon",row.get("coupon"));
        if(source==null)when(rig.waitlists.findOneAndUpdate(any(Bson.class),any(Bson.class),any(com.mongodb.client.model.FindOneAndUpdateOptions.class))).thenReturn(null);
        TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(rig.factory,new Object());
        try{rig.store.cancelWaitlist(DiscountCancellationRegressionTest.WAIT,DiscountCancellationRegressionTest.USER,"left");}
        finally{TransactionSynchronizationManager.unbindResource(rig.factory);TransactionSynchronizationManager.clear();}
        verify(rig.mongo,never()).getCollection(Collections.USER_OFFER_STATES);verify(rig.mongo,never()).getCollection(Collections.USER_COUPON_STATES);
    }
    @Test void pinnedSchemaAndReferenceAreExplicit(){
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",ROOT.path("sourceCommit").asText());
        assertEquals("17.13.3",ROOT.path("joiVersion").asText());assertEquals("8.14.1",ROOT.path("mongooseVersion").asText());
        assertEquals(54,ROOT.path("cases").size());assertEquals(5,ROOT.path("sourceHashes").size());
    }
    @Test void directRemovalFailsClosedWithoutBoundMongoTransaction(){
        var rig=new Fixture(named("counts-1-1"));
        assertEquals("OFFER_CANCELLATION_TRANSACTION_REQUIRED",assertThrows(IllegalStateException.class,()->rig.store.cancel(ROOT.path("actor").asText(),null,null)).getMessage());
        assertTrue(rig.queries.isEmpty());
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try{assertThrows(IllegalStateException.class,()->rig.store.cancel(ROOT.path("actor").asText(),null,null));assertTrue(rig.queries.isEmpty());}
        finally{TransactionSynchronizationManager.clear();}
    }
    @Test void compatibilityConstructorCannotBypassRequiredCancellationRepository(){
        var mongo=mock(MongoTemplate.class);var service=new OfferConsumeService(mongo,mock(OfferLockService.class),mock(UserSegmentService.class),mock(AdminCouponsV2Service.class));
        assertEquals("OFFER_CANCELLATION_STORE_REQUIRED",assertThrows(IllegalStateException.class,()->service.cancelActiveOffer(ROOT.path("actor").asText(),null,null)).getMessage());verifyNoInteractions(mongo);
    }
    @Test void repositoryDeclaresTheRealMongoTransactionManager()throws Exception{
        var annotation=OfferCancellationStore.class.getMethod("cancel",Object.class,Object.class,Object.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertNotNull(annotation);assertEquals("mongoTransactionManager",annotation.transactionManager());
    }
    @SuppressWarnings("unchecked") static final class Fixture {
        final JsonNode spec;final MongoTemplate mongo=mock(MongoTemplate.class);final MongoDatabaseFactory factory=mock(MongoDatabaseFactory.class);
        final MongoCollection<Document> offers=mock(MongoCollection.class),coupons=mock(MongoCollection.class);final List<JsonNode> queries=new ArrayList<>();
        final OfferCancellationStore store;final OfferConsumeService consume;final OfferController controller;
        Fixture(JsonNode spec){
            this.spec=spec;when(mongo.getMongoDatabaseFactory()).thenReturn(factory);when(mongo.getCollection(Collections.USER_OFFER_STATES)).thenReturn(offers);when(mongo.getCollection(Collections.USER_COUPON_STATES)).thenReturn(coupons);
            when(offers.updateMany(any(Bson.class),any(Bson.class))).thenAnswer(c->update("offers","user_offer_states",c.getArgument(0),c.getArgument(1)));
            when(coupons.updateMany(any(Bson.class),any(Bson.class))).thenAnswer(c->update("coupons","user_coupon_states",c.getArgument(0),c.getArgument(1)));
            store=new OfferCancellationStore(mongo,Clock.fixed(Instant.parse(spec.path("when").asText()),ZoneOffset.UTC));
            consume=new OfferConsumeService(mongo,mock(OfferLockService.class),mock(UserSegmentService.class),mock(AdminCouponsV2Service.class),store);
            controller=new OfferController(mock(OfferAnalyticsService.class),mock(OfferEngineService.class),consume,mock(AdminCouponsV2Service.class));
        }
        UpdateResult update(String stage,String collection,Object filter,Object update){
            queries.add(JSON.createObjectNode().put("collection",collection).set("filter",ActiveOfferNodeParityTest.encode(filter)));
            ((com.fasterxml.jackson.databind.node.ObjectNode)queries.get(queries.size()-1)).set("update",ActiveOfferNodeParityTest.encode(update));
            if(stage.equals(spec.path("fail").asText()))throw new IllegalStateException("synthetic-"+stage+"-write");
            long count=spec.path(stage).asLong();return UpdateResult.acknowledged(count,count,null);
        }
        Map<String,Object> input(){return (Map<String,Object>)OfferSegmentRegressionTest.decode(spec.path("input"));}
        JsonNode invoke(){
            if("service".equals(spec.path("op").asText()))return JSON.valueToTree(consume.cancelActiveOffer(input().get("userId"),input().get("offerRuleId"),input().get("variantId")));
            var response=controller.removeOffer(input());return JSON.createObjectNode().put("status",response.getStatusCode().value()).set("body",JSON.valueToTree(response.getBody()));
        }
        AutoCloseable bind(){
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(factory,new Object());
            return ()->{TransactionSynchronizationManager.unbindResource(factory);TransactionSynchronizationManager.clear();};
        }
    }
}
