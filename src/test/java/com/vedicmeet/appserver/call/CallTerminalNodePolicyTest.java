package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CallTerminalNodePolicyTest {
    @TestFactory List<DynamicTest> followsActualNodeDispatcherAndUserMissedHelperNotJustItsName()throws Exception{
        JsonNode root;try(var stream=getClass().getResourceAsStream("/terminal-policy-node-735a12d.json")){
            assertNotNull(stream);root=new ObjectMapper().readTree(stream);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());assertEquals(76,root.path("cases").size());
        List<DynamicTest> tests=new ArrayList<>();int number=0;
        for(var c:root.path("cases"))tests.add(DynamicTest.dynamicTest("terminal-source-case-"+(number++),()->{
            Map<String,String> call=c.path("phase").isNull()?Map.of():CallTerminalPolicyTest.call(c.path("phase").asText());
            if(!c.path("first").isNull())call.put("firstAcceptedBy",c.path("first").asText());
            var plan=CallTerminalPolicy.evaluate(CallTerminalPolicy.Kind.MISS,c.path("callType").asText(),call,Document.parse(c.path("row").toString()),"U","C");
            JsonNode expected=c.path("expected");if(!expected.path("valid").asBoolean()){assertNull(plan);return;}
            assertNotNull(plan);assertEquals(expected.path("status").asText(),plan.status());assertEquals(expected.path("flagConsultant").asBoolean(),plan.flagConsultant());
            assertEquals(expected.path("userMissedHelper").asBoolean(),plan.userMissedHelper());assertEquals(expected.path("nextUser").asBoolean(),plan.nextUser());
            assertEquals(expected.path("sessionSettlement").asBoolean(),plan.sessionSettlement());assertEquals(expected.path("consultantHelperHasUser").asBoolean(),plan.consultantHelperHasUser());
            expected.path("initiatedAs").forEach(actor->assertEquals("system",actor.asText(),"Source missed-user continuation actor, not the queue selector's cons actor"));
        }));return tests;
    }
}
