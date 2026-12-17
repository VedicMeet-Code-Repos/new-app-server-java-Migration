package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import org.bson.*;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real composed Java entry/stores/delivery, synthetic Mongo and mocked Redis/providers. Not native TX proof. */
class CallOpeningModePathTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static JsonNode fixture() throws Exception {try(var in=CallOpeningModePathTest.class.getResourceAsStream("/call-opening-modes.json")){assertNotNull(in);return JSON.readTree(in);}}
    static Stream<JsonNode> modes() throws Exception {List<JsonNode> cases=new ArrayList<>();fixture().get("cases").forEach(cases::add);return cases.stream();}
    static String r(){return CallOpeningPreparationStoreTest.R;} static String u(){return CallOpeningPreparationStoreTest.U;} static String c(){return CallOpeningPreparationStoreTest.C;}

    @ParameterizedTest @MethodSource("modes") void sourceModesSurviveActualEntryAdmissionPendingAndDelivery(JsonNode test) throws Exception {
        Flow f=new Flow(test);f.open();Document quote=CallOpeningEvidence.snapshot(f.base.row);double wallet=f.base.user.getDouble("wallet");
        Document plan=f.plan();assertEquals(test.get("mode").asText(),plan.get("mode"));
        assertEquals(test.get("callBy").asText(),plan.get("callBy"));assertEquals(test.get("storedMode").asText(),f.info().get("mode"));
        assertEquals(quote,plan.get("parentSnapshot"));
        f.claim();assertNull(f.delivery.process(f.job));
        var proof=f.admissions.begin(f.job);assertEquals(proof,f.admissions.begin(f.job));
        Document expectedUser=Document.parse(test.get("expected").get("user").toString());expectedUser.put("sentAt",proof.startedAt().getTime());
        Document expectedCons=Document.parse(test.get("expected").get("consultant").toString());expectedCons.put("sentAt",proof.startedAt().getTime());
        assertEquals(JSON.valueToTree(expectedUser),JSON.valueToTree(f.pending.get("userPayload")),test.get("label").asText());
        assertEquals(JSON.valueToTree(expectedCons),JSON.valueToTree(f.pending.get("consultantPayload")));
        assertEquals(test.get("expected").get("timeout").asLong()*1000,
                f.timer.getDate("dueAt").getTime()-f.work().get("work",Document.class).get("openingClock",Document.class).getDate("scheduledAt").getTime());
        Date originalDeadline=f.timer.getDate("dueAt");Object pendingIdentity=f.pending.get("_id");int deliveries=f.sent.size();
        assertNull(f.delivery.process(f.job));assertEquals(originalDeadline,f.timer.get("dueAt"));assertEquals(pendingIdentity,f.pending.get("_id"));assertEquals(deliveries,f.sent.size());
        assertEquals(quote,CallOpeningEvidence.snapshot(f.base.row));assertEquals(wallet,f.base.user.getDouble("wallet"));
        if("exotel".equals(test.get("audioCourier").asText())&&"audio".equals(test.get("mode").asText())){
            assertEquals(1,f.sent.size());assertEquals("exotel_call_alert",f.sent.get(0).get("type"));assertEquals("chat",f.sent.get(0).get("callMode"));
            verify(f.pstn,times(2)).dial(eq(r()),eq(u()),eq(c()),anyString(),eq(f.base.user),eq(f.base.consultant));
        }else{assertEquals(2,f.sent.size());verify(f.pstn,never()).dial(any(),any(),any(),any(),any(),any());}
        verify(f.base.users,never()).updateOne(any(Bson.class),any(Bson.class));verify(f.base.consultants,never()).updateOne(any(Bson.class),any(Bson.class));
    }

    @Test void scheduledContinuationTraversesTheRealLifecycleGuardAndOpeningWithSystemRole() throws Exception {
        JsonNode test=modes().filter(v->v.get("mode").asText().equals("session")).findFirst().orElseThrow();Flow f=new Flow(test);
        @SuppressWarnings("unchecked") ObjectProvider<CallLifecycleService> provider=mock(ObjectProvider.class);
        var guard=new MongoCallGuardStore(f.base.mongo,f.opener,mock(CallQueueService.class),f.push,provider);
        var lifecycle=new CallLifecycleService(guard);
        f.base.user.put("wallet",0.0);f.base.consultant.put("sessionsStatus",new Document("isChatLive",false).append("isVoiceLive",false).append("isVideoLive",false));
        StringRedisTemplate redis=mock(StringRedisTemplate.class);@SuppressWarnings("unchecked") ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);when(values.get("ncache:sessions:"+c())).thenReturn("\""+r()+"\"");
        var timers=mock(JavaCallTimerService.class);var queue=mock(CallQueueService.class);
        new CallContinuationService(f.base.mongo,redis,JSON,timers,queue,lifecycle).afterCall(f.base.consultant,"previous","system");
        assertEquals("session",f.plan().get("mode"));assertEquals("system",f.plan().get("callBy"));
        assertEquals("false",f.plan().get("userPayload",Document.class).get("autoAccept"));assertEquals("false",f.plan().get("consultantPayload",Document.class).get("autoAccept"));
        verifyNoInteractions(timers,queue);f.claim();Date deferred=f.delivery.process(f.job);
        Document clock=f.work().get("work",Document.class).get("openingClock",Document.class);
        assertEquals(clock.getDate("consultantNotBefore"),deferred);
        assertEquals(7000,deferred.getTime()-clock.getDate("scheduledAt").getTime());
        assertEquals(60000,f.timer.getDate("dueAt").getTime()-clock.getDate("scheduledAt").getTime());
        assertEquals(1,f.sent.size());assertEquals("session",f.sent.get(0).get("callMode"));assertEquals(0.0,f.base.user.getDouble("wallet"));
    }

    @ParameterizedTest @ValueSource(strings={"user","consultant"}) void invalidPstnPhoneRemainsReviewNotSilentMediaFallback(String actor)throws Exception{
        Flow f=new Flow(modes().filter(v->v.get("audioCourier").asText().equals("exotel")).findFirst().orElseThrow());
        (actor.equals("user")?f.base.user:f.base.consultant).remove("details");
        assertEquals("CALL_OPEN_PHONE_INVALID",assertThrows(CallOpeningPreparationStore.ReviewRequired.class,f::open).getMessage());
        assertTrue(f.base.work.isEmpty());assertEquals("waiting",f.base.row.get("status"));verifyNoInteractions(f.runtime,f.clocks);
    }
    @Test void lostAdmissionModeWriteFenceCannotPublishRuntimeEffects()throws Exception{
        Flow f=chat();f.open();f.claim();doReturn(UpdateResult.acknowledged(0,0L,null)).when(f.base.rows).updateOne(any(Bson.class),any(Bson.class));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->f.delivery.process(f.job));verifyNoInteractions(f.runtime,f.clocks);assertNull(f.pending);assertNull(f.timer);
    }

    @ParameterizedTest @ValueSource(strings={"mode","requestedMode","callModeCourier","used_for"})
    void changedModeAuthorityBeforeAdmissionFailsWithoutAnyRuntimeOrProviderEffect(String field) throws Exception {
        Flow f=chat();f.open();f.claim();if(field.equals("used_for"))f.base.row.put(field,"session");else f.info().put(field,"foreign");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->f.delivery.process(f.job));
        verifyNoInteractions(f.runtime,f.clocks);verify(f.push,never()).sendCallOpening(any(),any(),any(),any(),any(),anyLong(),anyBoolean());assertNull(f.pending);assertNull(f.timer);
    }
    @ParameterizedTest @ValueSource(strings={"mode","requestedMode","callModeCourier","used_for"})
    void changedModeAuthorityAfterAdmissionCannotAuthorizePendingOrRing(String field) throws Exception {
        Flow f=chat();f.open();f.claim();var proof=f.admissions.begin(f.job);
        if(field.equals("used_for"))f.base.row.put(field,"session");else f.info().put(field,"foreign");
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->f.rings.pending(f.job,proof));assertNull(f.pending);assertNull(f.timer);
    }
    @ParameterizedTest @CsvSource({"session,app,chat,private_call,","audio,exotel,chat,private_call,livekit","audio,app,chat,private_call,exotel","chat,app,chat,private_call,exotel","session,app,audio,session,","session,app,chat,session,exotel"})
    void forgedOrContradictoryModeCombinationsCannotPrepare(String requested,String courier,String stored,String kind,String metadata){
        var f=new CallOpeningPreparationStoreTest();f.setup();f.row.put("used_for",kind);f.row.get("session_info",Document.class).put("mode",stored);
        if(metadata!=null)f.row.get("session_info",Document.class).put("callModeCourier",metadata);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->f.store.prepareReady(new CallOpeningPreparationStore.Request(r(),u(),c(),"system",requested,courier,false)));
        verify(f.out,never()).insertOne(any(Document.class));
    }
    @ParameterizedTest @ValueSource(strings={"storedMode","requestedMode","callModeCourier"}) void oldOrIncompleteModeReceiptIsNeverUpgraded(String field)throws Exception{
        Flow f=chat();f.open();f.claim();f.plan().get("parentSnapshot",Document.class).remove(field);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->f.admissions.begin(f.job));assertNull(f.pending);assertNull(f.timer);
    }
    @Test void priorPolicyIsReviewRatherThanAnAutomaticReplay()throws Exception{Flow f=chat();f.open();f.claim();f.plan().put("policy","call-opening-preparation-v2");assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->f.admissions.begin(f.job));}
    @Test void modeEvidenceIsInThePreparationAndAdmissionWriteFilters() throws Exception {
        Flow f=chat();f.open();var prepare=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(f.base.rows).findOneAndUpdate(prepare.capture(),any(Bson.class),any(com.mongodb.client.model.FindOneAndUpdateOptions.class));
        assertModeFilter((Document)prepare.getValue(),f);f.claim();var proof=f.admissions.begin(f.job);f.admissions.fenceCurrent(f.job,proof);
        var writes=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(f.base.rows,times(2)).updateOne(writes.capture(),any(Bson.class));for(Bson filter:writes.getAllValues())assertModeFilter((Document)filter,f);
    }
    @Test void sourceFixtureIsPinnedAndDoesNotClaimFullNodeOrPhoneProviderExecution() throws Exception {assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixture().get("sourceCommit").asText());assertEquals(15,fixture().get("cases").size());assertTrue(fixture().get("scope").asText().contains("synthetic identity stub"));}
    static void assertModeFilter(Document filter,Flow f){for(String key:List.of("mode","requestedMode","callModeCourier")){assertTrue(filter.containsKey("session_info."+key));assertEquals(f.info().get(key),filter.get("session_info."+key));}assertTrue(filter.containsKey("used_for"));assertEquals(f.base.row.get("used_for"),filter.get("used_for"));}
    static Flow chat()throws Exception{return new Flow(modes().filter(v->v.get("mode").asText().equals("chat")).findFirst().orElseThrow());}

    static final class Flow {
        final CallOpeningPreparationStoreTest base=new CallOpeningPreparationStoreTest();final JsonNode test;
        final PushNotificationService push=mock(PushNotificationService.class);final ExotelConsultationDialService pstn=mock(ExotelConsultationDialService.class);
        final CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);final AtomicCallOpeningRepository runtime=mock(AtomicCallOpeningRepository.class);
        final CallOpeningClockRepository clocks=mock(CallOpeningClockRepository.class);final List<Document> sent=new ArrayList<>();
        final CallOpenService opener;final CallOpeningAdmissionStore admissions;final CallOpeningRingStore rings;final CallOpeningDeliveryService delivery;
        CallIntegrationOutboxService.ClaimedJob job;Document pending,timer;
        @SuppressWarnings("unchecked") Flow(JsonNode test){
            this.test=test;base.setup();base.row.put("used_for",test.get("usedFor").asText());
            info().put("mode",test.get("storedMode").asText());info().put("requestedMode",test.get("requestedMode").asText());info().put("callModeCourier",test.get("storedCourier").isNull()?null:test.get("storedCourier").asText());
            base.user.putAll(Document.parse(test.get("user").toString()));base.user.put("wallet",1000.0);
            base.consultant.putAll(Document.parse(test.get("consultant").toString()));base.consultant.put("price",new Document("default",1));
            base.consultant.put("sessionsStatus",new Document("isChatLive",true).append("isVoiceLive",true).append("isVideoLive",true));
            when(push.send(any(),any(),any(),any(),any(),isNull(),eq(false),any())).thenReturn(true);
            opener=new CallOpenService(base.store,pstn,test.get("audioCourier").asText());
            when(outbox.currentClaim(any())).thenAnswer(i->work());
            doAnswer(i->{Document data=work().get("work") instanceof Document d?d:new Document();data.put(i.getArgument(1),i.getArgument(2));work().put("work",data);return null;}).when(outbox).updateWork(any(CallIntegrationOutboxService.ClaimedJob.class),anyString(),any());
            doAnswer(i->{work().getList("completedSteps",String.class).add(i.getArgument(1));return null;}).when(outbox).markStep(any(CallIntegrationOutboxService.ClaimedJob.class),anyString());
            doAnswer(i->{Document update=i.getArgument(1);if(update.get("$set") instanceof Document set)set.forEach((key,value)->set(base.row,key,value));return UpdateResult.acknowledged(1,1L,null);}).when(base.rows).updateOne(any(Bson.class),any(Bson.class));
            MongoCollection<Document> pendingRows=mock(MongoCollection.class),timers=mock(MongoCollection.class);
            when(base.mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(pendingRows);when(base.mongo.getCollection(Collections.JAVA_CALL_TIMERS)).thenReturn(timers);
            when(pendingRows.find(any(Bson.class))).thenAnswer(i->CallOpeningPreparationStoreTest.found(pending));when(timers.find(any(Bson.class))).thenAnswer(i->CallOpeningPreparationStoreTest.found(timer));
            when(pendingRows.insertOne(any(Document.class))).thenAnswer(i->{pending=new Document(i.getArgument(0,Document.class));return null;});
            when(timers.insertOne(any(Document.class))).thenAnswer(i->{timer=new Document(i.getArgument(0,Document.class));return null;});
            when(timers.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(i->{timer.putAll(((Document)i.getArgument(1)).get("$set",Document.class));return UpdateResult.acknowledged(1,1L,null);});
            admissions=new CallOpeningAdmissionStore(base.mongo,outbox);rings=new CallOpeningRingStore(base.mongo,admissions,outbox);
            when(runtime.admit(any())).thenReturn(new AtomicCallOpeningRepository.Admission(AtomicCallOpeningRepository.Kind.CREATED,Map.of()));
            when(clocks.arm(any(),any())).thenReturn(CallOpeningClockRepository.Result.ARMED);
            when(push.sendCallOpening(any(),any(),any(),any(),any(),anyLong(),anyBoolean())).thenAnswer(i->{sent.add(new Document(i.getArgument(4,Map.class)));return true;});
            when(pstn.dial(any(),any(),any(),any(),any(),any())).thenReturn("test-sid");when(pstn.ensureBinding(any(),any(),any(),any(),any())).thenReturn(true);
            delivery=new CallOpeningDeliveryService(admissions,rings,runtime,clocks,outbox,push,pstn,mock(CallAcceptService.class));
        }
        Document info(){return base.row.get("session_info",Document.class);}Document work(){return base.work.values().iterator().next();}Document plan(){return work().get("plan",Document.class);}
        void open(){opener.openCall(test.get("callBy").asText(),u(),c(),r(),test.get("mode").asText(),false);}
        void claim(){work().put("status","RUNNING");work().put("claimToken","synthetic-mode-claim");work().put("completedSteps",new ArrayList<String>());job=new CallIntegrationOutboxService.ClaimedJob(work().getString("_id"),CallOpeningPreparationStore.TYPE,work().get("payload",Document.class),1,List.of(),work());}
        static void set(Document target,String path,Object value){int dot=path.indexOf('.');if(dot<0){target.put(path,value);return;}String head=path.substring(0,dot);Document next=target.get(head) instanceof Document d?d:new Document();target.put(head,next);set(next,path.substring(dot+1),value);}
    }
}
