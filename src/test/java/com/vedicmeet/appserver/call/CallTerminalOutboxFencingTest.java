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
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallTerminalOutboxFencingTest {
    @Test void pausedBookingFormDeferralRetainsOriginalClaimFenceAndRetryBudget(){setup();job=new CallIntegrationOutboxService.ClaimedJob("J","BOOKING_CHAT_FORM",new Document(),2,List.of(),new Document("claimToken","lease-A"));when(collection.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));outbox.deferBookingForm(job);var q=ArgumentCaptor.forClass(Bson.class);var u=ArgumentCaptor.forClass(Bson.class);verify(collection).updateOne(q.capture(),u.capture());assertEquals("lease-A",((Document)q.getValue()).get("claimToken"));assertEquals(-1,((Document)u.getValue()).get("$inc",Document.class).get("attempts"));assertEquals("PENDING",((Document)u.getValue()).get("$set",Document.class).get("status"));assertTrue(((Document)u.getValue()).get("$unset",Document.class).containsKey("claimToken"));}
    @Test void lostBookingFormClaimCannotDeferReplacementWorker(){setup();job=new CallIntegrationOutboxService.ClaimedJob("J","BOOKING_CHAT_FORM",new Document(),2,List.of(),new Document("claimToken","lease-A"));when(collection.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertThrows(IllegalStateException.class,()->outbox.deferBookingForm(job));}
    MongoTemplate mongo;MongoCollection<Document> collection;FindIterable<Document> found;CallIntegrationOutboxService outbox;CallIntegrationOutboxService.ClaimedJob job;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){mongo=mock(MongoTemplate.class);collection=mock(MongoCollection.class);found=mock(FindIterable.class);
        when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(collection);when(collection.find(any(Bson.class))).thenReturn(found);outbox=new CallIntegrationOutboxService(mongo);
        job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_EFFECTS",new Document(),2,List.of(),new Document("claimToken","lease-A"));}
    @Test void eachClaimGetsFreshTokenAndExplicitJavaOwner(){outbox.claimNextDue();var update=ArgumentCaptor.forClass(Bson.class);verify(collection).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        Document set=((Document)update.getValue()).get("$set",Document.class);assertEquals("java",set.get("owner"));assertFalse(set.getString("claimToken").isBlank());}
    @ParameterizedTest @ValueSource(strings={"step","work","completed","transaction"}) void lostLeaseCannotMutateNewWorkersState(String action){
        when(collection.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->execute(action));var filter=ArgumentCaptor.forClass(Bson.class);verify(collection).updateOne(filter.capture(),any(Bson.class));
        assertEquals(new Document("_id","J").append("owner","java").append("status","RUNNING").append("claimToken","lease-A"),filter.getValue());}
    @ParameterizedTest @ValueSource(strings={"step","work","completed","transaction"}) void currentLeaseCanCheckpoint(String action){
        when(collection.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));assertDoesNotThrow(()->execute(action));}
    void execute(String action){switch(action){case "step"->outbox.markStep(job,"socket");case "work"->outbox.updateWork(job,"selection",new Document());case "completed"->outbox.markCompleted(job);case "transaction"->outbox.fenceClaim(job);}}
    @Test void missingClaimEvidenceIsNotAnUnfencedFallback(){job=new CallIntegrationOutboxService.ClaimedJob("J","CALL_TERMINAL_EFFECTS",new Document(),1,List.of(),new Document());assertThrows(IllegalStateException.class,()->outbox.requireClaim(job));verifyNoInteractions(collection);}
    @Test void lostLeaseCannotPassPreEffectCheck(){assertThrows(IllegalStateException.class,()->outbox.requireClaim(job));}
    @Test void currentLeasePassesPreEffectCheck(){when(found.first()).thenReturn(new Document("_id","J"));assertDoesNotThrow(()->outbox.requireClaim(job));}
    @Test void retryIsAlsoFencedAndDoesNotOverwriteNewLease(){outbox.retryOrFail(job,new IllegalStateException("test"),8);var filter=ArgumentCaptor.forClass(Bson.class);verify(collection).updateOne(filter.capture(),any(Bson.class));assertEquals("lease-A",((Document)filter.getValue()).get("claimToken"));}
    @Test void workFieldCannotInjectNestedUpdates(){assertThrows(IllegalArgumentException.class,()->outbox.updateWork(job,"$bad.path",1));verifyNoInteractions(collection);}
}
