package com.vedicmeet.appserver.session;

import com.mongodb.client.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.call.*;
import com.vedicmeet.appserver.config.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Modeled atomic BSON ports; real Mongo rollback/concurrent publication is datastore-it. */
class BookingResponsePublicationTest {
    static final String W=BookingHttpResponseTest.W,U=BookingHttpResponseTest.U,C=BookingHttpResponseTest.C;
    static final class Rig {
        final BookingHttpResponseTest.Rig http=new BookingHttpResponseTest.Rig();final MongoDatabaseFactory factory=mock(MongoDatabaseFactory.class);
        final Document call=new Document(),origin=http.origin;final BookingResponsePublication publication;
        final MongoCollection<Document> origins;final List<String> writes=new ArrayList<>();
        @SuppressWarnings("unchecked") Rig(){
            http.complete();origin.putAll(BookingResponsePublication.registration(origin,true));
            Document p=new Document("waitlistId",W).append("userId",U).append("consultantId",C).append("callMode","chat")
                    .append("responsePolicy",BookingResponsePublication.POLICY).append("responseId",origin.get("responseId"));
            call.append("_id","CALL_INITIATE:"+W).append("type","CALL_INITIATE").append("owner","java").append("status","HELD")
                    .append("attempts",0).append("completedSteps",List.of()).append("payload",p).append("createdAt",new Date()).append("nextAttemptAt",new Date());
            BookingResponsePublication.bindCall(origin,p);when(http.f.mongo.getMongoDatabaseFactory()).thenReturn(factory);
            origins=http.f.mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS);
            when(http.f.jobs.find(any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0);Document result=String.valueOf(q.get("_id")).equals(call.get("_id"))?call:http.f.current;return BookingHttpResponseTest.Rig.found(matches(result,q)?BookingChatDeliveryTest.copy(result):null);});
            when(origins.find(any(Bson.class))).thenAnswer(i->BookingHttpResponseTest.Rig.found(matches(origin,i.getArgument(0))?BookingChatDeliveryTest.copy(origin):null));
            when(origins.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{if(!matches(origin,i.getArgument(0)))return UpdateResult.acknowledged(0,0L,null);writes.add("origin");BookingCommitFixture.apply(origin,i.getArgument(1));return UpdateResult.acknowledged(1,1L,null);});
            when(http.f.jobs.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0);Document target=String.valueOf(q.get("_id")).equals(call.get("_id"))?call:http.f.current;if(!matches(target,q))return UpdateResult.acknowledged(0,0L,null);writes.add(target==call?"call":"intake");BookingCommitFixture.apply(target,i.getArgument(1));return UpdateResult.acknowledged(1,1L,null);});
            publication=spy(new BookingResponsePublication(http.f.mongo,http.delivery));
        }
        BookingResponsePublication.Ticket ticket(){return publication.prepare(http.f.row,U);}
        void publish(BookingResponsePublication.Ticket ticket){tx(()->publication.publish(ticket));}
        void tx(Runnable work){TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(factory,new Object());try{work.run();}finally{TransactionSynchronizationManager.unbindResource(factory);TransactionSynchronizationManager.setActualTransactionActive(false);}}
        void converterTransactions(){doAnswer(i->{tx(()->{try{i.callRealMethod();}catch(RuntimeException e){throw e;}catch(Throwable e){throw new AssertionError(e);}});return null;}).when(publication).publish(any());}
    }
    static boolean matches(Document row,Document q){if(row==null)return false;for(var e:q.entrySet()){Object got=BookingChatDeliveryTest.value(row,e.getKey()),wanted=e.getValue();if(wanted instanceof Document d&&d.containsKey("$exists")){if((got!=null)!=Boolean.TRUE.equals(d.get("$exists")))return false;}else if(!Objects.equals(got,wanted))return false;}return true;}
    @Test void prepareDoesNotPublishAndTransactionReleasesOnlyOriginalCallOnce()throws Exception{
        Rig r=new Rig();var ticket=r.ticket();assertEquals("HELD",r.call.get("status"));assertTrue(r.writes.isEmpty());
        r.publish(ticket);assertEquals(List.of("intake","origin","call"),r.writes);assertEquals("PENDING",r.call.get("status"));assertEquals("PUBLISHED",r.origin.get("responseState"));
        Document receipt=BookingChatDeliveryTest.copy(r.origin.get("responseReceipt",Document.class));r.publish(ticket);assertEquals(receipt,r.origin.get("responseReceipt"));assertEquals(3,r.writes.size());
        BookingResponsePublication.requirePublished(r.http.f.mongo,r.call.get("payload",Document.class));assertEquals("BookingResponseTicket[redacted]",ticket.toString());
        assertEquals("mongoTransactionManager",BookingResponsePublication.class.getMethod("publish",BookingResponsePublication.Ticket.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class).transactionManager());
    }
    @Test void consumerCannotBypassAwaitingResponseByForcingJobRunnable(){Rig r=new Rig();r.call.put("status","RUNNING");var calls=mock(CallLifecycleService.class);doReturn(r.call).when(r.http.outbox).currentClaim(any());var service=new BookingIntegrationService(r.http.f.mongo,r.http.outbox,calls,mock(PushNotificationService.class),r.http.delivery);var job=new CallIntegrationOutboxService.ClaimedJob(r.call.getString("_id"),"CALL_INITIATE",r.call.get("payload",Document.class),1,List.of(),new Document("claimToken","synthetic"));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->service.initiate(job));verifyNoInteractions(calls);}
    @Test void publishedConsumerUsesCurrentPayloadAndDelegatesOnlyAfterReceipt(){Rig r=new Rig();r.publish(r.ticket());r.call.put("status","RUNNING");var calls=mock(CallLifecycleService.class);doReturn(r.call).when(r.http.outbox).currentClaim(any());var service=new BookingIntegrationService(r.http.f.mongo,r.http.outbox,calls,mock(PushNotificationService.class),r.http.delivery);service.initiate(new CallIntegrationOutboxService.ClaimedJob(r.call.getString("_id"),"CALL_INITIATE",new Document("userId","forged"),1,List.of(),new Document("claimToken","synthetic")));verify(calls).initiateCall(U,C,W,"chat");}
    @ParameterizedTest @ValueSource(strings={"responsePolicy","responseId","responseCallHash","formHash","userId","consultantId","threadId","purpose","owner"})void changedOriginCannotAcquireATicket(String field){Rig r=new Rig();r.origin.put(field,"foreign");assertThrows(BookingIntakeOrder.ReviewRequired.class,r::ticket);assertTrue(r.writes.isEmpty());}
    @ParameterizedTest @ValueSource(strings={"responsePolicy","responseId","callMode","waitlistId","userId","consultantId"})void changedCallCannotPublish(String field){Rig r=new Rig();var ticket=r.ticket();r.call.get("payload",Document.class).put(field,"foreign");assertThrows(BookingIntakeOrder.ReviewRequired.class,()->r.publish(ticket));assertEquals("HELD",r.call.get("status"));assertTrue(r.writes.isEmpty());}
    @ParameterizedTest @ValueSource(strings={"claimed","attempted","steps","receipt","running"})void unknownHeldHistoryCannotBeReinterpretedAsFresh(String field){Rig r=new Rig();switch(field){case "claimed"->r.call.put("claimToken","old");case "attempted"->r.call.put("attempts",1);case "steps"->r.call.put("completedSteps",List.of("old"));case "receipt"->r.origin.put("responseReceipt",new Document());case "running"->r.call.put("status","RUNNING");default->fail();}assertThrows(BookingIntakeOrder.ReviewRequired.class,r::ticket);assertTrue(r.writes.isEmpty());}
    @ParameterizedTest @ValueSource(strings={"policy","responseId","callHash","serializedAt"})void incompletePublishedReceiptCannotAuthorizeLifecycle(String field){Rig r=new Rig();r.publish(r.ticket());r.origin.get("responseReceipt",Document.class).remove(field);assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingResponsePublication.requirePublished(r.http.f.mongo,r.call.get("payload",Document.class)));}
    @Test void missingCurrentIntakeProofCannotBeReplacedByEarlierTicket(){Rig r=new Rig();var ticket=r.ticket();r.http.f.current.remove("work");assertThrows(RuntimeException.class,()->r.publish(ticket));assertEquals("HELD",r.call.get("status"));assertTrue(r.writes.isEmpty());}
    @Test void missingOriginOrStrippedPolicyDoesNotMasqueradeAsOldWork(){Rig r=new Rig();r.origin.clear();assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingResponsePublication.requirePublished(r.http.f.mongo,r.call.get("payload",Document.class)));r.call.get("payload",Document.class).remove("responsePolicy");assertThrows(BookingIntakeOrder.ReviewRequired.class,()->BookingResponsePublication.requirePublished(r.http.f.mongo,r.call.get("payload",Document.class)));}
    @Test void queuedOrScheduledOriginHasNoOwnCallToPublish(){Rig r=new Rig();r.origin.putAll(BookingResponsePublication.registration(r.origin,false));r.origin.remove("responseCallHash");r.call.clear();assertNull(r.ticket());assertTrue(r.writes.isEmpty());}
    @Test void publicationRequiresActualBoundMongoTransaction(){Rig r=new Rig();var ticket=r.ticket();assertThrows(BookingIntakeOrder.ReviewRequired.class,()->r.publication.publish(ticket));assertTrue(r.writes.isEmpty());}
    @Test void pausedPublicationCannotTouchOriginOrReleaseHeldWork(){Rig r=new Rig();var ticket=r.ticket();var disabled=new BookingChatFormDeliveryService(r.http.f.mongo,r.http.outbox,r.http.f.chat,false,true,true,"java");var service=new BookingResponsePublication(r.http.f.mongo,disabled);assertThrows(BookingChatFormDeliveryService.Paused.class,()->r.tx(()->service.publish(ticket)));assertTrue(r.writes.isEmpty());}
    @Test void publicationFenceFailureCannotReleaseCall(){Rig r=new Rig();var ticket=r.ticket();doReturn(UpdateResult.acknowledged(0,0L,null)).when(r.http.f.jobs).updateOne(any(Bson.class),any(Bson.class));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->r.publish(ticket));assertEquals("HELD",r.call.get("status"));assertTrue(r.writes.isEmpty());}
    @Test void futureOriginCannotProduceAReceiptOlderThanItsOwnCreation(){Rig r=new Rig();r.origin.put("createdAt",new Date(System.currentTimeMillis()+10000));assertThrows(BookingIntakeOrder.ReviewRequired.class,r::ticket);assertTrue(r.writes.isEmpty());}
    @Test void heldEnqueueKeepsExistingNonBookingJobsUnchanged(){var mongo=mock(org.springframework.data.mongodb.core.MongoTemplate.class);@SuppressWarnings("unchecked") MongoCollection<Document> jobs=mock(MongoCollection.class);when(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX)).thenReturn(jobs);var service=new CallIntegrationOutboxService(mongo);Document p=new Document("responsePolicy",BookingResponsePublication.POLICY);service.enqueue("held","CALL_INITIATE",p);service.enqueue("normal","CALL_INITIATE",new Document());service.enqueue("other","OTHER",p);var writes=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(jobs,times(3)).updateOne(any(Bson.class),writes.capture(),any(com.mongodb.client.model.UpdateOptions.class));assertEquals(List.of("HELD","PENDING","PENDING"),writes.getAllValues().stream().map(v->((Document)v).get("$setOnInsert",Document.class).getString("status")).toList());}
}
