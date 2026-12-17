package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.vedicmeet.appserver.call.*;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import com.vedicmeet.appserver.session.*;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual Java services/controller + loopback carrier HTTP, MODELED stores. Not real Mongo/Redis or Node HTTP parity. */
class ExotelConsultationJavaJourneyTest {
    static final String R="000000000000000000000003",U="000000000000000000000001",C="000000000000000000000002";
    static final String SID="sid-journey-test",TOKEN="test-only-provider-callback-token-0123456789";
    @Test @SuppressWarnings("unchecked")
    void dialBothLegsJoinChatAndSettleOnceDespiteDuplicateAndLateCallbacks() throws Exception {
        AtomicInteger posts=new AtomicInteger(),ledgerRows=new AtomicInteger();AtomicReference<String> form=new AtomicReference<>();
        HttpServer carrier=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        carrier.createContext("/",exchange->{posts.incrementAndGet();form.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] response=("{\"Call\":{\"Sid\":\""+SID+"\"}}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();});carrier.start();
        try {
            OpenStore opened=new OpenStore();ObjectMapper mapper=new ObjectMapper();
            // Build the persisted shape using the REAL booking service, not a hand-written
            // provider fixture. This catches callModeCourier/courier integration mismatches.
            SessionBookingStore bookings=mock(SessionBookingStore.class);
            when(bookings.loadUser(any())).thenReturn(opened.user);when(bookings.loadConsultant(C)).thenReturn(opened.consultant);
            when(bookings.acquire(anyString(),any(java.time.Duration.class))).thenAnswer(i->new SessionBookingStore.Lease(i.getArgument(0),"test-token"));
            when(bookings.nextOrderId()).thenReturn("order-test");
            when(bookings.persist(any(),any(),any(),eq(true),anyString(),anyString(),any(BookingCommitAuthority.class))).thenAnswer(inv->{Document record=inv.getArgument(0);
                record.put("_id",new org.bson.types.ObjectId(R));return new SessionBookingStore.PersistResult(record,0,true);});
            SessionBookingPricingService pricing=mock(SessionBookingPricingService.class);
            when(pricing.quote(anyString(),any(),any(),anyBoolean(),anyString())).thenReturn(
                    new SessionBookingPricingService.Quote(20,10,false,null,false,50,120,null,null));
            ChatServerClient chat=mock(ChatServerClient.class);when(chat.isReady()).thenReturn(true);
            when(chat.createThread(anyMap())).thenReturn(Map.of("success",true,"data","test-chat-thread"));
            when(chat.feedFirstMessageForm(anyMap())).thenReturn(Map.of("success",true));
            Document booked=new SessionBookingService(bookings,pricing,chat,"exotel",mock(SessionBookingSafetyGuard.class)).book(opened.user,
                    Map.of("sessionMeta",Map.of("consultantId",C,"mode","audio"))).data();
            opened.row.clear();opened.row.putAll(booked);
            assertEquals("exotel",session(opened).get("callModeCourier"));assertFalse(session(opened).containsKey("courier"));
            ExotelConsultationStore db=mock(ExotelConsultationStore.class);
            when(db.waitlist(R)).thenAnswer(inv->opened.row);
            when(db.reserve(eq(R),eq(U),eq(C),anyString())).thenAnswer(inv->{session(opened).put("exotelSubmissionAttempt",inv.getArgument(3));
                return new ExotelConsultationStore.Reservation(true,"SUBMITTING",null,120);});
            doAnswer(inv->{session(opened).put("exotelCallSid",SID);session(opened).put("exotelSubmissionState","SUBMITTED");
                return null;}).when(db).submitted(eq(R),anyString(),eq(SID));
            Map<String,Document> inbox=new LinkedHashMap<>();
            doAnswer(inv->{inbox.putIfAbsent(inv.getArgument(3),inv.getArgument(4));return null;})
                    .when(db).enqueueCallback(eq(R),anyString(),eq(SID),anyString(),any());
            StringRedisTemplate redis=mock(StringRedisTemplate.class);ValueOperations<String,String> values=mock(ValueOperations.class);
            HashOperations<String,Object,Object> hashes=mock(HashOperations.class);
            when(redis.opsForValue()).thenReturn(values);when(redis.opsForHash()).thenReturn(hashes);
            when(hashes.entries(R)).thenAnswer(inv->new LinkedHashMap<>(opened.hash));
            when(redis.execute(any(org.springframework.data.redis.core.script.DefaultRedisScript.class),eq(List.of(R)),anyString(),eq(SID)))
                    .thenAnswer(inv->{assertEquals(opened.hash.get("attemptId"),inv.getArgument(2));opened.hash.put("exotelCallSid",SID);return 1L;});
            var gateway=new ExotelHttpGateway(new ExotelHttpGateway.Settings(true,"http://127.0.0.1:"+carrier.getAddress().getPort(),
                    "fake-account","fake-key","fake-token","fake-caller",true,"trans",30,"http://127.0.0.1/callback",TOKEN),mapper,HttpClient.newHttpClient());
            var dial=new ExotelConsultationDialService(db,gateway,redis,mock(SocketEventPublisher.class),true);
            new LegacyCallOpenReference(opened,dial,"exotel").openCall("user",U,C,R,"audio");
            assertEquals(1,posts.get());assertTrue(form.get().contains("CustomField="+R));assertTrue(form.get().contains("TimeLimit=120"));
            assertEquals("chat",opened.userPayload.get("callMode"));assertEquals("exotel_call_alert",opened.alert.get("type"));
            assertEquals(30,opened.missedSeconds);

            JavaCallTimerService timers=mock(JavaCallTimerService.class);CallAcceptStore accepts=mock(CallAcceptStore.class);
            when(accepts.claimAcceptance(eq(R),anyString(),eq(false),anyLong())).thenAnswer(inv->{
                String actor=inv.getArgument(1),status=opened.hash.get("status");CallAcceptStore.ClaimType result;
                if("initiated".equals(status)){opened.hash.put("status","partially_accepted");opened.hash.put("firstAcceptedBy",actor);result=CallAcceptStore.ClaimType.FIRST;}
                else if("partially_accepted".equals(status)&&!actor.equals(opened.hash.get("firstAcceptedBy"))){opened.hash.put("status","accepted");result=CallAcceptStore.ClaimType.SECOND;}
                else result="accepted".equals(status)?CallAcceptStore.ClaimType.ALREADY_ACCEPTED:CallAcceptStore.ClaimType.SAME_ACCEPTOR;
                return new CallAcceptStore.AcceptanceClaim(result,opened.hash);});
            when(accepts.progressWaitlist(eq(R),anyMap(),anyString())).thenAnswer(inv->{if(!"initiated".equals(opened.row.get("status")))return null;
                opened.row.put("status","progress");opened.row.put("timeLap",new Document("startTime",new Date()));return opened.row;});
            doAnswer(inv->{timers.scheduleTimeout(R,U,C,inv.getArgument(1));return null;}).when(accepts).startDurationTimer(eq(R),anyLong());
            when(accepts.findWaitlist(R)).thenReturn(opened.row);
            CallCompletionStore money=mock(CallCompletionStore.class);
            when(money.getCallHash(R)).thenAnswer(inv->new LinkedHashMap<>(opened.hash));when(money.findWaitlist(R)).thenAnswer(inv->opened.row);
            when(money.findUser(U)).thenReturn(opened.user);when(money.findConsultant(C)).thenReturn(opened.consultant);
            when(money.evaluateCompletionPolicy(anyString(),anyString(),any())).thenReturn(new CallCompletionStore.CompletionPolicy(false,false,null));
            when(money.claimExotelAndApply(eq(R),eq(U),eq(C),anyString(),anyString(),any(),any(),any(),any(),any(),any())).thenAnswer(inv->{
                if("completed".equals(opened.row.get("status")))return new CallCompletionStore.ApplyResult(false,0,null);
                CallCompletionStore.ExotelCompletion proof=inv.getArgument(10);assertEquals(session(opened).get("callAttemptId"),proof.attemptId());
                CallCompletionStore.Amounts amounts=inv.getArgument(5);opened.row.put("status","completed");
                opened.user.put("wallet",100-amounts.baseAmount());opened.consultant.put("wallet",amounts.consultantAmount());ledgerRows.addAndGet(2);
                return new CallCompletionStore.ApplyResult(true,amounts.baseAmount(),opened.row);});
            doAnswer(inv->{opened.hash.clear();return null;}).when(money).clearRuntime(R,C);
            var processor=new ExotelConsultationCallbackProcessor(db,redis,new CallAcceptService(accepts),
                    new CallCompletionService(money,new CallTimeoutSettlementService()),mock(CallMissedService.class),mock(CallCancelService.class),timers,mock(CallContinuationService.class),true);
            var ingress=new ExotelConsultationWebhookService(db,true);
            MockMvc http=MockMvcBuilders.standaloneSetup(new ExotelWebhookController(mock(ExotelDirectWebhookService.class),mapper,false,TOKEN,ingress,true))
                    .addInterceptors(new MigrationWriteInterceptor(true,mapper)).build();
            receive(http,mapper,Map.of("EventType","answered","Legs[0][Status]","in-progress"));
            var leg1=lastJob(inbox);processor.process(leg1);assertEquals("partially_accepted",opened.hash.get("status"));
            verify(timers).scheduleMissedUntil(eq(R),eq(U),eq(C),any(Date.class));
            receive(http,mapper,Map.of("EventType","answered","Legs[0][Status]","in-progress","Legs[1][Status]","in-progress"));
            var leg2=lastJob(inbox);processor.process(leg2);assertEquals("progress",opened.row.get("status"));
            verify(timers,times(1)).scheduleTimeout(R,U,C,120);
            verify(accepts).emitJoinCallRoom(eq(C),argThat(payload->"test-chat-thread".equals(payload.get("roomId"))&&R.equals(payload.get("waitlistId"))));
            processor.process(leg1);processor.process(leg2);verify(timers,times(1)).scheduleTimeout(R,U,C,120);
            receive(http,mapper,Map.of("EventType","terminal","ConversationDuration",120,"RecordingUrl","https://recordings.example.test/recording.mp3"));
            var terminal=lastJob(inbox);processor.process(terminal);processor.process(terminal);
            receive(http,mapper,Map.of("EventType","terminal","ConversationDuration",120,"RecordingUrl","https://recordings.example.test/recording.mp3"));
            assertEquals(3,inbox.size());assertEquals("completed",opened.row.get("status"));assertEquals(80.0,opened.user.get("wallet"));
            assertEquals(12.0,opened.consultant.get("wallet"));assertEquals(2,ledgerRows.get());assertEquals(1,posts.get());
            verify(money,times(1)).claimExotelAndApply(eq(R),eq(U),eq(C),anyString(),anyString(),any(),any(),any(),any(),any(),any());
        } finally {carrier.stop(0);}
    }
    private static Document session(OpenStore s){return s.row.get("session_info",Document.class);}
    private static CallIntegrationOutboxService.ClaimedJob lastJob(Map<String,Document> jobs){String id=new ArrayList<>(jobs.keySet()).get(jobs.size()-1);
        return new CallIntegrationOutboxService.ClaimedJob(id,"EXOTEL_CONSULTATION_CALLBACK",jobs.get(id),1,List.of(),new Document());}
    private static void receive(MockMvc http,ObjectMapper mapper,Map<String,Object> fields)throws Exception{
        var body=new LinkedHashMap<String,Object>(fields);body.put("CallSid",SID);body.put("CustomField",R);
        http.perform(post("/v2/webhook/exotel/call-status").header("x-vedicmeet-exotel-token",TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body))).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
    }
    private static class OpenStore implements CallOpenStore {
        final Map<String,String> hash=new LinkedHashMap<>();long missedSeconds;Map<String,Object> userPayload,alert;
        final Document user=new Document("_id",U).append("wallet",100).append("details",new Document("phone","9000000001"))
                .append("subscription","none").append("device",new Document("fcmToken",List.of("test-user-device")).append("uuid",List.of("test-device")));
        final Document consultant=new Document("_id",C).append("wallet",0).append("details",new Document("phone","9000000002"))
                .append("price",new Document("platformShare",60).append("default",20))
                .append("sessionsStatus",new Document("isVoiceLive",true).append("isChatLive",true));
        final Document row=new Document("_id",R).append("user_id",U).append("consultant_id",C).append("status","waiting")
                .append("threadId","test-chat-thread").append("requested_time",120).append("used_for","private_call")
                .append("session_info",new Document("mode","chat").append("callModeCourier","exotel").append("price",10).append("basePrice",20));
        public void sleep(long ms){} public Document findBusyWaitlist(String u,String c){return null;}
        public void deleteCallHash(String r){hash.clear();}public void writeCallHash(String r,Map<String,Object> values,long ttl){values.forEach((k,v)->hash.put(k,String.valueOf(v)));}
        public Document findUserForCall(String u){return user;}public Document findConsultantForCall(String c){return consultant;}
        public void createCallInitated(String u,String c,Map<String,Object> up,Map<String,Object> cp,String attempt){assertEquals(hash.get("attemptId"),attempt);userPayload=up;}
        public void sendFcm(String t,String title,String body,String type,Map<String,Object> p){throw new AssertionError("ordinary incoming_call must not be sent for PSTN");}
        public void sendPstnAlert(String t,String title,String body,Map<String,Object> p){alert=p;}
        public void sendVoip(String v,String type,String title,String body,String name,Map<String,Object> p){throw new AssertionError("PSTN must not send VoIP");}
        public void pushInitiatedLog(String r,String by){}
        public boolean claimOpenWaitlist(String r,String u,String c,String by,String attempt){row.put("status","initiated");session(this).put("callOwner","java");session(this).put("callAttemptId",attempt);return true;}
        public void registerMissedTimer(String r,long seconds){missedSeconds=seconds;}public Map<String,String> readCallHash(String r){return new LinkedHashMap<>(hash);}
    }
}
