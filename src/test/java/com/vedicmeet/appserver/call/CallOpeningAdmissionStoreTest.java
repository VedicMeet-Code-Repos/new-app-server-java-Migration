package com.vedicmeet.appserver.call;

import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.annotation.Transactional;
import java.util.Date;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallOpeningAdmissionStoreTest {
    CallOpeningPreparationStoreTest f;Document plan,work;CallIntegrationOutboxService outbox;
    CallIntegrationOutboxService.ClaimedJob job;CallOpeningAdmissionStore store;
    @BeforeEach void setup(){
        f=new CallOpeningPreparationStoreTest();f.setup();plan=f.store.prepare(f.request());work=f.work.get(plan.getString("id"));
        work.put("status","RUNNING");work.put("claimToken","test-lease");
        job=new CallIntegrationOutboxService.ClaimedJob(plan.getString("id"),CallOpeningPreparationStore.TYPE,work.get("payload",Document.class),1,List.of(),work);
        outbox=mock(CallIntegrationOutboxService.class);when(outbox.currentClaim(job)).thenAnswer(i->work);
        doAnswer(i->{Document set=((Document)i.getArgument(1)).get("$set",Document.class),anchor=f.row.get("session_info",Document.class).get("opening",Document.class);
            anchor.put("admissionId",set.get("session_info.opening.admissionId"));anchor.put("admissionDigest",set.get("session_info.opening.admissionDigest"));
            return UpdateResult.acknowledged(1L,1L,null);}).when(f.rows).updateOne(any(Bson.class),any(Bson.class));
        doAnswer(i->{Document checkpoints=work.get("work") instanceof Document d?d:new Document();checkpoints.put("openingAdmission",i.getArgument(2));work.put("work",checkpoints);return null;})
                .when(outbox).updateWork(eq(job),eq("openingAdmission"),any());
        store=new CallOpeningAdmissionStore(f.mongo,outbox);
    }
    @Test void admissionTimeAndPendingIdentityAreCommittedOnceBeforeRuntimeEffects()throws Exception{
        Date before=new Date();var first=store.begin(job);var again=store.begin(job);
        assertEquals(first,again);assertTrue(first.startedAt().getTime()>=before.getTime());
        assertEquals(plan.get("id"),first.operationId());assertEquals(plan.get("attemptId"),first.attemptId());
        verify(f.rows).updateOne(any(Bson.class),any(Bson.class));verify(outbox).updateWork(eq(job),eq("openingAdmission"),any());
        verify(outbox,times(2)).fenceClaim(job);
        verify(f.mongo,never()).getCollection(com.vedicmeet.appserver.config.AppConstants.Collections.CALL_INITIATED);
        assertEquals("mongoTransactionManager",CallOpeningAdmissionStore.class.getMethod("begin",CallIntegrationOutboxService.ClaimedJob.class)
                .getAnnotation(Transactional.class).transactionManager());
    }
    @Test void lostWorkerLeaseCannotReadParentOrPinAnAdmission(){
        clearInvocations(f.rows);doThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST")).when(outbox).fenceClaim(job);
        assertThrows(IllegalStateException.class,()->store.begin(job));verifyNoInteractions(f.rows);
        verify(outbox,never()).updateWork(any(CallIntegrationOutboxService.ClaimedJob.class),any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"completed","missed","canceled","progress","rejoin","new-attempt","terminal-pending"})
    void laterOrRetiredParentCannotBeginAnOpening(String phase){
        Document info=f.row.get("session_info",Document.class);
        switch(phase){case "rejoin"->info.put("scheduledRejoin",new Document());case "new-attempt"->info.put("callAttemptId","B");
            case "terminal-pending"->info.put("terminalEffectsPending",true);default->f.row.put("status",phase);}
        assertNull(store.begin(job));verify(f.rows,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @ParameterizedTest @ValueSource(strings={"policy","id","operationId","attemptId","planDigest","startedAt","pendingId"})
    void changedOrMissingAdmissionCheckpointDoesNotGetAFreshTimestamp(String field){
        store.begin(job);work.get("work",Document.class).get("openingAdmission",Document.class).remove(field);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.begin(job));
        verify(f.rows).updateOne(any(Bson.class),any(Bson.class));verify(outbox).updateWork(eq(job),eq("openingAdmission"),any());
    }
    @Test void missingWorkCheckpointWithExistingParentProofIsNotRecreated(){
        store.begin(job);work.remove("work");assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.begin(job));
        verify(f.rows).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void forgedOriginalPlanIsReviewRequiredRatherThanSupersededSuccess(){
        work.get("plan",Document.class).put("attemptId","B");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.begin(job));
        verify(f.rows,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void lostParentClaimDoesNotSaveJobAdmission(){
        doReturn(UpdateResult.acknowledged(0L,0L,null)).when(f.rows).updateOne(any(Bson.class),any(Bson.class));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.begin(job));
        verify(outbox,never()).updateWork(any(CallIntegrationOutboxService.ClaimedJob.class),any(),any());
    }
    @Test void admissionTimeEvidenceIsDefensivelyCopied(){
        var proof=store.begin(job);long at=proof.startedAt().getTime();Date mutable=proof.startedAt();mutable.setTime(1);
        assertEquals(at,proof.startedAt().getTime());assertEquals("CallOpeningAdmissionEvidence[redacted]",proof.toString());
    }
}
