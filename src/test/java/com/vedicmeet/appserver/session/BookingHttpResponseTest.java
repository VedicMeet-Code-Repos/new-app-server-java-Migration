package com.vedicmeet.appserver.session;

import com.mongodb.client.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.security.*;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real response/delivery/outbox services over modeled BSON, not native transaction coverage. */
class BookingHttpResponseTest {
    static final String U=BookingChatDeliveryTest.U,W=BookingChatDeliveryTest.W,C=BookingChatDeliveryTest.C,T=BookingChatDeliveryTest.T;
    static final class Rig {
        final BookingChatDeliveryTest f=new BookingChatDeliveryTest();final CallIntegrationOutboxService outbox;
        final AtomicLong nanos=new AtomicLong();final Document origin;final BookingChatFormDeliveryService delivery;final BookingHttpResponseService service;
        @SuppressWarnings("unchecked") Rig(){
            f.setup();f.row.append("status","waiting").append("used_for","private_call");
            f.current.put("status","PENDING");f.current.put("attempts",0);f.current.remove("claimToken");f.current.put("createdAt",new Date());f.current.put("nextAttemptAt",new Date());
            origin=BookingIntakeOrder.registration(f.row,f.payload(),new Date());
            MongoCollection<Document> origins=mock(MongoCollection.class);when(f.mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS)).thenReturn(origins);
            when(origins.find(any(Bson.class))).thenAnswer(i->found(origin));
            when(f.jobs.find(any(Bson.class))).thenAnswer(i->{synchronized(f){return found(f.matches((Document)i.getArgument(0))?BookingChatDeliveryTest.copy(f.current):null);}});
            outbox=spy(new CallIntegrationOutboxService(f.mongo));delivery=new BookingChatFormDeliveryService(f.mongo,outbox,f.chat,true,true,true,"java");
            service=response(delivery,millis->nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis)));
        }
        BookingHttpResponseService response(BookingChatFormDeliveryService sender,BookingHttpResponseService.Wait wait){return new BookingHttpResponseService(f.mongo,outbox,sender,nanos::get,wait);}
        void complete(){service.complete(BookingChatDeliveryTest.copy(f.row),U);}
        @SuppressWarnings("unchecked") static FindIterable<Document> found(Document row){FindIterable<Document> cursor=mock(FindIterable.class);when(cursor.first()).thenReturn(row);return cursor;}
    }
    @Test void foregroundConsumesOnlyItsCommittedIntakeAndPreservesSuccessWithoutAnotherAppend(){
        Rig r=new Rig();r.complete();r.complete();assertEquals("COMPLETED",r.f.current.get("status"));assertEquals("ACKED",r.f.marker().get("state"));
        verify(r.f.chat).feedFirstMessageForm(anyMap());verify(r.outbox,never()).claimNextDue();assertEquals(1,((Number)r.f.current.get("attempts")).intValue());
        assertEquals("waiting",r.f.row.get("status"));verify(r.f.mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }
    @ParameterizedTest @ValueSource(strings={"false","missing","wrong-message"})void fulfilledBodyNeedNotBeSavedMessageSuccess(String body){
        Rig r=new Rig();when(r.f.chat.feedFirstMessageForm(anyMap())).thenReturn(body.equals("false")?Map.of("success",false):body.equals("missing")?Map.of():Map.of("success",true,"data","invalid"));
        r.complete();r.complete();assertTrue(r.f.marker().getBoolean("httpReturned"));assertEquals("REVIEW",r.f.marker().get("state"));assertEquals("FAILED",r.f.current.get("status"));verify(r.f.chat).feedFirstMessageForm(anyMap());
    }
    @Test void unknownTransportCannotReturnSuccessOrAutomaticallyRefundRebookOrAppendAgain(){
        Rig r=new Rig();when(r.f.chat.feedFirstMessageForm(anyMap())).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE_PROVIDER_DETAIL"));
        assertThrows(BookingHttpResponseService.Failure.class,r::complete);assertThrows(BookingHttpResponseService.Failure.class,r::complete);
        assertEquals("FAILED",r.f.current.get("status"));assertEquals("REVIEW",r.f.marker().get("state"));assertFalse(r.f.current.toJson().contains("PRIVATE_PROVIDER"));assertEquals("waiting",r.f.row.get("status"));verify(r.f.chat).feedFirstMessageForm(anyMap());verify(r.f.mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }
    @Test void priorExactAckCanReleaseResponseWithoutRestartingItsJob(){
        Rig r=new Rig();r.complete();r.f.marker().remove("httpReturned");r.f.marker().remove("httpReturnedAt");r.complete();verify(r.f.chat).feedFirstMessageForm(anyMap());assertEquals("COMPLETED",r.f.current.get("status"));
    }
    @ParameterizedTest @ValueSource(strings={"user","consultant","thread","origin","hash","owner","job-type","time"})void changedBindingCannotDispatchOrReturnSuccess(String field){
        Rig r=new Rig();switch(field){case "user"->r.f.row.put("user_id",C);case "consultant"->r.f.row.put("consultant_id",U);case "thread"->r.f.row.put("threadId",W);case "origin"->r.origin.put("formHash","changed");case "hash"->r.f.payload().put("formHash","invalid");case "owner"->r.f.current.put("owner","node");case "job-type"->r.f.current.put("type","CALL_INITIATE");case "time"->r.f.current.remove("createdAt");default->fail();}
        assertThrows(BookingHttpResponseService.Failure.class,()->r.service.complete(new Document("_id",new ObjectId(W)).append("user_id",U).append("consultant_id",C).append("threadId",T),U));verify(r.f.chat,never()).feedFirstMessageForm(anyMap());
    }
    @Test void noPrivateWorkIsNotEvidenceOfSuccessfulAppend(){Rig r=new Rig();when(r.f.jobs.find(any(Bson.class))).thenAnswer(i->Rig.found(null));assertEquals("BOOKING_RESPONSE_NOT_PROVEN",assertThrows(BookingHttpResponseService.Failure.class,r::complete).getMessage());verify(r.f.chat,never()).feedFirstMessageForm(anyMap());}
    @ParameterizedTest @ValueSource(strings={"RUNNING","PENDING","RETRY"})void unknownDispatchMarkerCannotBeClaimedOrReplayed(String state){Rig r=new Rig();r.f.current.put("status",state);r.f.setMarker("DISPATCHING");r.f.marker().put("dispatchedAt",new Date());assertThrows(BookingHttpResponseService.Failure.class,r::complete);verify(r.f.chat,never()).feedFirstMessageForm(anyMap());assertEquals("DISPATCHING",r.f.marker().get("state"));}
    @Test void runningWorkerReturnIsObservedWithoutStealingTheLeaseOrSendingAgain(){
        Rig r=new Rig();var worker=r.outbox.claimBookingForm(W,r.f.payload(),r.f.current.getDate("createdAt"));assertNotNull(worker);Object token=r.f.current.get("claimToken");
        var response=r.response(r.delivery,millis->{r.nanos.addAndGet(TimeUnit.MILLISECONDS.toNanos(millis));r.delivery.deliver(worker);r.outbox.markCompleted(worker);});
        response.complete(r.f.row,U);assertEquals(token,r.f.current.get("claimToken"));verify(r.f.chat).feedFirstMessageForm(anyMap());assertEquals(1,((Number)r.f.current.get("attempts")).intValue());
    }
    @Test void runningWorkerWithoutReturnHasBoundedMonotonicWaitAndKeepsItsClaim(){
        Rig r=new Rig();var worker=r.outbox.claimBookingForm(W,r.f.payload(),r.f.current.getDate("createdAt"));assertNotNull(worker);Object token=r.f.current.get("claimToken");
        assertEquals("BOOKING_RESPONSE_WAIT_EXPIRED",assertThrows(BookingHttpResponseService.Failure.class,r::complete).getMessage());assertEquals(TimeUnit.MILLISECONDS.toNanos(BookingHttpResponseService.MAX_WAIT_MILLIS),r.nanos.get());assertEquals(token,r.f.current.get("claimToken"));assertEquals("RUNNING",r.f.current.get("status"));verify(r.f.chat,never()).feedFirstMessageForm(anyMap());
    }
    @Test void interruptedObserverPreservesInterruptAndDoesNotDisposeOfCommittedWork(){
        Rig r=new Rig();r.outbox.claimBookingForm(W,r.f.payload(),r.f.current.getDate("createdAt"));var response=r.response(r.delivery,millis->{throw new InterruptedException();});
        try{assertEquals("BOOKING_RESPONSE_INTERRUPTED",assertThrows(BookingHttpResponseService.Failure.class,()->response.complete(r.f.row,U)).getMessage());assertTrue(Thread.currentThread().isInterrupted());assertEquals("RUNNING",r.f.current.get("status"));}finally{Thread.interrupted();}
    }
    @Test void dispatchIsForbiddenInsideBookingTransaction(){Rig r=new Rig();TransactionSynchronizationManager.setActualTransactionActive(true);try{assertEquals("BOOKING_RESPONSE_TRANSACTION_FORBIDDEN",assertThrows(BookingHttpResponseService.Failure.class,r::complete).getMessage());verifyNoInteractions(r.f.jobs,r.outbox);}finally{TransactionSynchronizationManager.setActualTransactionActive(false);}}
    @Test void disabledDeliveryCannotReadOrDispatchResponseWork(){Rig r=new Rig();var disabled=new BookingChatFormDeliveryService(r.f.mongo,r.outbox,r.f.chat,false,true,true,"java");assertThrows(BookingHttpResponseService.Failure.class,()->r.response(disabled,millis->fail()).complete(r.f.row,U));verifyNoInteractions(r.f.jobs,r.outbox);}
    @Test void lostHttpReturnCheckpointCannotProduceSuccessOrAnotherAppend(){Rig r=new Rig();doReturn(UpdateResult.acknowledged(0,0L,null)).when(r.f.jobs).updateOne(any(Bson.class),any(Bson.class));assertThrows(BookingHttpResponseService.Failure.class,r::complete);assertThrows(BookingHttpResponseService.Failure.class,r::complete);verify(r.f.chat).feedFirstMessageForm(anyMap());assertEquals("DISPATCHING",r.f.marker().get("state"));}
    @Test void lostCompletionCheckpointDoesNotEraseTheAlreadyDurableHttpReceipt(){Rig r=new Rig();doThrow(new IllegalStateException("CALL_OUTBOX_CLAIM_LOST")).when(r.outbox).markCompleted(any(CallIntegrationOutboxService.ClaimedJob.class));r.complete();assertEquals("ACKED",r.f.marker().get("state"));assertTrue(r.f.marker().getBoolean("httpReturned"));verify(r.f.chat).feedFirstMessageForm(anyMap());}
    @Test void onlyOneOfTwoForegroundClaimsCanOwnTheIntake()throws Exception{
        Rig r=new Rig();ExecutorService pool=Executors.newFixedThreadPool(2);var start=new CyclicBarrier(2);Document p=BookingChatDeliveryTest.copy(r.f.payload());Date created=r.f.current.getDate("createdAt");
        try{var a=pool.submit(()->{start.await();return r.outbox.claimBookingForm(W,p,created);});var b=pool.submit(()->{start.await();return r.outbox.claimBookingForm(W,p,created);});assertNotEquals(a.get(5,TimeUnit.SECONDS)==null,b.get(5,TimeUnit.SECONDS)==null);assertEquals(1,((Number)r.f.current.get("attempts")).intValue());}finally{pool.shutdownNow();}
    }
    @ParameterizedTest @ValueSource(strings={"future","foreign-payload","running","completed","node-owner","unknown-dispatch"})void targetedClaimCannotStealOrRedirectWork(String scenario){
        Rig r=new Rig();Document p=BookingChatDeliveryTest.copy(r.f.payload());switch(scenario){case "future"->r.f.current.put("nextAttemptAt",new Date(System.currentTimeMillis()+100000));case "foreign-payload"->p.put("consultantId",U);case "running"->r.f.current.put("status","RUNNING");case "completed"->r.f.current.put("status","COMPLETED");case "node-owner"->r.f.current.put("owner","node");case "unknown-dispatch"->r.f.setMarker("DISPATCHING");default->fail();}assertNull(r.outbox.claimBookingForm(W,p,r.f.current.getDate("createdAt")));assertEquals(0,((Number)r.f.current.get("attempts")).intValue());
    }
    @Test void postCommitFailureEnvelopeRetainsNodeFieldsButRedactsDiagnostics(){
        Rig r=new Rig();when(r.f.chat.feedFirstMessageForm(anyMap())).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE_PROVIDER_DETAIL"));var bookings=mock(SessionBookingService.class);when(bookings.chatServerReady()).thenReturn(true);when(bookings.book(any(),any())).thenReturn(new SessionBookingService.BookingResult(r.f.row,true));var controller=controller(r.service,bookings);
        var response=controller.book(principal(),Map.of("sessionMeta",Map.of("mode","chat")));assertEquals(200,response.getStatusCode().value());assertEquals(Map.of("success",false,"message","Internal server error","code",500,"error","CHAT_SERVER_CALL_FAILED"),response.getBody());assertFalse(response.getBody().toString().contains("PRIVATE_PROVIDER"));
    }
    static AuthPrincipal principal(){return new AuthPrincipal(Map.of("role","user","phone","7000000001","phonePrefix","91"));}
    static UserSessionController controller(BookingHttpResponseService responses,SessionBookingService bookings){return controller(responses,bookings,mock(BookingResponsePublication.class));}
    static UserSessionController controller(BookingHttpResponseService responses,SessionBookingService bookings,BookingResponsePublication publication){var users=mock(AuthUserService.class);when(users.load(any())).thenReturn(new Document("_id",new ObjectId(U)));return new UserSessionController(mock(UserSessionReadService.class),users,bookings,responses,publication,mock(UserSessionCouponService.class),mock(UserFixedSessionBookingService.class),mock(UserSessionCommandService.class),true,false,false,true,true,true,true);}
}
