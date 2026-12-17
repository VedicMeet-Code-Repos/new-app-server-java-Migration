package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SessionAccessibilitiesNodeParityTest {
    @TestFactory List<DynamicTest> sameActualNodeAccessRulesForInitialJoinAndRejoin()throws Exception{
        JsonNode root;try(var stream=getClass().getResourceAsStream("/session-accessibilities-node-735a12d.json")){
            assertNotNull(stream);root=new ObjectMapper().readTree(stream);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());assertEquals(642,root.path("cases").size());
        List<DynamicTest> tests=new ArrayList<>();int number=0;
        for(var c:root.path("cases"))tests.add(DynamicTest.dynamicTest("access-source-case-"+(number++),()->{
            Document entry=c.path("entry").isNull()?null:Document.parse(c.path("entry").toString());
            List<String> expected=new ArrayList<>();c.path("expected").forEach(v->expected.add(v.asText()));
            assertEquals(expected,SessionAccessibilities.resolve(entry));assertEquals(expected,CallAcceptService.phase2Accessbilities(entry));
            assertEquals(expected,CallAcceptService.acceptedAccessbilities(entry));
        }));return tests;
    }
}
