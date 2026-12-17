package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationRequestValidationTest {
    @TestFactory Stream<DynamicTest> actualPinnedJoiAndMiddlewareOracle() throws Exception {
        ObjectMapper mapper=new ObjectMapper();JsonNode fixture;
        try(var input=getClass().getResourceAsStream("/notification-validation-node-735a12d.json")) {
            assertNotNull(input);fixture=mapper.readTree(input);
        }
        assertEquals("17.13.3",fixture.path("joi").asText());List<DynamicTest> tests=new ArrayList<>();int index=0;
        for(JsonNode c:fixture.path("cases")) {
            tests.add(DynamicTest.dynamicTest(index+++" "+c.path("schema").asText(),()->{
                CryptoService crypto=mock(CryptoService.class);
                if(c.has("decoded"))when(crypto.dataDecryption("encrypted")).thenReturn(mapper.convertValue(c.get("decoded"),Object.class));
                when(crypto.dataDecryption("broken")).thenThrow(new IllegalStateException("fake decryption failure"));
                Map<String,Object> body=mapper.convertValue(c.path("body"),new TypeReference<>(){});
                Map<String,Object> query=mapper.convertValue(c.path("query"),new TypeReference<>(){});
                var failure=new NotificationRequestValidation(crypto).check(c.path("schema").asText(),body,query);
                if(c.path("expected").path("next").asBoolean())assertNull(failure);
                else {
                    assertNotNull(failure);assertEquals(c.path("expected").path("status").asInt(),failure.status());
                    assertEquals(c.path("expected").path("body"),mapper.valueToTree(failure.body()));
                }
                // Node middleware validates a merged/decrypted copy, never mutates req.body/query.
                assertEquals(c.path("body"),mapper.valueToTree(body));assertEquals(c.path("query"),mapper.valueToTree(query));
            }));
        }
        return tests.stream();
    }
}
