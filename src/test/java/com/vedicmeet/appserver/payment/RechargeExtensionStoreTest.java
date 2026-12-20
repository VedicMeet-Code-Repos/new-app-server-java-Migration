package com.vedicmeet.appserver.payment;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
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

/** Real adapter queries/faults with fake driver. NOT proof of real transactions or concurrency. */
class RechargeExtensionStoreTest {
    MongoTemplate mongo;Map<String,MongoCollection<Document>> cols;Map<String,FindIterable<Document>> finds;
    RechargeExtensionStore store;Document ledger,row,timer,work;List<Document> rows;
    ObjectId ledgerId=new ObjectId(),user=new ObjectId(),cons=new ObjectId(),room=new ObjectId();
    @BeforeEach void setup(){
        mongo=mock(MongoTemplate.class);cols=new HashMap<>();finds=new HashMap<>();store=new RechargeExtensionStore(mongo,true);
        when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));
        ledger=new Document("_id",ledgerId).append("userId",user).append("transactionType",0).append("userType","user").append("coins",105.0);
        row=new Document("_id",room).append("user_id",user.toHexString()).append("consultant_id",cons.toHexString()).append("status","progress")
                .append("requested_time",300.0).append("timeLap",new Document("startTime",new Date(100)))
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("holdAmount",100.0));
        timer=new Document("_id","CALL_TIMEOUT:"+room).append("owner","java").append("type","CALL_TIMEOUT").append("roomId",room.toHexString())
                .append("userId",user.toHexString()).append("consultantId",cons.toHexString()).append("attemptId","A")
                .append("revision",1L).append("generation","G").append("status","RUNNING").append("claimToken","OLD")
                .append("dueAt",new Date(System.currentTimeMillis()+120_000));
        rows=new ArrayList<>(List.of(row));
        when(find(Collections.WALLET_TRANSACTIONS).first()).thenAnswer(i->ledger);
        when(find(Collections.JAVA_RECHARGE_EXTENSIONS).first()).thenAnswer(i->work);
        when(find(Collections.WAITLISTS).first()).thenAnswer(i->row);
        doAnswer(i->{java.util.Collection<Document> out=i.getArgument(0);out.addAll(rows);return out;})
                .when(find(Collections.WAITLISTS)).into(any(java.util.Collection.class));
        when(find(Collections.JAVA_CALL_TIMERS).first()).thenAnswer(i->timer);
        when(find(Collections.CONSULTANTS).first()).thenReturn(new Document("price",new Document("default",13.0)));
        doAnswer(i->{work=new Document(i.getArgument(0,Document.class));return null;}).when(collection(Collections.JAVA_RECHARGE_EXTENSIONS)).insertOne(any(Document.class));
        when(collection(Collections.JAVA_RECHARGE_EXTENSIONS).updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{work.putAll(((Document)i.getArgument(1)).get("$set",Document.class));return ok();});
        when(collection(Collections.JAVA_CALL_TIMERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(ok());
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(ok());
        when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(row);
    }
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String name){return cols.computeIfAbsent(name,n->{MongoCollection<Document> c=mock(MongoCollection.class);FindIterable<Document> f=mock(FindIterable.class);finds.put(n,f);when(c.find(any(Bson.class))).thenReturn(f);when(f.limit(anyInt())).thenReturn(f);return c;});}
    FindIterable<Document> find(String n){collection(n);return finds.get(n);}
    UpdateResult ok(){return UpdateResult.acknowledged(1,1L,null);}
    long stage(){return store.stage(ledgerId,user,100);}
    Document lease(){stage();work.put("status","RUNNING");work.put("claimToken","T");return new Document(work);}
    void pendingTimer(){var u=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TIMERS)).updateOne(any(Bson.class),u.capture());timer.putAll(((Document)u.getValue()).get("$set",Document.class));}
    @Test void stagesFlooredWholeSecondIncrementsWithLedgerAndAttemptProof(){WaitlistEntryTrackingService tracking=mock(WaitlistEntryTrackingService.class);
        when(tracking.beforeUpdate(any(Bson.class))).thenReturn(row);store.setWaitlistTracking(tracking);
        assertEquals(Math.floor(100*60.0/13)*1000,stage()); // Node 87622a7 floors the added seconds
        assertEquals("PENDING",work.get("status"));assertEquals(ledgerId,work.get("ledgerId"));assertEquals(100.0,work.get("coins"));assertEquals(105.0,work.get("ledgerCoins"));assertEquals(13.0,work.get("sourcePrice"));
        var f=ArgumentCaptor.forClass(Bson.class);var u=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).findOneAndUpdate(f.capture(),u.capture(),any(FindOneAndUpdateOptions.class));
        assertEquals("A",((Document)f.getValue()).get("session_info.callAttemptId"));assertEquals("java",((Document)f.getValue()).get("session_info.callOwner"));
        Document update=(Document)u.getValue();assertEquals(Math.floor(100*60.0/13),update.get("$inc",Document.class).get("requested_time"));
        assertEquals(Math.floor(100*60.0/13),update.get("$push",Document.class).get("logs",Document.class).get("actionTimeAdded"));assertEquals(100.0,update.get("$inc",Document.class).get("session_info.holdAmount"));
        assertEquals("added_to_wallet",update.get("$push",Document.class).get("logs",Document.class).get("callStatus"));
        verify(tracking).beforeUpdate(f.getValue());verify(tracking).updated(row,update);
    }
    @Test void creditBuyingLessThanOneWholeSecondGrantsNoTimeAndNoHoldChange(){
        when(find(Collections.CONSULTANTS).first()).thenReturn(new Document("price",new Document("default",9000.0)));
        assertEquals(0,store.stage(ledgerId,user,100)); // 100 * 60 / 9000 = 0.67 s
        assertEquals("NO_EXTENSION",work.get("status"));assertEquals("ADDED_SECONDS_BELOW_ONE",work.get("reason"));
        verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        verify(collection(Collections.JAVA_CALL_TIMERS),never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void timeoutLeaseIsInvalidatedInTheFinancialTransaction(){stage();var u=ArgumentCaptor.forClass(Bson.class);var f=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TIMERS)).updateOne(f.capture(),u.capture());
        assertEquals("G",((Document)f.getValue()).get("generation"));assertEquals("RUNNING",((Document)f.getValue()).get("status"));Document d=(Document)u.getValue();
        assertEquals("RECHARGE_PENDING",d.get("$set",Document.class).get("status"));assertEquals(1L,d.get("$set",Document.class).get("rechargeSequence"));assertTrue(d.get("$unset",Document.class).containsKey("claimToken"));}
    @Test void noActiveCallReceiptCanNeverAttachToALaterCall(){rows.clear();assertEquals(0,stage());assertEquals("NO_ACTIVE_CALL",work.get("status"));rows.add(row);assertEquals(0,stage());
        verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verify(collection(Collections.JAVA_RECHARGE_EXTENSIONS),times(1)).insertOne(any(Document.class));}
    @Test void zeroBaseBonusOnlyCreditCannotGrantCallTime(){assertEquals(0,store.stage(ledgerId,user,0));assertEquals("ZERO_BASE_COINS",work.get("reason"));verify(collection(Collections.WAITLISTS),never()).find(any(Bson.class));}
    @Test void sameLedgerReplayDoesNotIncrementSessionAgain(){long once=stage();assertEquals(once,stage());verify(collection(Collections.WAITLISTS),times(1)).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));}
    @Test void missingCreditCannotStageAnyWork(){ledger=null;assertThrows(IllegalStateException.class,this::stage);verify(collection(Collections.JAVA_RECHARGE_EXTENSIONS),never()).insertOne(any(Document.class));}
    @Test void baseCoinsCannotExceedActualLedger(){ledger.put("coins",99);assertThrows(IllegalStateException.class,this::stage);}
    @Test void featureOffRollsBackRatherThanSilentlyLosingAJavaCallsCreditTime(){assertThrows(IllegalStateException.class,()->new RechargeExtensionStore(mongo,false).stage(ledgerId,user,100));verify(collection(Collections.WAITLISTS),never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));}
    @Test void sourceNodeCallIsReviewOnlyAndNeverMutated(){row.get("session_info",Document.class).put("callOwner","node");assertEquals(0,stage());assertEquals("CALL_NOT_JAVA_OWNED",work.get("reason"));verify(collection(Collections.JAVA_CALL_TIMERS),never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void multipleProgressRowsCannotExtendAnArbitraryCall(){rows.add(new Document(row));assertEquals(0,stage());assertEquals("MULTIPLE_ACTIVE_CALLS",work.get("reason"));}
    @ParameterizedTest @ValueSource(strings={"owner","attemptId","userId","consultantId","roomId","type"})
    void changedTimerBindingRequiresReview(String field){timer.put(field,"different");assertEquals(0,stage());assertEquals("TIMER_NOT_PROVEN",work.get("reason"));}
    @ParameterizedTest @ValueSource(strings={"ARMING","FAILED_TO_ARM","COMPLETED","RETIRED"})
    void nonRunnableTimerIsNotResurrected(String state){timer.put("status",state);assertEquals(0,stage());assertEquals("REVIEW_REQUIRED",work.get("status"));}
    @Test void alreadyDueClockDoesNotGrantNewTime(){timer.put("dueAt",new Date(100));assertEquals(0,stage());assertEquals("EXPIRED",work.get("status"));}
    @Test void invalidCurrentPriceCreatesVisibleReviewNotInfinity(){when(find(Collections.CONSULTANTS).first()).thenReturn(new Document("price",new Document("default",0)));assertEquals(0,stage());assertEquals("PRICE_INVALID",work.get("reason"));}
    @Test void lostParentWriteThrowsBeforeTimerOrCompletionOfReceipt(){when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);assertThrows(IllegalStateException.class,this::stage);verify(collection(Collections.JAVA_CALL_TIMERS),never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void lostTimerWriteThrowsToRollbackWalletLedgerAndParent(){when(collection(Collections.JAVA_CALL_TIMERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertThrows(IllegalStateException.class,this::stage);assertEquals("PREPARING",work.get("status"));}
    @Test void pendingGroupAccumulatesItsOriginalAnchorNotRetryTime(){long anchor=timer.getDate("dueAt").getTime()-10_000;timer.put("status","RECHARGE_PENDING");timer.put("rechargeSequence",1L);
        timer.put("recharge",new Document("groupId","GROUP").append("baseSequence",0L).append("anchorMillis",anchor).append("totalMillis",10_000L));stage();pendingTimer();
        var plan=RechargeClockPlan.from(timer);assertEquals(2,plan.sequence());assertEquals(anchor,plan.anchorMillis());assertEquals(10_000+work.getLong("addedMillis"),plan.totalMillis());}
    @Test void prepareUsesLatestCumulativePlanAndSameImmutableCredit(){Document l=lease();pendingTimer();var p=store.prepare(l);assertEquals(work.getLong("sequence"),p.sequence());assertEquals(room.toHexString(),p.roomId());}
    @Test void ledgerChangedAfterCreditCannotAuthorizeRedis(){Document l=lease();pendingTimer();ledger.put("coins",999);assertThrows(IllegalStateException.class,()->store.prepare(l));}
    @Test void receiptCannotChangeItsDuration(){Document l=lease();pendingTimer();work.put("addedMillis",1L);assertThrows(IllegalStateException.class,()->store.prepare(l));}
    @Test void replacedAttemptIsSupersededBeforeRedis(){Document l=lease();pendingTimer();row.get("session_info",Document.class).put("callAttemptId","B");assertNull(store.prepare(l));assertEquals("SUPERSEDED",work.get("status"));}
    @ParameterizedTest @ValueSource(strings={"PREPARING","PARTIAL","ENDED"})
    void nonAcceptedRejoinCannotReceiveMoreTime(String state){row.get("session_info",Document.class).put("scheduledRejoin",new Document("id","SESSION_REJOIN:"+"a".repeat(64)).append("state",state));
        assertEquals(0,stage());assertEquals("CALL_BINDING_INVALID",work.get("reason"));}
    @Test void acceptedRejoinStillRequiresAnOriginalRejoinId(){row.get("session_info",Document.class).put("scheduledRejoin",new Document("state","ACCEPTED"));assertEquals(0,stage());assertEquals("CALL_BINDING_INVALID",work.get("reason"));}
    @Test void acceptedRejoinCarriesItsOriginalIdentityThroughPlanAndCheckpoint(){String id="SESSION_REJOIN:"+"a".repeat(64);row.get("session_info",Document.class).put("scheduledRejoin",new Document("id",id).append("state","ACCEPTED"));timer.put("rejoinId",id);
        Document l=lease();pendingTimer();assertEquals(id,store.prepare(l).rejoinId());}
    @Test void endedRejoinCannotCheckpointPreviouslyAppliedPlan(){String id="SESSION_REJOIN:"+"a".repeat(64);row.get("session_info",Document.class).put("scheduledRejoin",new Document("id",id).append("state","ACCEPTED"));timer.put("rejoinId",id);
        Document l=lease();pendingTimer();var p=store.prepare(l);row.get("session_info",Document.class).get("scheduledRejoin",Document.class).put("state","ENDED");store.applied(l,p,false);assertEquals("SUPERSEDED",work.get("status"));}
    @Test void checkpointedEarlierReceiptNeverReappliesRedis(){Document l=lease();pendingTimer();timer.put("rechargeAppliedSequence",1L);timer.put("rechargeAppliedGeneration","G");assertNull(store.prepare(l));assertEquals("APPLIED",work.get("status"));}
    @Test void checkpointRequiresOriginalPlanAndParentWrite(){Document l=lease();pendingTimer();var p=store.prepare(l);clearInvocations(collection(Collections.JAVA_CALL_TIMERS));store.applied(l,p,false);assertEquals("APPLIED",work.get("status"));
        verify(collection(Collections.WAITLISTS)).updateOne(any(Bson.class),eq(new Document("$inc",new Document("session_info.rechargeClockCheckpoints",1L))));
        var f=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TIMERS)).updateOne(f.capture(),any(Bson.class));assertEquals("RECHARGE_PENDING",((Document)f.getValue()).get("status"));assertEquals(1L,((Document)f.getValue()).get("rechargeSequence"));}
    @Test void replayOfOldLeaseCannotCheckpoint(){Document l=lease();pendingTimer();when(find(Collections.JAVA_RECHARGE_EXTENSIONS).first()).thenReturn(null);assertThrows(RechargeExtensionStore.RetryLater.class,()->store.prepare(l));}
    @Test void financialAdmissionRequiresAnExistingOuterTransaction()throws Exception{assertEquals(Propagation.MANDATORY,RechargeExtensionStore.class.getMethod("stage",Object.class,Object.class,double.class).getAnnotation(Transactional.class).propagation());}
}
