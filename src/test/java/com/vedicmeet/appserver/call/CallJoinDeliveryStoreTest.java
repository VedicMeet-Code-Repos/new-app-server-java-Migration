package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallJoinDeliveryStoreTest {
    MongoTemplate mongo;MongoCollection<Document> rows,work;CallIntegrationOutboxService outbox;CallJoinAuthority authority;
    CallJoinDeliveryStore store;Map<String,Document> jobs;Document parentWork;CallIntegrationOutboxService.ClaimedJob recovery;
    CallJoinAuthority.Ticket ticket;Document data;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        mongo=mock(MongoTemplate.class);rows=mock(MongoCollection.class);work=mock(MongoCollection.class);outbox=mock(CallIntegrationOutboxService.class);authority=mock(CallJoinAuthority.class);jobs=new HashMap<>();
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(work);
        when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1L,1L,null));
        when(work.find(any(Bson.class))).thenAnswer(i->{Document filter=i.getArgument(0),found=jobs.get(filter.get("_id"));
            if(found!=null&&filter.containsKey("claimToken")&&!Objects.equals(found.get("claimToken"),filter.get("claimToken")))found=null;
            return CallOpeningPreparationStoreTest.found(found);});
        ticket=new CallJoinAuthority.Ticket(CallJoinAuthorityTest.R,CallJoinAuthorityTest.U,CallJoinAuthorityTest.C,CallJoinAuthorityTest.U,"A",1000);
        data=new Document("waitlistId",ticket.waitlistId()).append("roomId","chat-thread").append("channel","chat").append("accessbilities",List.of("chat","audio"));
        when(authority.bind(ticket.target(),data)).thenReturn(ticket);when(authority.current(any(),any())).thenReturn(true);
        doAnswer(i->{String id=i.getArgument(0);jobs.putIfAbsent(id,new Document("_id",id).append("type",i.getArgument(1)).append("owner","java").append("status","PENDING").append("payload",i.getArgument(2)));return null;})
                .when(outbox).enqueue(any(),any(),any());
        Document proof=new Document("roomId",ticket.waitlistId()).append("attemptId","A").append("userId",ticket.userId()).append("consultantId",ticket.consultantId())
                .append("secondAcceptedBy",ticket.consultantId()).append("startTime",new Date(1000)).append("policy",CallAcceptanceEvidence.POLICY);
        recovery=new CallIntegrationOutboxService.ClaimedJob(CallAcceptanceEvidence.jobId(ticket.waitlistId(),"A"),CallAcceptanceEvidence.TYPE,proof,1,List.of(),new Document("claimToken","lease"));
        parentWork=new Document("type",CallAcceptanceEvidence.TYPE).append("payload",proof).append("completedSteps",new ArrayList<String>()).append("work",new Document());
        when(outbox.currentClaim(recovery)).thenAnswer(i->parentWork);
        doAnswer(i->{parentWork.get("work",Document.class).put(i.getArgument(1),i.getArgument(2));return null;}).when(outbox).updateWork(eq(recovery),any(),any());
        doAnswer(i->{parentWork.getList("completedSteps",String.class).add(i.getArgument(1));return null;}).when(outbox).markStep(eq(recovery),any());
        store=new CallJoinDeliveryStore(mongo,outbox,authority,new ObjectMapper());
    }
    @Test void ordinaryRejoinsGetNewDurableJobsAndDoNotResetCallOrBilling(){
        String first=store.enqueue(ticket.target(),data),second=store.enqueue(ticket.target(),data);
        assertNotEquals(first,second);assertEquals(2,jobs.size());assertEquals(CallJoinDeliveryStore.POLICY,jobs.get(first).get("payload",Document.class).get("policy"));
        verifyNoMoreInteractionsExceptFences();
    }
    private void verifyNoMoreInteractionsExceptFences(){
        verify(rows,times(2)).updateOne(argThat((Bson b)->"progress".equals(((Document)b).get("status"))&&"A".equals(((Document)b).get("session_info.callAttemptId"))),
                argThat((Bson b)->((Document)b).containsKey("$inc")&&!((Document)b).containsKey("$set")));
    }
    @Test void recoveryChildAndReceiptAreIdempotentAndShareTransaction()throws Exception{
        store.enqueueRecovery(recovery,ticket.target(),data);store.enqueueRecovery(recovery,ticket.target(),data);
        assertEquals(1,jobs.size());assertTrue(parentWork.getList("completedSteps",String.class).contains("JOIN_ENQUEUED"));
        assertEquals(jobs.keySet().iterator().next(),parentWork.get("work",Document.class).get("joinDeliveryId"));
        verify(outbox).enqueue(any(),eq(CallJoinDeliveryStore.TYPE),any());
        assertEquals("mongoTransactionManager",CallJoinDeliveryStore.class.getMethod("enqueueRecovery",CallIntegrationOutboxService.ClaimedJob.class,String.class,Map.class).getAnnotation(Transactional.class).transactionManager());
    }
    @Test void oldBestEffortCheckpointNeedsReviewNotInventedAck(){
        parentWork.getList("completedSteps",String.class).add("JOIN_EMITTED");
        assertThrows(CallAcceptanceEvidence.ReviewRequired.class,()->store.enqueueRecovery(recovery,ticket.target(),data));assertTrue(jobs.isEmpty());
    }
    @Test void missingOrChangedChildCannotBeHiddenByACompletedCheckpoint(){
        store.enqueueRecovery(recovery,ticket.target(),data);jobs.clear();
        assertThrows(CallAcceptanceEvidence.ReviewRequired.class,()->store.enqueueRecovery(recovery,ticket.target(),data));
    }
    @Test void parentRaceCannotInsertAnUnboundJoinJob(){
        when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0L,0L,null));
        assertThrows(IllegalStateException.class,()->store.enqueue(ticket.target(),data));assertTrue(jobs.isEmpty());
    }
    @Test void lostRecoveryLeaseCannotEvenReadCallAuthority(){
        doThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST")).when(outbox).fenceClaim(recovery);
        assertThrows(IllegalStateException.class,()->store.enqueueRecovery(recovery,ticket.target(),data));verifyNoInteractions(authority,rows);
    }
    @Test void wrongRecipientCannotReceiveRecoveryPayload(){
        assertThrows(CallAcceptanceEvidence.ReviewRequired.class,()->store.enqueueRecovery(recovery,ticket.consultantId(),data));assertTrue(jobs.isEmpty());
    }
    @Test void completionRequiresRealPositiveAckEvidenceNotAStatusLabel(){
        assertThrows(CallJoinDeliveryStore.ReviewRequired.class,()->store.finish(recovery,null,new Document("status","ACKED").append("ok",0).append("clients",1).append("replies",0)));
        verify(outbox,never()).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));
    }
    @Test void replacedAttemptInsideRecoveryTransactionCannotEnqueueForNewCall(){
        when(authority.bind(ticket.target(),data)).thenReturn(new CallJoinAuthority.Ticket(ticket.waitlistId(),ticket.userId(),ticket.consultantId(),ticket.target(),"B",2000));
        store.enqueueRecovery(recovery,ticket.target(),data);assertTrue(jobs.isEmpty());verifyNoInteractions(rows);
        verify(outbox,never()).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),any());
    }
}
