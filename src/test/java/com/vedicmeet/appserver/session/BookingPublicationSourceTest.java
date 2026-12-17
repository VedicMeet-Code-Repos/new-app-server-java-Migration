package com.vedicmeet.appserver.session;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BookingPublicationSourceTest {
    static JsonNode fixture()throws Exception{try(var in=BookingPublicationSourceTest.class.getResourceAsStream("/booking-publication-node-735a12d.json")){assertNotNull(in);return new ObjectMapper().readTree(in);}}
    @TestFactory Collection<DynamicTest> sourceSynchronousResponseFailureCannotStartItsContinuation()throws Exception{
        List<DynamicTest> tests=new ArrayList<>();for(JsonNode test:fixture().get("cases"))tests.add(DynamicTest.dynamicTest(test.get("fault").asText(),()->{
            var r=new BookingResponsePublicationTest.Rig();r.converterTransactions();String fault=test.get("fault").asText();var output=new BookingResponseConverterTest.Output(r,fault.equals("serialize")?"write":fault);
            var converter=new BookingResponseMessageConverter(BookingResponseConverterTest.json(),r.publication);
            if(test.get("continued").asBoolean())assertDoesNotThrow(()->converter.write(BookingResponseConverterTest.body(r),MediaType.APPLICATION_JSON,output));
            else assertThrows(java.io.IOException.class,()->converter.write(BookingResponseConverterTest.body(r),MediaType.APPLICATION_JSON,output));
            assertEquals(test.get("continued").asBoolean(),"PENDING".equals(r.call.get("status")));assertTrue(output.phases.stream().allMatch("HELD"::equals));
        }));return tests;
    }
    @Test void scopeAndSourceAreNotAWholeLifecycleClaim()throws Exception{assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixture().get("sourceCommit").asText());assertTrue(fixture().get("evidence").asText().contains("marker replacing the IIFE body"));assertEquals(3,fixture().get("cases").size());}
}
