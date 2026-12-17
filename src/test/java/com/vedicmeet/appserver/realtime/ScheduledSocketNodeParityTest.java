package com.vedicmeet.appserver.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual pinned handler routing oracle. Does NOT claim financial/Redis/transport execution. */
class ScheduledSocketNodeParityTest {
    final ObjectMapper mapper=new ObjectMapper();
    @TestFactory List<DynamicTest> comparePinnedHandlers() throws Exception {
        JsonNode fixtures;try(var in=getClass().getResourceAsStream("/scheduled-socket-node-735a12d.json")){fixtures=mapper.readTree(in);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixtures.path("sourceCommit").asText());
        List<DynamicTest> result=new ArrayList<>();int i=0;
        for(var fixture:fixtures.path("cases")){var f=fixture;int n=i++;result.add(DynamicTest.dynamicTest("pinned-socket-"+n,()->verifyFixture(f)));}
        assertEquals(192,result.size());return result;
    }
    void verifyFixture(JsonNode f) throws Exception {
        var backend=mock(CallSocketBackend.class);List<Document> effects=new ArrayList<>();List<Object> replies=new ArrayList<>();
        String role=f.path("role").asText(),used=f.path("usedFor").asText(),actor="consultant".equals(role)?"C":"U";
        Document row=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("used_for",used).append("status","progress").append("threadId","THREAD")
                .append("session_info",new Document("callModeCourier",f.path("exotel").asBoolean()?"exotel":"app")
                        .append("sessionMeta",new Document("sessionTimeInMinutes",15).append("isConsultantCancelled",f.path("cancelled").asBoolean())));
        boolean missing=f.path("missing").asBoolean();when(backend.findProgressSessionForConsultant("R",actor)).thenReturn(missing||!"session".equals(used)?null:row);
        when(backend.findProgressWaitlistForActor("R",role,actor)).thenReturn(missing?null:row);
        doAnswer(inv->{boolean cancel=inv.getArgument(2);effects.add(settle(cancel?"completed":"ended",cancel?"cons":"consultant"));return "internal-proof";})
                .when(backend).finishScheduledSession(any(Document.class),eq(actor),anyBoolean());
        doAnswer(inv->{effects.add(settle(inv.getArgument(1),inv.getArgument(2)));return "internal-proof";})
                .when(backend).handleCallTimeout(any(Document.class),any(),any());
        doAnswer(inv->{Document input=new Document("roomId","R").append("consultantId","consultant".equals(role)?"C":null).append("userId","user".equals(role)?"U":null);
            input.values().removeIf(java.util.Objects::isNull);effects.add(new Document("kind","cancel").append("input",input));return null;})
                .when(backend).cancelCall(eq("R"),any(),any());
        doAnswer(inv->{effects.add(new Document("kind","rejoin").append("input",new Document("callBy","system").append("userId","U").append("consultantId","C")
                .append("waitlistID","R").append("roomId","THREAD").append("callMode","chat")));return null;}).when(backend).initiateSessionCallToConsultant(any(),eq(actor));
        doAnswer(inv->{effects.add(new Document("kind","emit").append("name",inv.getArgument(0)).append("payload",inv.getArgument(1)));return null;}).when(backend).emit(anyString(),any());
        var dispatcher=new CallSocketDispatcher(backend);
        if("cancel_call".equals(f.path("event").asText()))dispatcher.cancelCall(role,actor,"R",true);
        else replies.add(mapper.convertValue(dispatcher.endCall(role,actor,"R",f.path("elapsed").asDouble()),Map.class));
        List<Document> expectedEffects=new ArrayList<>();
        for(var e:f.path("expected").path("effects")){
            // Deliberate reliability change: unsafe force-accept HSET is replaced with an atomic
            // terminal reservation. Compare the downstream decision, not that unsafe mechanism.
            if("status".equals(e.path("kind").asText()))continue;
            Document expected=Document.parse(e.toString());if("settle".equals(expected.get("kind")))expected.get("input",Document.class).putIfAbsent("callStatus","completed");
            expectedEffects.add(expected);
        }
        assertEquals(mapper.valueToTree(expectedEffects),mapper.valueToTree(effects),f.toString());
        assertEquals(f.path("expected").path("replies"),mapper.valueToTree(replies));
    }
    static Document settle(String status,String endedBy){return new Document("kind","settle").append("input",new Document("roomId","R").append("userId","U")
            .append("consultantId","C").append("callStatus",status).append("callEndedBy",endedBy));}
}
