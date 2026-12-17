package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.JsonNode;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.vedicmeet.appserver.ecommerce.OnlineFixture.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.*;
class EcommerceOnlineSafetyTest {
    static Stream<JsonNode> schemas(){return cases("cases").filter(c->!c.path("before").isNull());}
    @ParameterizedTest @MethodSource("schemas") void actualIntentSchemaDefaultsDatesAndReferencesMatchMongoose(JsonNode c){var models=new EcommerceOrderModels();Document nativeRow=models.intent(map(c.get("before")),NOW);assertEquals(c.get("before"),json(models.intentJson(nativeRow,NOW)));assertInstanceOf(org.bson.types.ObjectId.class,nativeRow.get("userId"));assertInstanceOf(Date.class,nativeRow.get("expiresAt"));}
    @Test void runtimeOnlyVerifiesExistingNamespacesAndIndexesNeverCreatesThem(){var rig=new Rig(EcommerceOnlineStateTest.fixture("init PHONEPE"));when(rig.mongo.getCollectionNames()).thenReturn(Set.of());assertThrows(IllegalStateException.class,rig.store::verifyIndexes);verify(rig.mongo,never()).createCollection(org.mockito.ArgumentMatchers.anyString());}
    @Test void missingUniqueMerchantIndexFailsBeforeAnyProviderCreation(){var rig=new Rig(EcommerceOnlineStateTest.fixture("init PHONEPE"));rig.indexed=false;assertEquals(false,rig.call().get("success"));assertTrue(rig.providerRequests.isEmpty());}
    @Test void providerAmountCurrencyMerchantAndOrderAreValidatedBeforeAttachment(){var rig=new Rig(EcommerceOnlineStateTest.fixture("confirm RAZORPAY"));Document intent=rig.first(INTENTS);Map<String,Object> good=map(rig.fixture.get("gatewayResult"));for(var delta:List.of(Map.of("amountPaise",1),Map.of("currency","USD"),Map.of("merchantOrderId","OTHER"),Map.of("receipt","OTHER"),Map.of("orderId","../not-order"),Map.of("key","not-a-public-key"))){Map<String,Object> bad=new LinkedHashMap<>(good);bad.putAll(delta);assertThrows(EcommerceValues.Rejected.class,()->EcommerceOnlineStore.creation(intent,bad,NOW));}good.put("privateSecret","synthetic-private-data");assertFalse(EcommerceOnlineStore.creation(intent,good,NOW).containsKey("privateSecret"));}
    @Test void proofMustBeFreshAndMatchAllStoredFinancialAuthority(){var rig=new Rig(EcommerceOnlineStateTest.fixture("confirm PHONEPE"));var p=rig.store.load(INTENT,new EcommerceCartEngine.Actor(USER,"user"));for(var proof:List.of(new EcommerceOnlineGateway.Proof("PAID","PHONEPE","OTHER","TXN_TEST",23600,"INR",p.intent().getString("merchantOrderId"),NOW),new EcommerceOnlineGateway.Proof("PAID","PHONEPE","OMO_TEST","TXN_TEST",1,"INR",p.intent().getString("merchantOrderId"),NOW),new EcommerceOnlineGateway.Proof("PAID","PHONEPE","OMO_TEST","TXN_TEST",23600,"USD",p.intent().getString("merchantOrderId"),NOW),new EcommerceOnlineGateway.Proof("PAID","PHONEPE","OMO_TEST","TXN_TEST",23600,"INR","OTHER",NOW),new EcommerceOnlineGateway.Proof("PAID","PHONEPE","OMO_TEST","TXN_TEST",23600,"INR",p.intent().getString("merchantOrderId"),new Date(NOW.getTime()+10001))))assertThrows(EcommerceValues.Rejected.class,()->EcommerceOnlineStore.validateProof(p,proof,NOW));}
    @Test void onlyVerifiedMerchantIndexCollisionsCanAdvanceTheReceiptCandidate(){var known=new com.mongodb.MongoWriteException(new com.mongodb.WriteError(11000,"E11000 index: merchant_unique dup key: synthetic",new org.bson.BsonDocument()),new com.mongodb.ServerAddress());assertTrue(EcommerceOnlineStore.merchantCollision(known,Set.of("merchant_unique")));assertFalse(EcommerceOnlineStore.merchantCollision(known,Set.of("other")));known.addLabel("UnknownTransactionCommitResult");assertFalse(EcommerceOnlineStore.merchantCollision(known,Set.of("merchant_unique")));var other=new com.mongodb.MongoWriteException(new com.mongodb.WriteError(11000,"E11000 index: merchant_unique dup key: synthetic",new org.bson.BsonDocument("keyPattern",new org.bson.BsonDocument("_id",new org.bson.BsonInt32(1)))),new com.mongodb.ServerAddress());assertFalse(EcommerceOnlineStore.merchantCollision(other,Set.of("merchant_unique")));}
    @Test void positiveButUnrepresentableSubPaiseAmountNeverDispatches(){assertThrows(EcommerceValues.Rejected.class,()->EcommerceOnlinePlan.amount(Map.of("total",0.004)));assertEquals(1,EcommerceOnlinePlan.paise(EcommerceOnlinePlan.amount(Map.of("total",0.005))));}
    private Document[] completedBinding(String gateway){
        var order=new org.bson.types.ObjectId();String provider="RAZORPAY".equals(gateway)?"order_TEST":"OMO_TEST";
        var intent=new Document("userId",USER).append("cartId",new org.bson.types.ObjectId()).append("merchantOrderId","TEST_COMPLETED_MERCHANT")
                .append("gateway",gateway).append("amount",100).append("amountPaise",10000L).append("currency","INR")
                .append("pricingPlatform","android").append("cartHash","synthetic-hash").append("shipping",new Document())
                .append("status","ORDER_CREATED").append("orderId",order).append("gatewayOrderId",provider);
        var command=new Document("binding",binding(intent)).append("state","COMPLETED").append("orderId",order).append("completedGatewayOrderId",provider);
        return new Document[]{intent,command};
    }
    @Test void completedRazorpayBindingSurvivesSdkObservationRedaction(){var pair=completedBinding("RAZORPAY");assertDoesNotThrow(()->requireBinding(pair[0],pair[1]));assertFalse(pair[1].containsKey("createObservation"));}
    @Test void completedPhonePeBindingSurvivesSdkObservationRedaction(){var pair=completedBinding("PHONEPE");assertDoesNotThrow(()->requireBinding(pair[0],pair[1]));assertFalse(pair[1].containsKey("createObservation"));}
    @Test void completedGatewayPinCannotAuthorizeADifferentLinkedOrder(){var pair=completedBinding("RAZORPAY");pair[1].put("orderId",new org.bson.types.ObjectId());assertThrows(EcommerceValues.Rejected.class,()->requireBinding(pair[0],pair[1]));}
    @Test void completedGatewayPinCannotAuthorizeAChangedProviderOrder(){var pair=completedBinding("RAZORPAY");pair[1].put("completedGatewayOrderId","order_OTHER");assertThrows(EcommerceValues.Rejected.class,()->requireBinding(pair[0],pair[1]));}
    @Test void activeIntentCannotUseACompletedPinInsteadOfProviderObservation(){var pair=completedBinding("RAZORPAY");pair[0].put("status","PAYMENT_PENDING");pair[0].remove("orderId");pair[1].put("state","ACTIVE");assertThrows(EcommerceValues.Rejected.class,()->requireBinding(pair[0],pair[1]));}
    @Test void completedIntentWithoutDurableGatewayPinStillRequiresReview(){var pair=completedBinding("RAZORPAY");pair[1].remove("completedGatewayOrderId");assertThrows(EcommerceValues.Rejected.class,()->requireBinding(pair[0],pair[1]));}
    @Test void onlineKnownAbortYieldsBeforeRetryingOnlyTheMongoOperation(){
        var store=mock(EcommerceOnlineStore.class);var owner=mock(EcommerceWalletService.class);var provider=mock(EcommerceOnlineGateway.class);
        var id=new org.bson.types.ObjectId();var actor=new EcommerceCartEngine.Actor(USER,"user");
        var aborted=new com.mongodb.MongoException(112,"synthetic abort");aborted.addLabel("TransientTransactionError");
        var payment=new EcommerceOnlineStore.Payment(new Document("_id",id).append("userId",USER),new Document());
        when(store.load(id,actor)).thenThrow(aborted).thenThrow(aborted).thenReturn(payment);var order=Map.<String,Object>of("orderNo","TEST_COMPLETED");when(store.existingOrder(payment)).thenReturn(order);
        var pauses=new ArrayList<Integer>();var service=new EcommerceOnlineService(store,owner,provider,mock(com.vedicmeet.appserver.payment.GatewayService.class),true,true,java.time.Clock.fixed(NOW.toInstant(),java.time.ZoneOffset.UTC),()->42,org.bson.types.ObjectId::new,attempt->{assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());pauses.add(attempt);return true;});
        assertSame(order,service.confirm(Map.of("paymentIntentId",id.toHexString()),actor));assertEquals(List.of(0,1),pauses);verify(store,times(3)).load(id,actor);verify(provider,never()).status(any(),any());verify(provider,never()).create(any());
    }
    @Test void onlineUnknownCommitCannotPauseOrReplayEvenWhenAlsoLabelledTransient(){
        var store=mock(EcommerceOnlineStore.class);var owner=mock(EcommerceWalletService.class);var provider=mock(EcommerceOnlineGateway.class);var id=new org.bson.types.ObjectId();var actor=new EcommerceCartEngine.Actor(USER,"user");
        var unknown=new com.mongodb.MongoException(112,"synthetic unknown commit");unknown.addLabel("TransientTransactionError");unknown.addLabel("UnknownTransactionCommitResult");when(store.load(id,actor)).thenThrow(unknown);
        var service=new EcommerceOnlineService(store,owner,provider,mock(com.vedicmeet.appserver.payment.GatewayService.class),true,true,java.time.Clock.fixed(NOW.toInstant(),java.time.ZoneOffset.UTC),()->42,org.bson.types.ObjectId::new,attempt->{fail("Unknown commits must not enter retry backoff");return false;});
        assertEquals("CHECKOUT_COMMIT_OUTCOME_UNKNOWN",assertThrows(EcommerceValues.Rejected.class,()->service.confirm(Map.of("paymentIntentId",id.toHexString()),actor)).getMessage());verify(store).load(id,actor);verify(provider,never()).status(any(),any());verify(provider,never()).create(any());
    }
}
