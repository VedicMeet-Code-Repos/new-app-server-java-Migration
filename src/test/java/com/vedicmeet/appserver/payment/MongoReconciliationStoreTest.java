package com.vedicmeet.appserver.payment;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.MetaConversionsClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Driver command/fault tests, not real Mongo predicate or concurrency execution. */
@SuppressWarnings("unchecked")
class MongoReconciliationStoreTest {
    MongoTemplate mongo; MongoCollection<Document> txs,users; PhonePeGatewayClient phone;
    PaytmGatewayClient paytm; MetaConversionsClient meta; VerifiedPaymentConfirmationService confirms;
    MongoReconciliationStore store; Document row;
    @BeforeEach void setup(){
        mongo=mock(MongoTemplate.class);txs=mock(MongoCollection.class);users=mock(MongoCollection.class);
        phone=mock(PhonePeGatewayClient.class);paytm=mock(PaytmGatewayClient.class);meta=mock(MetaConversionsClient.class);confirms=mock(VerifiedPaymentConfirmationService.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(txs);when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        store=new MongoReconciliationStore(mongo,confirms,phone,paytm,meta);
        row=new Document("_id",new ObjectId()).append("userId",new ObjectId()).append("orderId","ORDER").append("paymentMethod","phonepe")
                .append("paymentGateway","phonepe").append("status","INITIATED").append("paidAmount",100.0).append("coins",84.75).append("currency","INR").append("metaEventRetryCount",0);
        when(txs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
    }
    @Test void claimPinsAllFinancialFieldsRetryAndPendingEligibilityWithoutUpsert(){
        assertTrue(store.claimPoll(row));var q=ArgumentCaptor.forClass(Bson.class);var u=ArgumentCaptor.forClass(Bson.class);
        verify(txs).updateOne(q.capture(),u.capture());
        assertEquals(PaymentConfirmationSnapshot.capture(row).claimFilter().append("metaEventFired",new Document("$ne",true)).append("metaEventRetryCount",new Document("$eq",0).append("$lt",10)),q.getValue());
        assertEquals(new Document("$inc",new Document("metaEventRetryCount",1)),u.getValue());verifyNoInteractions(phone,paytm,confirms,meta);
    }
    @Test void lostRetryCasIsNotClaimed(){when(txs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertFalse(store.claimPoll(row));}
    @ParameterizedTest @ValueSource(doubles={-1,0.5,10,11,Double.NaN,Double.POSITIVE_INFINITY})
    void malformedOrExhaustedRetryDoesNotWrite(double n){row.put("metaEventRetryCount",n);assertFalse(store.claimPoll(row));verifyNoInteractions(txs);}
    @Test void missingNullOrStringRetryDoesNotInventAZero(){for(Object n:Arrays.asList(null,"0")){row.put("metaEventRetryCount",n);assertFalse(store.claimPoll(row));}row.remove("metaEventRetryCount");assertFalse(store.claimPoll(row));verifyNoInteractions(txs);}
    @ParameterizedTest @ValueSource(strings={"COMPLETED","paid","FAILED","CANCELLED"})
    void terminalRowsCannotConsumeRetryOrBeMarkedFailed(String state){row.put("status",state);assertFalse(store.claimPoll(row));store.markTransactionFailed(row);verifyNoInteractions(txs);}
    @Test void sourceGatewayEligibilityExcludesRazorpayAndInvalidLegacyIds(){
        row.put("paymentGateway","razorpay");assertFalse(store.claimPoll(row));row.put("paymentGateway",null);row.put("orderId","order_EXCLUDED");assertFalse(store.claimPoll(row));
        row.put("orderId","LEGACY");assertTrue(store.claimPoll(row));row.remove("paymentGateway");assertTrue(store.claimPoll(row));
    }
    @Test void malformedActorOrIdentityAndAlreadyClaimedMetaCannotPoll(){
        Document invalid=new Document(row);invalid.put("_id",row.get("_id").toString());assertFalse(store.claimPoll(invalid));invalid=new Document(row);invalid.put("userId",null);assertFalse(store.claimPoll(invalid));
        invalid=new Document(row);invalid.put("metaEventFired",true);assertFalse(store.claimPoll(invalid));verifyNoInteractions(txs);
    }
    @Test void failurePinsOriginalFinancialSnapshotAndClaimedRetryNotOnlyId(){
        row.put("metaEventRetryCount",9);store.markTransactionFailed(row);var q=ArgumentCaptor.forClass(Bson.class);
        verify(txs).updateOne(q.capture(),eq(new Document("$set",new Document("status","FAILED"))));
        assertEquals(PaymentConfirmationSnapshot.capture(row).claimFilter().append("metaEventRetryCount",10L),q.getValue());
    }
    @Test void unavailableFailedOrSuccessEnumIsAnErrorNotAProviderDecision(){
        for(var status:PaymentReconciliationService.ReconStatus.values()){
            when(phone.statusDetails("ORDER")).thenReturn(ProviderPaymentStatus.unavailable(status));
            when(paytm.statusDetails("ORDER")).thenReturn(ProviderPaymentStatus.unavailable(status));
            assertEquals(PaymentReconciliationService.ReconStatus.ERROR,store.phonePeStatus("ORDER"));assertEquals(PaymentReconciliationService.ReconStatus.ERROR,store.paytmStatus("ORDER"));
        }
        when(phone.statusDetails("ORDER")).thenReturn(null);assertEquals(PaymentReconciliationService.ReconStatus.ERROR,store.phonePeStatus("ORDER"));verifyNoInteractions(txs,confirms,meta);
    }
    @Test void explicitAvailableProviderFailureStillPreservesTerminalPolicy(){
        when(phone.statusDetails("ORDER")).thenReturn(new ProviderPaymentStatus(true,PaymentReconciliationService.ReconStatus.FAILED,Map.of("state","FAILED")));
        assertEquals(PaymentReconciliationService.ReconStatus.FAILED,store.phonePeStatus("ORDER"));
    }
    @Test void confirmationPassesOriginalCandidateNotRecapturedOrderStrings(){store.confirmPayment(row);verify(confirms).reconciliation(same(row));}
    @Test void metaClaimRequiresSameFinancialOwnerOrderAndCompletedStatus(){
        assertFalse(store.claimMetaEvent(row));var q=ArgumentCaptor.forClass(Bson.class);
        verify(txs).findOneAndUpdate(q.capture(),any(Bson.class),any(com.mongodb.client.model.FindOneAndUpdateOptions.class));
        assertEquals(PaymentConfirmationSnapshot.capture(row).claimFilter().append("status",new Document("$in",List.of("COMPLETED","paid"))).append("metaEventFired",new Document("$ne",true)),q.getValue());
    }
    @Test void metaIdentityDoesNotIntroduceAnEmailFallbackAbsentFromNode(){
        FindIterable<Document> found=mock(FindIterable.class);when(users.find(any(Bson.class))).thenReturn(found);when(found.projection(any(Bson.class))).thenReturn(found);
        when(found.first()).thenReturn(new Document("_id",row.get("userId")).append("details",new Document("email","test@example.invalid")));
        store.fireMetaPurchaseEvent(row);verify(meta).purchase(row,row.get("userId").toString());
        when(found.first()).thenReturn(new Document("details",new Document("phone","7000000001")));store.fireMetaPurchaseEvent(row);verify(meta).purchase(row,"7000000001");
    }
}
