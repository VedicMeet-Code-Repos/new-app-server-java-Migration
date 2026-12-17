package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Exact pure source functions, NOT a running-service/provider/transaction parity claim. */
class CallTerminalEffectsNodeTest {
    @TestFactory List<DynamicTest> comparesActualNodeTemplatesAndRounding()throws Exception{
        ObjectMapper mapper=new ObjectMapper();JsonNode fixture;try(var stream=getClass().getResourceAsStream("/terminal-effects-node-735a12d.json")){assertNotNull(stream);fixture=mapper.readTree(stream);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixture.path("sourceCommit").asText());
        List<DynamicTest> tests=new ArrayList<>();int n=0;
        for(var c:fixture.path("templatesCases"))tests.add(DynamicTest.dynamicTest("source-terminal-template-"+(n++),()->{
            String scenario=c.path("scenario").asText();boolean cancel=scenario.endsWith("cancel");
            String requestedUser="consultant-cancel".equals(scenario)?null:"U",requestedCons="user-cancel".equals(scenario)?null:"C";
            var r=new MongoCallTerminalStore.Request(cancel?CallTerminalPolicy.Kind.CANCEL:CallTerminalPolicy.Kind.MISS,"R","U","C","A",requestedUser,requestedCons,"call",false,null,null);
            boolean partial=List.of("consultant-missed","user-missed","repeated-user-miss").contains(scenario);
            var call=CallTerminalPolicyTest.call(partial?"partially_accepted":"initiated");if(partial)call.put("firstAcceptedBy","consultant-missed".equals(scenario)?"U":"C");
            var plan=CallTerminalPolicy.evaluate(r.kind(),"call",call,CallTerminalPolicyTest.row("initiated"),requestedUser,requestedCons);
            var actual=CallTerminalNotificationStore.plan(r,plan,"repeated-user-miss".equals(scenario),new Document("name",c.path("name").asText()));
            assertEquals(c.path("expected").size(),actual.size());
            for(int i=0;i<actual.size();i++){
                var expected=c.path("expected").get(i);var notice=actual.get(i);assertEquals(expected.path("title").asText(),notice.title());assertEquals(expected.path("body").asText(),notice.body());
                assertEquals(expected.path("data"),mapper.readTree(notice.data().toJson()));
            }
        }));
        for(var c:fixture.path("roundingCases"))tests.add(DynamicTest.dynamicTest("source-terminal-duration-"+c.path("milliseconds").asLong(),()->
                assertEquals(c.path("expected").asDouble(),CallTerminalAvailabilityStore.minutes(c.path("milliseconds").asLong()))));
        assertEquals(40,tests.size());return tests;
    }
}
