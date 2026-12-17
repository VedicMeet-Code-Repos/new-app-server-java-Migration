package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Adapter/branch checks only. Real rollback and conflict serialization are in datastore-it. */
class CallOpeningPreparationStoreTest {
    static final String R="6a"+"0".repeat(21)+"1",U="6a"+"0".repeat(21)+"2",C="6a"+"0".repeat(21)+"3";
    MongoTemplate mongo;MongoCollection<Document> rows,out,users,consultants;
    Document row,user,consultant,busy;Map<String,Document> work;CallOpeningPreparationStore store;
    static CallOpeningPreparationStore.Request request(){return new CallOpeningPreparationStore.Request(R,U,C,"user","chat","app",true);}
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        mongo=mock(MongoTemplate.class);rows=mock(MongoCollection.class);out=mock(MongoCollection.class);
        users=mock(MongoCollection.class);consultants=mock(MongoCollection.class);work=new HashMap<>();
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(out);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        com.mongodb.client.MongoCollection<Document> origins=mock(com.mongodb.client.MongoCollection.class);
        when(mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS)).thenReturn(origins);when(origins.find(any(Bson.class))).thenAnswer(i->found(null));
        row=new Document("_id",new ObjectId(R)).append("user_id",U).append("consultant_id",C).append("status","waiting")
                .append("requested_time",120).append("session_info",new Document("mode","chat"));
        user=new Document("_id",new ObjectId(U)).append("isDeleted",false).append("name","Test User")
                .append("device",new Document("fcmToken",List.of("test-device-only")));
        consultant=new Document("_id",new ObjectId(C)).append("accountName","Test Consultant");
        when(rows.find(any(Bson.class))).thenAnswer(i->found(((Document)i.getArgument(0)).containsKey("$or")?busy:row));
        when(users.find(any(Bson.class))).thenAnswer(i->found(user));when(consultants.find(any(Bson.class))).thenAnswer(i->found(consultant));
        when(out.find(any(Bson.class))).thenAnswer(i->found(work.get(String.valueOf(((Document)i.getArgument(0)).get("_id")))));
        when(out.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("revision",1L));
        when(out.insertOne(any(Document.class))).thenAnswer(i->{Document doc=i.getArgument(0);work.put(doc.getString("_id"),new Document(doc));return null;});
        when(rows.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{
            Document set=((Document)i.getArgument(1)).get("$set",Document.class),info=row.get("session_info",Document.class);
            row.put("status",set.get("status"));info.put("callOwner",set.get("session_info.callOwner"));
            info.put("callAttemptId",set.get("session_info.callAttemptId"));info.put("opening",set.get("session_info.opening"));return row;
        });
        store=new CallOpeningPreparationStore(mongo);
    }
    @SuppressWarnings("unchecked") static FindIterable<Document> found(Document value){
        FindIterable<Document> result=mock(FindIterable.class);when(result.first()).thenReturn(value);
        when(result.projection(any(Bson.class))).thenReturn(result);return result;
    }
    @Test void newPreparationBindsOriginalAttemptAndHeldWorkWithoutRuntimeEffects()throws Exception{
        Document receipt=store.prepare(request()),job=work.get(receipt.getString("id"));
        assertEquals("initiated",row.get("status"));assertEquals(receipt.get("attemptId"),row.get("session_info",Document.class).get("callAttemptId"));
        assertEquals("HELD",job.get("status"));assertEquals("java",job.get("owner"));assertEquals(CallOpeningPreparationStore.TYPE,job.get("type"));
        assertEquals(receipt.get("id"),job.get("payload",Document.class).get("id"));assertNotNull(job.get("payload",Document.class).get("planDigest"));
        assertEquals(receipt,job.get("plan"));
        assertEquals(CallOpeningEvidence.anchor(receipt),row.get("session_info",Document.class).get("opening"));
        assertFalse(row.get("session_info",Document.class).toJson().contains("userAudience"));
        assertFalse(row.get("session_info",Document.class).toJson().contains("userPayload"));
        assertFalse(receipt.toJson().contains("test-device-only"));assertEquals("true",receipt.get("userPayload",Document.class).get("autoAccept"));
        verify(out,times(2)).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        verify(users,never()).updateOne(any(Bson.class),any(Bson.class));verify(consultants,never()).updateOne(any(Bson.class),any(Bson.class));
        verify(mongo,never()).getCollection(Collections.CALL_INITIATED);
        assertEquals("mongoTransactionManager",CallOpeningPreparationStore.class.getMethod("prepare",CallOpeningPreparationStore.Request.class)
                .getAnnotation(Transactional.class).transactionManager());
    }
    @Test void replayKeepsOriginalAttemptPayloadDateAudienceAndCreatesNothing(){
        Document first=store.prepare(request()),again=store.prepare(request());
        assertEquals(first,again);assertEquals(1,work.size());
        verify(rows).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verify(out).insertOne(any(Document.class));
        verify(out,times(2)).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @ParameterizedTest @ValueSource(strings={"callBy","mode","latency"})
    void changedReplayParametersCannotCreateASecondAttempt(String field){
        store.prepare(request());
        var next=new CallOpeningPreparationStore.Request(R,U,C,field.equals("callBy")?"cons":"user",field.equals("mode")?"audio":"chat","app",!field.equals("latency"));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(next));
        verify(out).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"policy","id","attemptId","roomId","userId","consultantId","preparedAt","parentSnapshot","userPayload","consultantPayload","userAudience","consultantAudience"})
    void incompleteOriginalReceiptCannotBeAutoReconstructed(String field){
        Document receipt=store.prepare(request());work.get(receipt.getString("id")).get("plan",Document.class).remove(field);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out).insertOne(any(Document.class));
    }
    @Test void changedOriginalPayloadOrAudienceIsCaughtByItsSeparateWorkDigest(){
        Document receipt=store.prepare(request());work.get(receipt.getString("id")).get("plan",Document.class)
                .get("userPayload",Document.class).put("callerName","CHANGED");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"id","policy","attemptId","planDigest"})
    void missingParentAnchorCannotBeReconstructedFromPrivateWork(String field){
        store.prepare(request());row.get("session_info",Document.class).get("opening",Document.class).remove(field);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"duration","thread","kind","price","coupon"})
    void replayCannotUseAnInitiatedParentWhoseOriginalCallQuoteChanged(String field){
        store.prepare(request());
        switch(field){case "duration" -> row.put("requested_time",240);case "thread" -> row.put("threadId","changed");
            case "kind" -> row.put("used_for","session");case "price" -> row.get("session_info",Document.class).put("price",99);
            case "coupon" -> row.put("coupon",new ObjectId());default -> fail();}
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"missing","owner","status","type","binding","digest"})
    void missingOrChangedHeldWorkCannotAuthorizeAReplay(String field){
        Document receipt=store.prepare(request()),job=work.get(receipt.getString("id"));
        switch(field){
            case "missing" -> work.clear();
            case "owner" -> job.put("owner","node");
            case "status" -> job.put("status","PENDING");
            case "type" -> job.put("type","CALL_INITIATE");
            case "binding" -> job.get("payload",Document.class).put("roomId",C);
            case "digest" -> job.get("payload",Document.class).put("planDigest","bad");
            default -> fail();
        }
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"progress","completed","canceled","blocked","node-owner","terminal-pending","completion-pending","rejoin","wrong-user","wrong-consultant"})
    void unavailableParentCannotBePrepared(String state){
        Document info=row.get("session_info",Document.class);
        switch(state){
            case "node-owner" -> info.put("callOwner","node");
            case "terminal-pending" -> info.put("terminalEffectsPending",true);
            case "completion-pending" -> info.put("completionEffectsPending",true);
            case "rejoin" -> info.put("scheduledRejoin",new Document());
            case "wrong-user" -> row.put("user_id",C);
            case "wrong-consultant" -> row.put("consultant_id",U);
            default -> row.put("status",state);
        }
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));
        verify(out,never()).insertOne(any(Document.class));verify(rows,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @ParameterizedTest @ValueSource(strings={"zero","negative","nan","infinite","missing","string"})
    void invalidDurationCannotBePrepared(String kind){
        switch(kind){
            case "zero" -> row.put("requested_time",0);case "negative" -> row.put("requested_time",-1);
            case "nan" -> row.put("requested_time",Double.NaN);case "infinite" -> row.put("requested_time",Double.POSITIVE_INFINITY);
            case "missing" -> row.remove("requested_time");case "string" -> row.put("requested_time","120");
            default -> fail();
        }
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out,never()).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"user","deleted","consultant","busy","missing-waitlist"})
    void missingOrBusyPartiesCannotStageWork(String kind){
        switch(kind){case "user" -> user=null;case "deleted" -> user.put("isDeleted",true);case "consultant" -> consultant=null;
            case "busy" -> busy=new Document("_id",new ObjectId());case "missing-waitlist" -> row=null;default -> fail();}
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out,never()).insertOne(any(Document.class));
    }
    @Test void lostParentCasCannotCreateHeldWork(){
        doReturn(null).when(rows).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out,never()).insertOne(any(Document.class));
    }
    @Test void heldInsertFailurePropagatesForTransactionRollbackNotAnInventedSuccess(){
        doThrow(new IllegalStateException("injected held write failure")).when(out).insertOne(any(Document.class));
        assertThrows(IllegalStateException.class,()->store.prepare(request()));
        // Mock state is not a rollback simulation; the real replica-set case proves that.
    }
    @Test void priorUnfinishedWorkCannotBeReplacedByANewMissedAttempt(){
        store.prepare(request());row.put("status","missed");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));verify(out).insertOne(any(Document.class));
    }
    @Test void reconciledCompletedPriorWorkAllowsAFreshMissedRetry(){
        Document first=store.prepare(request());work.get(first.getString("id")).put("status","COMPLETED");row.put("status","missed");
        Document next=store.prepare(request());assertNotEquals(first.get("attemptId"),next.get("attemptId"));assertEquals(2,work.size());
    }
    @Test void aCompletedLabelOnUnboundPriorWorkCannotAuthorizeAFreshAttempt(){
        Document first=store.prepare(request());Document job=work.get(first.getString("id"));job.put("status","COMPLETED");
        job.get("payload",Document.class).put("planDigest","changed");row.put("status","missed");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request()));assertEquals(1,work.size());
    }
    @Test void pstnPreparationValidatesPhonesButDoesNotOriginateACall(){
        row.get("session_info",Document.class).put("mode","audio");
        var request=new CallOpeningPreparationStore.Request(R,U,C,"user","audio","exotel",true);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->store.prepare(request));
        user.put("details",new Document("phone","9000000001").append("phonePrefix","91"));
        consultant.put("details",new Document("phone","9000000002").append("phonePrefix","91"));
        Document result=store.prepare(request);assertEquals("chat",result.get("userPayload",Document.class).get("callMode"));
        assertEquals("exotel",result.get("courier"));assertEquals("HELD",work.get(result.getString("id")).get("status"));
    }
    @ParameterizedTest @ValueSource(strings={"room","user","consultant","same","mode","courier","by","pstn-chat"})
    void malformedRequestFailsBeforeAnyMongoOperation(String part){
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->new CallOpeningPreparationStore.Request(
                part.equals("room")?"bad":R,part.equals("user")?null:U,part.equals("consultant")?"":part.equals("same")?U:C,
                part.equals("by")?"other":"user",part.equals("mode")?"other":"chat",
                part.equals("courier")?"other":part.equals("pstn-chat")?"exotel":"app",true));
        verifyNoInteractions(rows,out,users,consultants);
    }
}
