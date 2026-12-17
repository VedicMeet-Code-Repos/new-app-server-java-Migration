package com.vedicmeet.appserver.payment;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.payment.PaymentReceiptPlan.Channel;

/** Driver command contracts and injected faults only; real transactions live in datastore profile. */
class PaymentReceiptStoreTest {
    MongoTemplate mongo;PaymentReceiptStore store;Map<String,MongoCollection<Document>> cols;Map<String,FindIterable<Document>> finds;
    Document payment,user,ledger,work;ObjectId tx=new ObjectId(),account=new ObjectId(),ledgerId=new ObjectId();
    Map<String,Object> entity=Map.of("id","pay_TEST","method","upi");
    @BeforeEach void setup(){mongo=mock(MongoTemplate.class);cols=new HashMap<>();finds=new HashMap<>();store=new PaymentReceiptStore(mongo,"TEST");
        when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));
        payment=new Document("_id",tx).append("userId",account).append("orderId","order_TEST").append("paymentId","pay_TEST").append("paymentMethod","razorpay").append("currency","INR")
                .append("status","COMPLETED").append("paidAmount",100.0).append("coins",84.75).append("updatedAt",Date.from(java.time.Instant.parse("2026-11-14T12:00:00Z")));
        user=new Document("_id",account).append("name","Test Buyer").append("status",true).append("details",new Document("email","buyer@example.invalid").append("phone","7000000001").append("phonePrefix","91").append("state","Delhi"));
        ledger=new Document("_id",ledgerId).append("transactionId",tx).append("userId",account).append("userType","user").append("transactionType",0).append("coins",84.75);
        when(find(Collections.TRANSACTIONS).first()).thenAnswer(i->payment);when(find(Collections.USERS).first()).thenAnswer(i->user);when(find(Collections.WALLET_TRANSACTIONS).first()).thenAnswer(i->ledger);
        when(find(Collections.JAVA_PAYMENT_RECEIPTS).first()).thenAnswer(i->work);
        doAnswer(i->{work=PaymentReceiptPlan.copy(i.getArgument(0));return null;}).when(collection(Collections.JAVA_PAYMENT_RECEIPTS)).insertOne(any(Document.class));
        when(collection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{Document set=((Document)i.getArgument(1)).get("$set",Document.class);if(set!=null)set.forEach((k,v)->put(work,k,v));return ok();});
        when(collection(Collections.TRANSACTIONS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(ok());when(collection(Collections.WALLET_TRANSACTIONS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(ok());
        when(collection(Collections.USERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(ok());
        when(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("lastValue",5001L));
        when(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(ok());
    }
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String name){return cols.computeIfAbsent(name,n->{MongoCollection<Document> c=mock(MongoCollection.class);FindIterable<Document> f=mock(FindIterable.class);finds.put(n,f);when(c.find(any(Bson.class))).thenReturn(f);return c;});}
    FindIterable<Document> find(String key){collection(key);return finds.get(key);}
    UpdateResult ok(){return UpdateResult.acknowledged(1,1L,null);}
    static void put(Document d,String path,Object value){String[] keys=path.split("\\.");for(int i=0;i<keys.length-1;i++){if(!(d.get(keys[i]) instanceof Document))d.put(keys[i],new Document());d=d.get(keys[i],Document.class);}d.put(keys[keys.length-1],value);}
    void stage(){store.stage(payment,user,entity,ledgerId);}
    Document lease(Channel channel){if(work==null)stage();String c=channel.name().toLowerCase(Locale.ROOT);Document state=work.get("deliveries",Document.class).get(c,Document.class);state.put("status","RUNNING");state.put("token","T"+c);state.put("leaseUntil",new Date(System.currentTimeMillis()+60_000));Document lease=PaymentReceiptPlan.copy(work);lease.put("claimedChannel",channel.name());return lease;}
    @Test void stageJoinsMoneyTransactionAndNeverAllocatesSerialOrSends(){stage();assertEquals("PAYMENT_RECEIPT:"+tx,work.get("_id"));assertEquals(ledgerId,work.get("ledgerId"));assertEquals("26",work.get("year"));assertEquals("PENDING",work.get("deliveries",Document.class).get("email",Document.class).get("status"));assertFalse(work.containsKey("payload"));verifyNoInteractions(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS));}
    @Test void noEmailAndNoPhoneAreExplicitNoRecipientStatesNotDelivered(){user.put("details",new Document());stage();for(String c:List.of("email","clevertap"))assertEquals("NO_RECIPIENT",work.get("deliveries",Document.class).get(c,Document.class).get("status"));}
    @Test void sameLedgerReplayDoesNotInsertAnotherReceipt(){stage();stage();verify(collection(Collections.JAVA_PAYMENT_RECEIPTS),times(1)).insertOne(any(Document.class));}
    @Test void reopenedOrderCannotStageAnotherLedgerUnderOldReceipt(){stage();assertThrows(PaymentReceiptStore.Review.class,()->store.stage(payment,user,entity,new ObjectId()));verify(collection(Collections.JAVA_PAYMENT_RECEIPTS),times(1)).insertOne(any(Document.class));}
    @Test void ownedCreditLedgerMustExistBeforeAnyReceipt(){when(find(Collections.WALLET_TRANSACTIONS).first()).thenReturn(null);assertThrows(PaymentReceiptStore.Review.class,this::stage);verify(collection(Collections.JAVA_PAYMENT_RECEIPTS),never()).insertOne(any(Document.class));}
    @Test void sourcePayloadAndEventAreCompleteBeforeDelivery(){stage();Document event=work.get("event",Document.class);assertEquals(4,event.size());assertEquals("2026-11-14T12:00:00.000Z",event.get("timestamp"));assertEquals("one hundred",work.get("basePayload",Document.class).get("PAID_AMOUNT_IN_WORD"));}
    @Test void prepareAllocatesOneApprovedCounterSerialAndReplayKeepsIt(){Document lease=lease(Channel.EMAIL);PaymentReceiptPlan first=store.prepare(lease),again=store.prepare(lease);
        assertEquals("VM-INV265001",first.payload().get("INVOICE"));assertEquals(first.hash(),again.hash());verify(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS),times(1)).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));}
    @Test void counterRequiresLongApprovedJavaOwnerAndExpectedGenerationWithoutUpsert(){store.prepare(lease(Channel.EMAIL));var q=ArgumentCaptor.forClass(Bson.class);var options=ArgumentCaptor.forClass(FindOneAndUpdateOptions.class);
        verify(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS)).findOneAndUpdate(q.capture(),any(Bson.class),options.capture());Document f=(Document)q.getValue();assertEquals("java",f.get("owner"));assertEquals("TEST",f.get("generation"));assertEquals(true,f.get("approved"));assertEquals("long",f.get("lastValue",Document.class).get("$type"));assertFalse(options.getValue().isUpsert());}
    @Test void allocatedInvoiceHasPersistentUniquePrimaryKeyReservation(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);var claim=ArgumentCaptor.forClass(Document.class);verify(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS)).insertOne(claim.capture());assertEquals("NUMBER:"+p.payload().getString("INVOICE"),claim.getValue().get("_id"));assertEquals(work.get("_id"),claim.getValue().get("receiptId"));}
    @Test void duplicateNumberReservationRequiresReviewRatherThanSilentReuse(){Document l=lease(Channel.EMAIL);doThrow(new org.springframework.dao.DuplicateKeyException("test-only duplicate serial")).when(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS)).insertOne(any(Document.class));assertThrows(PaymentReceiptStore.Review.class,()->store.prepare(l));assertFalse(work.containsKey("payload"));}
    @Test void absentCounterDoesNotGuessFromLedgerCountOrPretendDelivery(){Document lease=lease(Channel.EMAIL);when(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);assertThrows(PaymentReceiptStore.Retry.class,()->store.prepare(lease));assertFalse(work.containsKey("payload"));verify(collection(Collections.WALLET_TRANSACTIONS),never()).countDocuments();}
    @Test void separateChannelsReuseSameAllocatedInvoiceNumber(){store.prepare(lease(Channel.EMAIL));var other=store.prepare(lease(Channel.CLEVERTAP));assertEquals("VM-INV265001",other.payload().get("INVOICE"));verify(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS),times(1)).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));}
    @ParameterizedTest @ValueSource(strings={"paidAmount","coins","orderId","paymentId","userId"})
    void changedFinancialAuthorityRequiresReviewBeforeCounter(String field){Document lease=lease(Channel.EMAIL);payment.put(field,"changed");assertThrows(RuntimeException.class,()->store.prepare(lease));verifyNoInteractions(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS));}
    @Test void changedEmailRequiresReviewRatherThanSendingToAnotherIdentity(){Document lease=lease(Channel.EMAIL);user.get("details",Document.class).put("email","different@example.invalid");assertThrows(PaymentReceiptStore.Review.class,()->store.prepare(lease));}
    @Test void deletedAccountRequiresReview(){Document lease=lease(Channel.EMAIL);user.put("isDeleted",true);assertThrows(PaymentReceiptStore.Review.class,()->store.prepare(lease));}
    @Test void sourcePayloadTamperingCannotReachCounter(){Document lease=lease(Channel.EMAIL);work.get("basePayload",Document.class).put("COINS",9999);assertThrows(PaymentReceiptStore.Review.class,()->store.prepare(lease));verifyNoInteractions(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS));}
    @Test void finalPayloadTamperingCannotDispatch(){Document lease=lease(Channel.EMAIL);var p=store.prepare(lease);work.get("payload",Document.class).put("INVOICE","changed");assertThrows(PaymentReceiptStore.Review.class,()->store.begin(lease,p));verify(collection(Collections.TRANSACTIONS),never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void beginWritesFinancialAndLedgerFencesThenSendingBeforeProvider(){Document lease=lease(Channel.EMAIL);var p=store.prepare(lease);clearInvocations(collection(Collections.JAVA_PAYMENT_RECEIPTS));store.begin(lease,p);
        var order=inOrder(collection(Collections.TRANSACTIONS),collection(Collections.WALLET_TRANSACTIONS),collection(Collections.USERS),collection(Collections.JAVA_PAYMENT_RECEIPTS));order.verify(collection(Collections.TRANSACTIONS)).updateOne(any(Bson.class),eq(new Document("$inc",new Document("__v",1L))));order.verify(collection(Collections.WALLET_TRANSACTIONS)).updateOne(any(Bson.class),any(Bson.class));order.verify(collection(Collections.USERS)).updateOne(any(Bson.class),eq(new Document("$inc",new Document("__v",1L))));order.verify(collection(Collections.JAVA_PAYMENT_RECEIPTS)).updateOne(any(Bson.class),any(Bson.class));assertEquals("SENDING",work.get("deliveries",Document.class).get("email",Document.class).get("status"));}
    @Test void otherChannelPlanCannotUseThisLease(){Document email=lease(Channel.EMAIL);store.prepare(email);var clever=store.prepare(lease(Channel.CLEVERTAP));assertThrows(PaymentReceiptStore.Review.class,()->store.begin(email,clever));}
    @Test void revokedOrReseededCounterCannotAuthorizeAReceiptAllocatedEarlier(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);
        when(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(PaymentReceiptStore.Review.class,()->store.begin(l,p));verify(collection(Collections.TRANSACTIONS),never()).updateOne(any(Bson.class),any(Bson.class));assertEquals("RUNNING",work.get("deliveries",Document.class).get("email",Document.class).get("status"));}
    @Test void dispatchRepeatsApprovedCounterOwnerGenerationAndSerialRange(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);store.begin(l,p);var q=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS),times(2)).updateOne(q.capture(),any(Bson.class));Document f=(Document)q.getAllValues().get(0);assertEquals("java",f.get("owner"));assertEquals("TEST",f.get("generation"));assertEquals(true,f.get("approved"));assertEquals(5001L,f.get("lastValue",Document.class).get("$gte"));Document serial=(Document)q.getAllValues().get(1);assertEquals("NUMBER:VM-INV265001",serial.get("_id"));assertEquals(work.get("_id"),serial.get("receiptId"));}
    @Test void expiredOrReclaimedLeaseCannotPrepare(){Document l=lease(Channel.EMAIL);when(find(Collections.JAVA_PAYMENT_RECEIPTS).first()).thenReturn(null);assertThrows(PaymentReceiptStore.Retry.class,()->store.prepare(l));}
    @Test void acceptedIsLeaseAndHashFencedAndDoesNotTouchWallet(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);store.begin(l,p);store.accepted(l,p);assertEquals("DELIVERED",work.get("deliveries",Document.class).get("email",Document.class).get("status"));verify(collection(Collections.USERS)).updateOne(any(Bson.class),eq(new Document("$inc",new Document("__v",1L))));}
    @Test void recipientFenceRepeatsOriginalContactsAndDoesNotIntroducePublicBookkeepingFields(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);store.begin(l,p);var q=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.USERS)).updateOne(q.capture(),eq(new Document("$inc",new Document("__v",1L))));Document filter=(Document)q.getValue();assertEquals("buyer@example.invalid",filter.get("details.email"));assertEquals("7000000001",filter.get("details.phone"));assertEquals(new Document("$ne",true),filter.get("isDeleted"));}
    @Test void changedRecipientWriteCannotReserveSendingFromAStaleRead(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);when(collection(Collections.USERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertThrows(PaymentReceiptStore.Review.class,()->store.begin(l,p));assertEquals("RUNNING",work.get("deliveries",Document.class).get("email",Document.class).get("status"));}
    @Test void sendingRecoveryNeverReclaimsUncertainDeliveryAsRunnable(){store.claim(Channel.EMAIL);var q=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_PAYMENT_RECEIPTS)).findOneAndUpdate(q.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));assertFalse(((Document)q.getValue()).toJson().contains("SENDING"));}
    @Test void ambiguousSendBecomesReviewNotRetryAndDoesNotAffectOtherChannel(){Document l=lease(Channel.EMAIL);var p=store.prepare(l);store.begin(l,p);store.ambiguous(l);assertEquals("REVIEW_REQUIRED",work.get("deliveries",Document.class).get("email",Document.class).get("status"));assertEquals("PENDING",work.get("deliveries",Document.class).get("clevertap",Document.class).get("status"));}
    @Test void transactionAnnotationsKeepStageMandatoryAndDispatchSeparate()throws Exception{
        assertEquals(Propagation.MANDATORY,PaymentReceiptStore.class.getMethod("stage",Document.class,Document.class,Map.class,Object.class).getAnnotation(Transactional.class).propagation());
        assertEquals("mongoTransactionManager",PaymentReceiptStore.class.getMethod("begin",Document.class,PaymentReceiptPlan.class).getAnnotation(Transactional.class).transactionManager());}
}
