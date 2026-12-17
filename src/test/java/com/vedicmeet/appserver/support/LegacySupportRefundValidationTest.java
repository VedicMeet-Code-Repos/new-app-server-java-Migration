package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacySupportRefundValidationTest {
    @TestFactory Stream<DynamicTest> actualMobileAndAdminJoiCases() throws Exception {
        ObjectMapper mapper=new ObjectMapper();JsonNode fixture;
        try(var input=getClass().getResourceAsStream("/support-refund-node-735a12d.json")){assertNotNull(input);fixture=mapper.readTree(input);}
        List<DynamicTest> tests=new ArrayList<>();int i=0;
        for(JsonNode c:fixture.path("validation"))tests.add(DynamicTest.dynamicTest((i++)+"-"+c.path("scope").asText(),()->{
            Map<String,Object> input=mapper.convertValue(c.path("input"),new TypeReference<>(){});
            var failure=LegacySupportRefundValidation.check(input,Map.of(),mock(CryptoService.class));
            if(c.path("expected").path("valid").asBoolean())assertNull(failure);
            else {
                assertNotNull(failure);assertEquals(400,failure.status());
                assertEquals(c.path("expected").path("message").asText(),failure.body().get("message"));
                assertEquals(false,failure.body().get("error"));assertEquals(List.of(),failure.body().get("result"));
            }
            assertEquals(c.path("input"),mapper.valueToTree(input));
        }));return tests.stream();
    }
}
