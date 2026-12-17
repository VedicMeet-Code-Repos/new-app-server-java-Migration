package com.vedicmeet.appserver.telephony;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ExotelConsultationStoreTest {
    static final String ROOM=ExotelConsultationIngressTest.ROOM,A=ExotelConsultationIngressTest.ATTEMPT,S=ExotelConsultationIngressTest.SID;
    final MongoTemplate mongo=mock(MongoTemplate.class);
    @SuppressWarnings("unchecked") final MongoCollection<Document> rows=mock(MongoCollection.class),submissions=mock(MongoCollection.class);
    @SuppressWarnings("unchecked") final FindIterable<Document> rowQuery=mock(FindIterable.class),subQuery=mock(FindIterable.class);
    final CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);
    ExotelConsultationStore store(){
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS)).thenReturn(submissions);
        when(rows.find(any(Bson.class))).thenReturn(rowQuery);when(submissions.find(any(Bson.class))).thenReturn(subQuery);
        when(submissions.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        return new ExotelConsultationStore(mongo,outbox);
    }
    @Test void onlyOnePartyBoundCurrentAttemptCanReserveAndNoPhonesAreStored(){
        var store=store();var row=ExotelConsultationIngressTest.row().append("requested_time",120);
        when(rowQuery.first()).thenReturn(row);when(rows.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(row);
        assertTrue(store.reserve(ROOM,"U","C",A).acquired());
        var filter=ArgumentCaptor.forClass(Bson.class);verify(rows).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        Document condition=(Document)filter.getValue();assertEquals("java",condition.get("session_info.callOwner"));
        assertEquals("exotel",condition.get("session_info.callModeCourier"));assertEquals(A,condition.get("session_info.callAttemptId"));
        assertEquals("initiated",condition.get("status"));assertEquals("U",condition.get("user_id"));assertEquals("C",condition.get("consultant_id"));
        assertEquals(new Document("$in",Arrays.asList(null,"REJECTED","TERMINAL")),condition.get("session_info.exotelSubmissionState"));
        var record=ArgumentCaptor.forClass(Document.class);verify(submissions).insertOne(record.capture());
        assertEquals("SUBMITTING",record.getValue().get("state"));assertFalse(record.getValue().toJson().contains("phone"));
    }
    @Test void existingUnknownReservationDoesNotInsertOrClaimAgain(){
        var store=store();when(rowQuery.first()).thenReturn(ExotelConsultationIngressTest.row().append("requested_time",120));
        when(subQuery.first()).thenReturn(new Document("state","UNKNOWN"));
        var result=store.reserve(ROOM,"U","C",A);assertFalse(result.acquired());assertEquals("UNKNOWN",result.state());
        verify(rows,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verify(submissions,never()).insertOne(any());
    }
    @Test void concurrentLostClaimCannotCreateAnotherReservation(){
        var store=store();when(rowQuery.first()).thenReturn(ExotelConsultationIngressTest.row().append("requested_time",120));
        assertThrows(IllegalStateException.class,()->store.reserve(ROOM,"U","C",A));verify(submissions,never()).insertOne(any());
    }
    @Test void sidBindingIsCurrentAttemptOnlyAndConflictsCannotPublishSuccess(){
        var store=store();when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        store.submitted(ROOM,A,S);var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(rows).updateOne(filter.capture(),update.capture());var f=(Document)filter.getValue();
        assertEquals(A,f.get("session_info.callAttemptId"));assertEquals(A,f.get("session_info.exotelSubmissionAttempt"));
        assertEquals("SUBMITTING",f.get("session_info.exotelSubmissionState"));
        assertEquals(S,((Document)update.getValue()).get("$set",Document.class).get("session_info.exotelCallSid"));
        when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->store.submitted(ROOM,A,S));
    }
    @Test void unknownOutcomeDoesNotCancelWaitlistOrScheduleAnotherCaller(){
        var store=store();store.submissionFailed(ROOM,A,true,S);
        var update=ArgumentCaptor.forClass(Bson.class);verify(rows).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        var fields=((Document)update.getValue()).get("$set",Document.class);
        assertEquals("UNKNOWN",fields.get("session_info.exotelSubmissionState"));assertFalse(fields.containsKey("status"));verifyNoInteractions(outbox);
    }
    @Test void rejectionCancelsAndPersistsQueueWorkInTheSameTransaction(){
        var store=store();when(rows.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class)))
                .thenReturn(ExotelConsultationIngressTest.row());store.submissionFailed(ROOM,A,false,null);
        var update=ArgumentCaptor.forClass(Bson.class);verify(rows).findOneAndUpdate(any(Bson.class),update.capture(),any(FindOneAndUpdateOptions.class));
        assertEquals("canceled",((Document)update.getValue()).get("$set",Document.class).get("status"));
        verify(outbox).enqueue(anyString(),eq("EXOTEL_DIAL_REJECTED"),argThat(payload->"C".equals(payload.get("consultantId"))));
    }
    @Test void ingressChecksOwnershipAndAttemptAgainBeforePersistingJob(){
        var store=store();when(rowQuery.first()).thenReturn(ExotelConsultationIngressTest.row());
        store.enqueueCallback(ROOM,A,S,"event",new Document("safe",true));verify(outbox).enqueue("event","EXOTEL_CONSULTATION_CALLBACK",new Document("safe",true));
        when(rowQuery.first()).thenReturn(null);assertThrows(IllegalStateException.class,()->store.enqueueCallback(ROOM,A,S,"event",new Document()));
    }
    @Test void allMultiDocumentMutationBoundariesAreTransactional(){
        for(var method:ExotelConsultationStore.class.getMethods())if(List.of("reserve","submitted","submissionFailed","enqueueCallback","terminal","healMissed").contains(method.getName())){
            assertNotNull(method.getAnnotation(Transactional.class),method.getName());
            assertEquals("mongoTransactionManager",method.getAnnotation(Transactional.class).transactionManager());}
    }
}
