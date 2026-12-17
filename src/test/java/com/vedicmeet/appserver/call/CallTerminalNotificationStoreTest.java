package com.vedicmeet.appserver.call;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.bson.types.ObjectId;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CallTerminalNotificationStoreTest {
    MongoTemplate mongo;CallIntegrationOutboxService outbox;CallTerminalNotificationStore store;Document user,cons;
    Map<String,MongoCollection<Document>> collections=new HashMap<>();
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        mongo=mock(MongoTemplate.class);outbox=mock(CallIntegrationOutboxService.class);store=new CallTerminalNotificationStore(mongo,outbox);
        user=new Document("name","Caller").append("device",new Document("fcmToken",List.of("fake-device-user")));
        cons=new Document("device",new Document("fcmToken",List.of("fake-device-cons")));
        when(mongo.getCollection(anyString())).thenAnswer(inv->collections.computeIfAbsent(inv.getArgument(0),name->{
            MongoCollection<Document> c=mock(MongoCollection.class);FindIterable<Document> f=mock(FindIterable.class);when(c.find(any(Bson.class))).thenReturn(f);
            when(f.first()).thenAnswer(call->Collections.USERS.equals(name)?user:cons);return c;}));
    }
    MongoCallTerminalStore.Request request(CallTerminalPolicy.Kind kind,String requestedUser,String requestedCons){return new MongoCallTerminalStore.Request(kind,"R","U","C","A",requestedUser,requestedCons,"call",false,null,null);}
    CallTerminalPolicy.Plan plan(MongoCallTerminalStore.Request r,String phase,String first){var call=CallTerminalPolicyTest.call(phase);if(first!=null)call.put("firstAcceptedBy",first);
        return CallTerminalPolicy.evaluate(r.kind(),"call",call,CallTerminalPolicyTest.row("initiated"),r.requestedUser(),r.requestedConsultant());}
    @Test void bothMissPreservesHelperNullNameAndDistinctUserTemplate(){
        var r=request(CallTerminalPolicy.Kind.MISS,"U","C");var notices=CallTerminalNotificationStore.plan(r,plan(r,"initiated",null),false,user);
        assertEquals(2,notices.size());assertFalse(notices.get(0).saveMessage());assertEquals("User",notices.get(0).data().get("userName"));
        assertEquals("Missed Call Alert",notices.get(0).title());assertEquals("direct",notices.get(1).style());assertFalse(notices.get(1).body().endsWith(".."));
    }
    @Test void userAcceptedConsultantMissSendsHelperNoticeToBothWithNoUserMissAnalytics(){
        var r=request(CallTerminalPolicy.Kind.MISS,"U","C");var p=plan(r,"partially_accepted","U");var notices=CallTerminalNotificationStore.plan(r,p,false,user);
        assertEquals(2,notices.size());assertEquals("Caller",notices.get(0).data().get("userName"));assertEquals("fcm",notices.get(1).style());
        store.record("I",r,p,false,new Date());verify(outbox,never()).enqueue(anyString(),eq("CALL_TERMINAL_INTERAKT"),any());
    }
    @Test void consultantAcceptedUserMissUsesDirectNotificationAndSourcePunctuation(){
        var r=request(CallTerminalPolicy.Kind.MISS,"U","C");var notices=CallTerminalNotificationStore.plan(r,plan(r,"partially_accepted","C"),false,user);
        assertEquals(1,notices.size());assertEquals("user",notices.get(0).role());assertEquals("direct",notices.get(0).style());assertTrue(notices.get(0).body().endsWith(".."));
        assertEquals("order-history",notices.get(0).data().get("screen"));
    }
    @Test void secondUserMissEarlyReturnSuppressesNoticeHistoryAndInterakt(){
        var r=request(CallTerminalPolicy.Kind.MISS,"U","C");store.record("I",r,plan(r,"partially_accepted","C"),true,new Date());
        verifyNoInteractions(outbox);assertFalse(collections.containsKey(Collections.NOTIFICATIONS));
    }
    @Test void consultantOnlyCancelUsesNullHelperActorAndBothIdCancelDoesNotFlag(){
        var r=request(CallTerminalPolicy.Kind.CANCEL,null,"C");var notices=CallTerminalNotificationStore.plan(r,plan(r,"initiated",null),false,user);
        assertEquals(1,notices.size());assertEquals("Call Cancelled",notices.get(0).title());assertNull(notices.get(0).data().get("userName"));assertTrue(notices.get(0).saveMessage());
        var both=request(CallTerminalPolicy.Kind.CANCEL,"U","C");assertTrue(CallTerminalNotificationStore.plan(both,plan(both,"initiated",null),false,user).isEmpty());
    }
    @Test void userCancelNotificationUsesBoundUserInsteadOfCrashingOnConsultantIdLookup(){
        var r=request(CallTerminalPolicy.Kind.CANCEL,"U",null);var notices=CallTerminalNotificationStore.plan(r,plan(r,"initiated",null),false,user);
        assertEquals("Caller missed your call.",notices.get(0).body());assertEquals("",notices.get(0).pushType());
        assertEquals("User missed your call.",CallTerminalNotificationStore.plan(r,plan(r,"initiated",null),false,null).get(0).body());
    }
    @Test void historyUsesActualNotificationsCollectionObjectIdDefaultsAndOneDayExpiryWithoutTokens(){
        var r=request(CallTerminalPolicy.Kind.CANCEL,"U",null);Date now=new Date(1000);store.record("I",r,plan(r,"initiated",null),false,now);
        var notice=ArgumentCaptor.forClass(Document.class);verify(collections.get(Collections.NOTIFICATIONS)).insertOne(notice.capture());Document h=notice.getValue();
        assertInstanceOf(ObjectId.class,h.get("_id"));assertEquals("C",h.get("receiverId"));assertEquals("cons",h.get("userType"));assertEquals(false,h.get("isRead"));assertEquals(true,h.get("status"));
        assertEquals(new Date(86_401_000L),h.get("expireAt"));assertEquals(List.of(),h.get("readByReceiver"));assertEquals("Caller missed your call.",h.get("message"));
        var payload=ArgumentCaptor.forClass(Document.class);verify(outbox).enqueue(eq("I:NOTICE:user-cancel-consultant"),eq("CALL_TERMINAL_NOTIFICATION"),payload.capture());
        assertFalse(payload.getValue().toJson().contains("fake-device"));assertFalse(h.toJson().contains("fake-device"));
    }
    @Test void noDevicesDoesNotInventHistoryButUserMissInteraktStillQueued(){
        user=new Document();cons=new Document();var r=request(CallTerminalPolicy.Kind.MISS,"U","C");store.record("I",r,plan(r,"initiated",null),false,new Date());
        assertFalse(collections.containsKey(Collections.NOTIFICATIONS));verify(outbox).enqueue("I:INTERAKT","CALL_TERMINAL_INTERAKT",new Document("intentId","I").append("userId","U"));
    }
    @Test void tokenExtractionRejectsInvalidEntriesAndDeDuplicates(){assertEquals(List.of("fake-device"),CallTerminalNotificationStore.tokens(new Document("device",new Document("fcmToken",java.util.Arrays.asList(null,12," ","fake-device","fake-device")))));}
    @Test void requiredOutboxFailurePropagatesToRollbackHistory(){
        doThrow(new IllegalStateException("injected failure")).when(outbox).enqueue(any(),any(),any());var r=request(CallTerminalPolicy.Kind.CANCEL,"U",null);
        assertThrows(IllegalStateException.class,()->store.record("I",r,plan(r,"initiated",null),false,new Date()));
    }
    @Test void scheduledAudioEndingIsDataOnlyForBothWithoutHistoryRowsOrPersistedTokens(){
        cons.put("accountName","Astrologer");var r=request(CallTerminalPolicy.Kind.MISS,"U","C");
        store.recordSessionEnded("I",r,new Document("session_info",new Document("mode","audio")),new Date());
        var payload=ArgumentCaptor.forClass(Document.class);verify(outbox,times(2)).enqueue(anyString(),eq("CALL_TERMINAL_NOTIFICATION"),payload.capture());
        assertFalse(collections.containsKey(Collections.NOTIFICATIONS));
        for(Document p:payload.getAllValues()){assertEquals("data-only",p.get("style"));assertEquals("session_ended",p.get("data",Document.class).get("type"));assertEquals("R",p.get("data",Document.class).get("sessionId"));assertFalse(p.toJson().contains("fake-device"));}
        assertEquals("Caller ended the call",payload.getAllValues().get(0).get("body"));assertEquals("Astrologer ended the call",payload.getAllValues().get(1).get("body"));
    }
    @Test void chatSessionEndingDoesNotInventAnAudioCallEndedPush(){store.recordSessionEnded("I",request(CallTerminalPolicy.Kind.MISS,"U","C"),new Document("session_info",new Document("mode","chat")),new Date());verifyNoInteractions(outbox);}
}
