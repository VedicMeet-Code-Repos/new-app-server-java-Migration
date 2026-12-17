package com.vedicmeet.appserver.session;
import com.mongodb.client.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.call.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.*;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class BookingIntakeOrderTest {
    static final String R="000000000000000000000004",U="000000000000000000000001",C="000000000000000000000002",T="000000000000000000000003",M="000000000000000000000005";
    final Date now=new Date();final Document row=new Document("_id",new ObjectId(R)).append("user_id",U).append("consultant_id",C).append("threadId",T).append("status","waiting").append("session_info",new Document("mode","chat")).append("requested_time",120);
    final Document form=new Document("_id","BOOKING_CHAT_FORM:"+R).append("owner","java").append("type",BookingChatFormDeliveryService.TYPE).append("status","PENDING").append("createdAt",now)
            .append("payload",new Document("deliveryVersion",1).append("waitlistId",R).append("userId",U).append("consultantId",C).append("threadId",T).append("formHash","a".repeat(64)));
    final Document call=related("CALL_INITIATE:","CALL_INITIATE"),post=related("BOOKING_POST:","BOOKING_POST_PROCESSING");
    Document related(String prefix,String type){return new Document("_id",prefix+R).append("owner","java").append("type",type).append("payload",new Document("waitlistId",R).append("userId",U).append("consultantId",C).append("callMode","chat"));}
    Document payload(){return form.get("payload",Document.class);}
    Document receipt(String state){Document m=new Document(payload()).append("state",state).append("dispatchId","00000000-0000-4000-8000-000000000001").append("dispatchedAt",now);form.put("work",new Document("bookingChat",m));return m;}
    Document returned(String state){return receipt(state).append("httpReturned",true).append("httpReturnedAt",now);}
    BookingIntakeOrder.Receipt evaluate(){return BookingIntakeOrder.evaluate(row,form,call,post,R,U,C,now);}
    @Test void nonBookingOriginsDoNotAcquireAnInventedIntakeDependency(){assertNull(BookingIntakeOrder.evaluate(row,null,null,null,R,U,C,now));}
    @Test void missingFormReceiptCannotBeBypassedByAnInitiationJob(){assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingIntakeOrder.evaluate(row,null,call,null,R,U,C,now));}
    @Test void queuedBookingsAreProtectedEvenWithoutAnImmediateCallJob(){assertThrows(BookingIntakeOrder.Waiting.class,()->BookingIntakeOrder.evaluate(row,form,null,post,R,U,C,now));}
    @ParameterizedTest @ValueSource(strings={"PENDING","RUNNING","RETRY"})void unreturnedIntakeWaitsWithoutAnyCallMutation(String status){form.put("status",status);var waiting=assertThrows(BookingIntakeOrder.Waiting.class,this::evaluate);assertEquals(now.getTime()+2000,waiting.due().getTime());waiting.due().setTime(0);assertEquals(now.getTime()+2000,waiting.due().getTime());}
    @Test void exactlyAtBoundedWaitDeadlineRequiresReviewRatherThanInfiniteDeferral(){form.put("createdAt",new Date(now.getTime()-BookingIntakeOrder.MAX_WAIT_MILLIS));assertEquals("BOOKING_INTAKE_WAIT_EXPIRED",assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate).getMessage());}
    @Test void aLaterBoundReturnMayReleaseOriginalOrderingWithoutAnotherAppend(){form.put("createdAt",new Date(now.getTime()-BookingIntakeOrder.MAX_WAIT_MILLIS-1000));returned("REVIEW");assertNotNull(evaluate());assertEquals("REVIEW",form.get("work",Document.class).get("bookingChat",Document.class).get("state"));}
    @Test void justBeforeDeadlineDefersOnlyUntilDeadline(){form.put("createdAt",new Date(now.getTime()-BookingIntakeOrder.MAX_WAIT_MILLIS+1));assertEquals(now.getTime()+1,assertThrows(BookingIntakeOrder.Waiting.class,this::evaluate).due().getTime());}
    @ParameterizedTest @ValueSource(strings={"FAILED","COMPLETED"})void terminalJobWithoutProofDoesNotAuthorizeCall(String status){form.put("status",status);assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @Test void uncertainAppendRemainsReviewAndCannotBeRepostedByCallOrdering(){receipt("REVIEW");form.put("status","FAILED");assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @Test void activeDispatchWithoutResponseStillWaits(){receipt("DISPATCHING");form.put("status","RUNNING");assertThrows(BookingIntakeOrder.Waiting.class,this::evaluate);}
    @ParameterizedTest @ValueSource(strings={"DISPATCHING","ACKED","REVIEW"})void returnedHttpReleasesSourceOrderingWithoutClaimingFormSuccess(String state){returned(state);form.put("status","FAILED");assertNotNull(evaluate());assertEquals(state,form.get("work",Document.class).get("bookingChat",Document.class).get("state"));}
    @Test void exactPriorVersionAckProvesHttpReturnWithoutInventingNewReceiptFields(){receipt("ACKED").append("messageId",M).append("acknowledgedAt",now);assertNotNull(evaluate());assertFalse(form.get("work",Document.class).get("bookingChat",Document.class).containsKey("httpReturned"));}
    @ParameterizedTest @ValueSource(strings={"waitlistId","userId","consultantId","threadId","formHash","dispatchId"})void corruptedReturnedReceiptCannotAuthorizeCall(String field){returned("REVIEW").put(field,"foreign");assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @ParameterizedTest @ValueSource(strings={"waitlistId","userId","consultantId","threadId","formHash","deliveryVersion"})void changedNativePayloadDoesNotInheritAnotherReturnProof(String field){returned("ACKED");payload().put(field,"foreign");assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @ParameterizedTest @ValueSource(strings={"user_id","consultant_id","threadId"})void nativeBookingBindingIsRechecked(String field){returned("ACKED");row.put(field,"foreign");assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @ParameterizedTest @ValueSource(strings={"createdAt","dispatchedAt","httpReturnedAt","httpReturned","state"})void malformedTimeAndProofTypesCannotBecomeSuccess(String field){Document m=returned("REVIEW");if(field.equals("createdAt"))form.put(field,"bad");else m.put(field,"bad");assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @Test void responseBeforeDispatchIsNotAuthority(){returned("REVIEW").put("httpReturnedAt",new Date(now.getTime()-1));assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @Test void returnEvidenceCannotComeFromTheFuture(){returned("REVIEW").put("httpReturnedAt",new Date(now.getTime()+1001));assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @Test void changedWholeCallOwnerCannotUseOldJavaReceipt(){returned("ACKED");row.put("session_info",new Document("callOwner","node"));assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @ParameterizedTest @ValueSource(strings={"call","post"})void relatedJobMustMatchOriginalActors(String which){returned("ACKED");(which.equals("call")?call:post).get("payload",Document.class).put("userId",C);assertThrows(BookingIntakeOrder.ReviewRequired.class,this::evaluate);}
    @Test void receiptAccessorsCannotMutateAuthoritativeSnapshotsAndToStringIsRedacted(){returned("ACKED");var proof=evaluate();proof.payload().put("userId","foreign");proof.marker().put("threadId","foreign");assertEquals(U,proof.payload().get("userId"));assertEquals(T,proof.marker().get("threadId"));assertEquals("BookingIntakeOrderReceipt[redacted]",proof.toString());}
    @Test @SuppressWarnings("unchecked") void openingFencesBothPayloadAndExactReturnReceiptInTheActualMongoTransaction(){
        returned("ACKED");MongoTemplate mongo=mock(MongoTemplate.class);MongoDatabaseFactory factory=mock(MongoDatabaseFactory.class);MongoCollection<Document> jobs=mock(MongoCollection.class);when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(jobs);when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
        MongoCollection<Document> origins=mock(MongoCollection.class);when(mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS)).thenReturn(origins);FindIterable<Document> originFind=mock(FindIterable.class);when(origins.find(any(Bson.class))).thenReturn(originFind);
        when(jobs.find(any(Bson.class))).thenAnswer(i->{String id=((Document)i.getArgument(0)).getString("_id");FindIterable<Document> port=mock(FindIterable.class);when(port.first()).thenReturn(id.startsWith("BOOKING_CHAT_FORM:")?form:id.startsWith("CALL_INITIATE:")?call:post);return port;});when(jobs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingIntakeOrder.require(mongo,row,R,U,C,true));verify(jobs,never()).updateOne(any(Bson.class),any(Bson.class));
        TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(factory,new Object());try{BookingIntakeOrder.require(mongo,row,R,U,C,true);var q=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(jobs).updateOne(q.capture(),any(Bson.class));assertEquals(payload(),((Document)q.getValue()).get("payload"));assertEquals(form.get("work",Document.class).get("bookingChat"),((Document)q.getValue()).get("work.bookingChat"));when(jobs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingIntakeOrder.require(mongo,row,R,U,C,true));}finally{TransactionSynchronizationManager.unbindResource(factory);TransactionSynchronizationManager.setActualTransactionActive(false);}
    }
    @Test void everyLifecycleEntryChecksOrderingBeforePartyOrReachabilityEffects(){var store=mock(CallGuardStore.class);doThrow(new BookingIntakeOrder.Waiting(new Date(now.getTime()+2000))).when(store).requireBookingIntake(R,U,C);var service=new CallLifecycleService(store);assertThrows(BookingIntakeOrder.Waiting.class,()->service.initiateCallAs("system",U,C,R,"chat"));verify(store).requireBookingIntake(R,U,C);verifyNoMoreInteractions(store);}
    @Test void durableOriginPreventsMissingAllJobsFromBecomingANonBookingBypass(){Document origin=BookingIntakeOrder.registration(row,payload(),now);assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingIntakeOrder.evaluateRegistered(row,null,null,null,origin,R,U,C,now));}
    @Test void registeredWorkCannotSilentlyLoseItsOrigin(){payload().put("originPolicy",BookingIntakeOrder.ORIGIN_POLICY);returned("ACKED");assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingIntakeOrder.evaluateRegistered(row,form,call,post,null,R,U,C,now));}
    @Test void originHasNoRawFormOrPhoneAndMatchesNativeReceipt(){payload().put("originPolicy",BookingIntakeOrder.ORIGIN_POLICY);returned("ACKED");Document origin=BookingIntakeOrder.registration(row,payload(),now);assertFalse(origin.containsKey("form"));assertFalse(origin.containsKey("phoneNumber"));assertNotNull(BookingIntakeOrder.evaluateRegistered(row,form,call,post,origin,R,U,C,now));}
    @ParameterizedTest @ValueSource(strings={"purpose","owner","waitlistId","userId","consultantId","threadId","formHash"})void foreignOriginCannotAuthorizeAnOtherwiseValidReturn(String field){returned("ACKED");Document origin=BookingIntakeOrder.registration(row,payload(),now);origin.put(field,"other");assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingIntakeOrder.evaluateRegistered(row,form,call,post,origin,R,U,C,now));}
}
