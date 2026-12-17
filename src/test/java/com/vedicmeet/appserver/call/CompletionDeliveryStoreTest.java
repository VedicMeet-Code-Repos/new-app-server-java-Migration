package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.UpdateOptions;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CompletionDeliveryStoreTest {
    MongoTemplate mongo;CallIntegrationOutboxService outbox;CallCompletionDeliveryStore store;Document row;CallIntegrationOutboxService.ClaimedJob job;Map<String,MongoCollection<Document>> collections;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){mongo=mock(MongoTemplate.class);outbox=mock(CallIntegrationOutboxService.class);collections=new HashMap<>();when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));
        store=new CallCompletionDeliveryStore(mongo,outbox);row=new Document("_id","R").append("status","completed").append("user_id","U").append("consultant_id","C").append("session_info",new Document("callOwner","java").append("callAttemptId","A"));
        var proof=CallCompletionEvidence.from(row,new Date(1));row.get("session_info",Document.class).put("completionId",proof.id());job=new CallIntegrationOutboxService.ClaimedJob(proof.id(),"CALL_COMPLETION_EFFECTS",proof.binding(),1,List.of(),new Document("claimToken","T"));
        when(collection(Collections.WAITLISTS).find(any(Bson.class))).thenAnswer(i->{FindIterable<Document> found=mock(FindIterable.class);when(found.first()).thenAnswer(inv->row);return found;});
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));}
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String key){return collections.computeIfAbsent(key,k->mock(MongoCollection.class));}
    @ParameterizedTest @ValueSource(strings={"attempt","owner","user","consultant"}) void differentCurrentAuthorityCannotDeletePendingRecordsOrNotify(String field){switch(field){case "attempt"->row.get("session_info",Document.class).put("callAttemptId","B");case "owner"->row.get("session_info",Document.class).put("callOwner","node");case "user"->row.put("user_id","X");case "consultant"->row.put("consultant_id","X");}
        assertThrows(CallCompletionDeliveryStore.Superseded.class,()->store.committed(job));verifyNoInteractions(collection(Collections.CALL_INITIATED));}
    @Test void pendingDeletionHasTransactionalParentAndExactOriginalScope(){store.deletePending(job);verify(outbox).fenceClaim(job);verify(collection(Collections.CALL_INITIATED)).deleteMany(new Document("owner","java").append("attemptId","A").append("roomId","R").append("userId","U").append("consultantId","C"));}
    @Test void repeatedGraceUsesInsertOnlyAbsoluteDeadlineAndCompletionOwner(){store.scheduleGrace(job,new Date(12345));var f=ArgumentCaptor.forClass(Bson.class);var u=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.JAVA_CALL_TIMERS)).updateOne(f.capture(),u.capture(),any(UpdateOptions.class));assertEquals(job.id(),((Document)f.getValue()).get("completionId"));Document inserted=((Document)u.getValue()).get("$setOnInsert",Document.class);assertEquals(new Date(12345),inserted.get("dueAt"));assertEquals("A",inserted.get("attemptId"));assertFalse(((Document)u.getValue()).containsKey("$set"));}
    @Test void staleLeaseCannotUnblockTheOriginalReceipt(){doThrow(new IllegalStateException("lease lost")).when(outbox).fenceClaim(job);assertThrows(IllegalStateException.class,()->store.finish(job));verify(collection(Collections.WAITLISTS),never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void arbitraryJobIdCannotBecomeACommittedCompletion(){job.payload().put("completionId","forged");assertThrows(IllegalArgumentException.class,()->store.committed(job));verify(mongo,never()).getCollection(Collections.WAITLISTS);}
    @Test void finalDeliveryAcknowledgementRequiresTheOriginalBusyReceipt(){store.finish(job);var filters=ArgumentCaptor.forClass(Bson.class);
        verify(collection(Collections.WAITLISTS),times(2)).updateOne(filters.capture(),any(Bson.class));
        assertEquals(job.id(),((Document)filters.getAllValues().get(1)).get("session_info.completionBusyId"));}
    @Test void runtimeCleanupUsesOneAttemptAndPartyFencedScriptNotRoomOnlyDeletes(){StringRedisTemplate redis=mock(StringRedisTemplate.class);var proof=CallCompletionEvidence.from(row,new Date(1));when(redis.execute(any(DefaultRedisScript.class),anyList(),anyString(),anyString(),anyString(),anyString())).thenReturn(1L);
        new CallCompletionRuntimeRepository(redis).clean(proof);verify(redis).execute(any(DefaultRedisScript.class),eq(List.of("R","lock:consultant-call:C",CallAcceptanceEvidence.retirementKey("R","A"))),eq("A"),eq("U"),eq("C"),eq(""));verify(redis,never()).delete(anyString());verify(redis,never()).opsForHash();}
    @Test void mutationsHaveActualExternalTransactionBoundaries()throws Exception{assertNotNull(CallCompletionDeliveryStore.class.getMethod("deletePending",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class));assertNotNull(CallCompletionDeliveryStore.class.getMethod("finish",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class));assertNotNull(CallCompletionDeliveryStore.class.getMethod("scheduleGrace",CallIntegrationOutboxService.ClaimedJob.class,Date.class).getAnnotation(Transactional.class));}
}
