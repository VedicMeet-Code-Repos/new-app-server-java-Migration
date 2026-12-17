package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostCallStoreTest {
    MongoTemplate mongo;CallIntegrationOutboxService outbox;CallPostCallStore store;Document p,row;CallIntegrationOutboxService.ClaimedJob job;Map<String,MongoCollection<Document>> collections;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){mongo=mock(MongoTemplate.class);outbox=mock(CallIntegrationOutboxService.class);collections=new HashMap<>();when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));
        p=PostCallTestFixtures.payload();job=PostCallTestFixtures.job(p);row=PostCallTestFixtures.waitlist(p);store=new CallPostCallStore(mongo,outbox);
        when(outbox.currentClaim(job)).thenAnswer(i->job.raw());when(collection(Collections.WAITLISTS).find(any(Bson.class))).thenAnswer(i->{FindIterable<Document> found=mock(FindIterable.class);when(found.first()).thenAnswer(j->row);return found;});
        when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));}
    @SuppressWarnings("unchecked") MongoCollection<Document> collection(String name){return collections.computeIfAbsent(name,k->mock(MongoCollection.class));}
    @ParameterizedTest @ValueSource(strings={"status","owner","attempt","user","consultant","post-id","receipt","end","duration"})
    void changedSettlementCannotBecomeRewardAuthority(String field){switch(field){case "status"->row.put("status","canceled");case "owner"->row.get("session_info",Document.class).put("callOwner","node");
        case "attempt"->row.get("session_info",Document.class).put("callAttemptId","B");case "user"->row.put("user_id","X");case "consultant"->row.put("consultant_id","X");
        case "post-id"->row.get("session_info",Document.class).put("postCallId","different");case "receipt"->row.get("session_info",Document.class).put("completionId","different");
        case "end"->row.get("timeLap",Document.class).put("endTime",new java.util.Date());case "duration"->row.get("onCompletion",Document.class).put("callDurationInSeconds",180);}
        assertThrows(PostCallEvidence.ReviewRequired.class,()->store.claimReward(job));verify(collection(Collections.JAVA_INTEGRATION_OUTBOX),never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void currentWorkerTokenIsMandatoryEvenWhenIdAndRunningStatusMatch(){job.raw().put("claimToken","new-worker");var stale=new CallIntegrationOutboxService.ClaimedJob(job.id(),job.type(),job.payload(),1,List.of(),new Document("claimToken","T"));
        when(outbox.currentClaim(stale)).thenReturn(job.raw());assertThrows(PostCallEvidence.ReviewRequired.class,()->store.validate(stale));verify(mongo,never()).getCollection(Collections.WAITLISTS);}
    @Test void rewardClaimUsesTheOriginalWorkerAndParentBeforeAnyFunds(){var claim=store.claimReward(job);assertTrue(claim.apply());assertEquals(2.0,claim.reward());
        var filter=ArgumentCaptor.forClass(Bson.class);verify(collection(Collections.JAVA_INTEGRATION_OUTBOX)).updateOne(filter.capture(),any(Bson.class));Document f=(Document)filter.getValue();
        assertEquals("T",f.get("claimToken"));assertEquals("java",f.get("owner"));assertEquals("CALL_POST_PROCESSING",f.get("type"));assertEquals("RUNNING",f.get("status"));assertTrue(f.containsKey("completedSteps"));
        verify(outbox).fenceClaim(job);verify(collection(Collections.WAITLISTS)).updateOne(eq(PostCallEvidence.parentFilter(p)),any(Bson.class));}
    @Test void aRecordedRewardRequiresItsMatchingAmountAndNeverClaimsItAgain(){job.raw().put("completedSteps",List.of(CallPostCallMoneyService.STEP));job.raw().put("work",new Document("verifiedReward",2.0));
        assertFalse(store.claimReward(job).apply());verify(collection(Collections.JAVA_INTEGRATION_OUTBOX),never()).updateOne(any(Bson.class),any(Bson.class));
        job.raw().get("work",Document.class).put("verifiedReward",5);assertThrows(PostCallEvidence.ReviewRequired.class,()->store.claimReward(job));}
    @Test void lostRewardMarkerCannotProceedAsIfItOwnedTheReward(){when(collection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertThrows(IllegalStateException.class,()->store.claimReward(job));}
    @Test void parentWriteFenceFailureNeverClaimsAnyReward(){when(collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(PostCallEvidence.ReviewRequired.class,()->store.claimReward(job));verify(collection(Collections.JAVA_INTEGRATION_OUTBOX),never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void finalAcknowledgementCannotHideAnUncommittedReward(){assertThrows(IllegalStateException.class,()->store.finish(job));}
    @Test void finalAcknowledgementAlsoRequiresTheVerifiedRewardAmount(){job.raw().put("completedSteps",List.of(CallPostCallMoneyService.STEP));job.raw().put("work",new Document("verifiedReward",5.0));
        assertThrows(PostCallEvidence.ReviewRequired.class,()->store.finish(job));}
    @Test void rewardHelperRequiresTheMoneyTransactionAndHistoryOwnsATransaction()throws Exception{
        assertEquals(Propagation.MANDATORY,CallPostCallStore.class.getMethod("claimReward",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class).propagation());
        assertNotNull(CallPostCallStore.class.getMethod("finish",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class));}
}
