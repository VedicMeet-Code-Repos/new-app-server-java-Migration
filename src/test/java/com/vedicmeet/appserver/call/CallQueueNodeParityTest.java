package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallQueueNodeParityTest {
    @TestFactory List<DynamicTest> actualProductionQueueModesAndSelection()throws Exception{
        JsonNode root;try(var stream=getClass().getResourceAsStream("/call-queue-node-735a12d.json")){
            assertNotNull(stream);root=new ObjectMapper().readTree(stream);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());
        assertEquals(74,root.path("cases").size());List<DynamicTest> tests=new ArrayList<>();int number=0;
        for(var c:root.path("cases"))tests.add(DynamicTest.dynamicTest("queue-case-"+(number++),()->{
            CallQueueServiceTest.Fake store=new CallQueueServiceTest.Fake();
            store.entries=List.of(new Document("_id","R").append("user_id","U").append("session_info",new Document("mode",c.path("mode").asText())
                    .append("callModeCourier",c.path("courier").isNull()?null:c.path("courier").asText())));
            Document consultant=c.path("consultant").isNull()?null:Document.parse(c.path("consultant").toString());
            var actual=new CallQueueService(store).sendCallNotificationToNextUser(consultant);
            if(c.path("activeModes").isNull())assertNull(store.askedFilters);
            else {int expected=0;var ss=consultant.get("sessionsStatus",Document.class);
                if(Boolean.TRUE.equals(ss.get("isChatLive")))expected+=1;if(Boolean.TRUE.equals(ss.get("isVoiceLive")))expected+=2;if(Boolean.TRUE.equals(ss.get("isVideoLive")))expected+=1;
                assertEquals(expected,store.askedFilters.size());}
            if(c.path("next").isNull())assertNull(actual);
            else {assertNotNull(actual);assertEquals(c.path("next").path("callBy").asText(),actual.callBy);
                assertEquals(c.path("next").path("callMode").asText(),actual.callMode);assertEquals("R",actual.roomId);assertEquals("U",actual.userId);assertEquals("C",actual.consultantId);}
        }));return tests;
    }
    @Test void datastoreFailureMustPropagateSoDurableQueueWorkCanRetry(){
        CallQueueStore store=mock(CallQueueStore.class);var failure=new IllegalStateException("injected DB failure");
        when(store.findWaitingPrivateCalls(anyString(),anyList())).thenThrow(failure);
        assertSame(failure,assertThrows(IllegalStateException.class,()->new CallQueueService(store).sendCallNotificationToNextUser(
                new Document("_id","C").append("sessionsStatus",new Document("isVoiceLive",true)))));
    }
}
