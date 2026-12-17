package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.call.*;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Confirms core action dispatch, not provider/Mongo/Redis delivery or timing atomicity. */
class ExotelConsultationDispatchNodeParityTest {
    @TestFactory List<DynamicTest> actualNodeActionPlans()throws Exception{
        JsonNode root;
        try(var file=getClass().getResourceAsStream("/exotel-dispatch-node-735a12d.json")){assertNotNull(file);root=new ObjectMapper().readTree(file);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());
        assertEquals(29,root.path("cases").size());List<DynamicTest> tests=new ArrayList<>();
        for(var c:root.path("cases"))tests.add(DynamicTest.dynamicTest(c.path("state").asText()+"/"+c.path("redisStatus").asText()+"/"+c.path("seconds"),()->{
            var f=new ExotelConsultationProcessorTest();f.ready(c.path("redisStatus").asText());
            Document row=ExotelConsultationIngressTest.row().append("status",c.path("waitlistStatus").asText());
            when(f.store.waitlist(ExotelConsultationProcessorTest.R)).thenReturn(row);
            List<String> actions=new ArrayList<>();
            when(f.accept.acceptCall(anyString(),nullable(String.class),nullable(String.class),isNull())).thenAnswer(inv->{
                actions.add("accept:"+(inv.getArgument(1)!=null?"user":"consultant"));return CallAcceptService.AcceptOutcome.PARTIALLY_ACCEPTED;});
            when(f.complete.completeFromExotel(anyString(),any())).thenAnswer(inv->{
                var proof=inv.getArgument(1,CallCompletionStore.ExotelCompletion.class);
                actions.add("complete:"+(int)proof.conversationSeconds());return new CallCompletionService.Result(
                        proof.forced()?CallCompletionService.Outcome.COMPLETED:CallCompletionService.Outcome.REDIS_NOT_ACCEPTED,null,0);});
            when(f.missed.handleProvider(anyString(),anyString(),anyString(),anyString(),anyString())).thenAnswer(inv->{actions.add("missed");return CallMissedService.Outcome.MISSED_BOTH;});
            when(f.cancel.cancelProvider(anyString(),anyString(),anyString(),anyString(),anyString(),nullable(String.class),nullable(String.class))).thenAnswer(inv->{
                actions.add("cancel:"+(inv.getArgument(5)!=null&&inv.getArgument(6)!=null?"both":inv.getArgument(5)!=null?"user":"consultant"));return CallCancelService.CancelOutcome.CANCELLED;});
            f.processor().process(f.job(c.path("state").asText(),c.path("seconds").asDouble()));
            List<String> expected=new ArrayList<>();c.path("expectedActions").forEach(a->expected.add(a.asText()));assertEquals(expected,actions);
        }));
        return tests;
    }
}
