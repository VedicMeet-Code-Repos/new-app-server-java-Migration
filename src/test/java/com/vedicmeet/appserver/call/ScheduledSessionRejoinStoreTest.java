package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Command/fault tests; real rollback and Lua run only in the separate datastore profile. */
class ScheduledSessionRejoinStoreTest {
    MongoTemplate mongo;CallIntegrationOutboxService outbox;ScheduledSessionRejoinStore store;Document row;Map<String,MongoCollection<Document>> collections;Map<String,FindIterable<Document>> cursors;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){mongo=mock(MongoTemplate.class);outbox=mock(CallIntegrationOutboxService.class);collections=new HashMap<>();cursors=new HashMap<>();
        when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));store=new ScheduledSessionRejoinStore(mongo,outbox);row=ScheduledSessionRejoinServiceTest.row();row.get("session_info",Document.class).remove("scheduledRejoin");
        when(cursor(Collections.WAITLISTS).first()).thenAnswer(i->row);when(cursor(Collections.USERS).first()).thenReturn(new Document("name","Caller"));when(cursor(Collections.CONSULTANTS).first()).thenReturn(new Document());
        when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{var changes=((Document)i.getArgument(1)).get("$set",Document.class);
            row.get("session_info",Document.class).put("scheduledRejoin",changes.get(ScheduledSessionRejoinStore.PATH));return row;});
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{Document set=((Document)i.getArgument(1)).get("$set",Document.class);
            return new Document(set).append("revision",4L).append("dueAt",new Date(System.currentTimeMillis()+100_000));});
        when(collection(Collections.JAVA_CALL_TIMERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.CALL_INITIATED).updateOne(any(Bson.class),any(Bson.class),any(com.mongodb.client.model.UpdateOptions.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
    }
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String name){return collections.computeIfAbsent(name,k->{MongoCollection<Document> c=mock(MongoCollection.class);FindIterable<Document> f=mock(FindIterable.class);cursors.put(k,f);when(c.find(any(Bson.class))).thenReturn(f);return c;});}
    FindIterable<Document> cursor(String c){collection(c);return cursors.get(c);}
    CallIntegrationOutboxService.ClaimedJob job(){String id=ScheduledSessionRejoinStore.op(row).getString("id");return new CallIntegrationOutboxService.ClaimedJob(id,"CALL_SESSION_REJOIN",ScheduledSessionRejoinStore.binding(row).append("operationId",id),1,List.of(),new Document("claimToken","T"));}
    @Test void preparationClaimsOnceAndCommitsFlagTimersPendingRecordAndRequiredWorkWithoutMovingMoney(){
        store.prepare(row,"C");var filter=ArgumentCaptor.forClass(Bson.class);var change=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.WAITLISTS)).findOneAndUpdate(filter.capture(),change.capture(),any(FindOneAndUpdateOptions.class));Document f=(Document)filter.getValue(),set=((Document)change.getValue()).get("$set",Document.class);
        assertEquals("java",f.get("session_info.callOwner"));assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("progress",f.get("status"));assertEquals("session",f.get("used_for"));
        assertEquals(new Document("$ne",true),f.get("session_info.sessionMeta.isConsultantCancelled"));assertEquals(true,set.get("session_info.sessionMeta.isConsultantCancelled"));assertFalse(set.containsKey("timeLap.startTime"));assertFalse(set.containsKey("status"));
        var pending=ArgumentCaptor.forClass(Document.class);verify(collection(Collections.CALL_INITIATED)).insertOne(pending.capture());Document p=pending.getValue();assertNull(p.get("userPayload"));assertEquals(true,p.get("isAcceptedByUser"));assertEquals(false,p.get("isAcceptedByConsultant"));
        assertEquals("R",p.get("roomId"));assertEquals("A",p.get("attemptId"));assertEquals("java",p.get("owner"));verify(outbox).enqueue(eq(job().id()),eq("CALL_SESSION_REJOIN"),eq(job().payload()));verifyNoInteractions(collection(Collections.WALLET_TRANSACTIONS));
    }
    @Test void lostSingleWinnerClaimDoesNotReserveClocksInsertPendingOrEnqueue(){when(collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertNull(store.prepare(row,"C"));verifyNoInteractions(collection(Collections.JAVA_CALL_TIMERS),collection(Collections.CALL_INITIATED),outbox);}
    @Test void requiredOutboxFailurePropagatesAndCannotBeTreatedAsRejoinSuccess(){doThrow(new IllegalStateException("required work insert")).when(outbox).enqueue(any(),any(),any());assertThrows(IllegalStateException.class,()->store.prepare(row,"C"));}
    @Test void missingOriginalDurationReservationAbortsRatherThanManufacturingBillingTime(){when(collection(Collections.JAVA_CALL_TIMERS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(IllegalStateException.class,()->store.prepare(row,"C"));verifyNoInteractions(collection(Collections.CALL_INITIATED),outbox);}
    @ParameterizedTest @ValueSource(strings={"owner","attempt","user","consultant","status","mode","id"}) void malformedSnapshotCannotWrite(String type){switch(type){case "owner"->row.get("session_info",Document.class).put("callOwner","node");case "attempt"->row.get("session_info",Document.class).remove("callAttemptId");
        case "user"->row.remove("user_id");case "consultant"->row.remove("consultant_id");case "status"->row.put("status","completed");case "mode"->row.put("used_for","private_call");case "id"->row.remove("_id");}
        assertThrows(IllegalArgumentException.class,()->store.prepare(row,"C"));verifyNoInteractions(mongo,outbox);}
    @Test void wrongAuthenticatedConsultantCannotUseAValidSnapshot(){assertThrows(IllegalArgumentException.class,()->store.prepare(row,"other"));verifyNoInteractions(mongo,outbox);}
    @Test void readyFenceRepeatsOriginalRevisionsAndGenerationsForBothClocks(){store.prepare(row,"C");clearInvocations(collection(Collections.JAVA_CALL_TIMERS),collection(Collections.WAITLISTS));var job=job();
        store.ready(job,new ScheduledSessionRejoinRedis.Runtime("ARMING",new Date(2000),new Date(1000),""));verify(outbox).fenceClaim(job);var f=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TIMERS),times(2)).updateOne(f.capture(),any(Bson.class));
        for(var filter:f.getAllValues()){Document d=(Document)filter;assertEquals(job.id(),d.get("rejoinId"));assertEquals("A",d.get("attemptId"));assertEquals(4L,d.get("revision"));assertNotNull(d.get("generation"));assertEquals("REJOIN_ARMING",d.get("status"));}
    }
    @Test void acceptedRecoveryNeverResetsBillingStartAndCancelsOnlyOriginalRejoinMissedGeneration(){store.prepare(row,"C");ScheduledSessionRejoinStore.op(row).put("state","READY");clearInvocations(collection(Collections.WAITLISTS),collection(Collections.JAVA_CALL_TIMERS));var job=job();
        store.accepted(job,new ScheduledSessionRejoinRedis.Runtime("ACCEPTED",new Date(2000),new Date(1000),"C"));verify(outbox).fenceClaim(job);
        var f=ArgumentCaptor.forClass(Bson.class);var u=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_CALL_TIMERS)).updateOne(f.capture(),u.capture());assertEquals("CALL_MISSED:R",((Document)f.getValue()).get("_id"));assertEquals(job.id(),((Document)f.getValue()).get("rejoinId"));
        var changed=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.WAITLISTS)).updateOne(any(Bson.class),changed.capture());assertFalse(((Document)changed.getValue()).toJson().contains("timeLap"));verifyNoInteractions(collection(Collections.WALLET_TRANSACTIONS));
    }
    @Test void delayedQueueRestoresLookupAndPayloadAtTheOriginalRingTimeNotAtEveryRetry(){store.prepare(row,"C");clearInvocations(collection(Collections.WAITLISTS));
        long started=1_800_000_000_000L;store.ready(job(),new ScheduledSessionRejoinRedis.Runtime("ARMING",new Date(started+120_000),new Date(started+60_000),""));
        var update=ArgumentCaptor.forClass(Bson.class);var options=ArgumentCaptor.forClass(com.mongodb.client.model.UpdateOptions.class);
        verify(collection(Collections.CALL_INITIATED)).updateOne(any(Bson.class),update.capture(),options.capture());assertTrue(options.getValue().isUpsert());
        Document pending=((Document)update.getValue()).get("$set",Document.class);assertEquals(new Date(started),pending.get("createdAt"));assertEquals(started,pending.get("consultantPayload",Document.class).get("sentAt"));
        assertEquals(false,pending.get("isAcceptedByConsultant"));assertNull(pending.get("userPayload"));
    }
    @Test void failedPendingLookupRestoreCannotPublishReady(){store.prepare(row,"C");clearInvocations(collection(Collections.WAITLISTS));
        when(collection(Collections.CALL_INITIATED).updateOne(any(Bson.class),any(Bson.class),any(com.mongodb.client.model.UpdateOptions.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->store.ready(job(),new ScheduledSessionRejoinRedis.Runtime("ARMING",new Date(2000),new Date(1000),"")));
        verify(collection(Collections.WAITLISTS),never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void expiredRejoinReleasesTimeoutInsteadOfCreatingANewBillingClock(){store.prepare(row,"C");clearInvocations(collection(Collections.JAVA_CALL_TIMERS));store.expired(job());var updates=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.JAVA_CALL_TIMERS),times(2)).updateOne(any(Bson.class),updates.capture());assertEquals("PENDING",((Document)updates.getAllValues().get(0)).get("$set",Document.class).get("status"));assertEquals("CANCELLED",((Document)updates.getAllValues().get(1)).get("$set",Document.class).get("status"));}
    @Test void allBusinessMutationStagesRequireMongoTransactions()throws Exception{
        assertNotNull(ScheduledSessionRejoinStore.class.getMethod("prepare",Document.class,String.class).getAnnotation(Transactional.class));
        assertNotNull(ScheduledSessionRejoinStore.class.getMethod("ready",CallIntegrationOutboxService.ClaimedJob.class,ScheduledSessionRejoinRedis.Runtime.class).getAnnotation(Transactional.class));
        assertNotNull(ScheduledSessionRejoinStore.class.getMethod("accepted",CallIntegrationOutboxService.ClaimedJob.class,ScheduledSessionRejoinRedis.Runtime.class).getAnnotation(Transactional.class));
        assertNotNull(ScheduledSessionRejoinStore.class.getMethod("expired",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class));
    }
}
