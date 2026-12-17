package com.vedicmeet.appserver.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Regression guards for cross-surface failures caught by the full discovery QA run. */
class OptionalEnvelopeAndQueryContractTest {
    @Test void optionalErrorIsAbsentEvenWithAPlainJacksonMapper()throws Exception {
        var json=new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(ApiResponse.ok("ok",Map.of())));
        assertFalse(json.has("error"));assertEquals(4,json.size());assertTrue(json.has("result"));
    }
    @Test void validationFalseErrorIsStillPartOfTheSourceEnvelope()throws Exception {
        var json=new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(ApiResponse.validationFail(400,"required")));
        assertTrue(json.has("error"));assertFalse(json.path("error").asBoolean());assertTrue(json.path("result").isArray());
    }
    @Test void missingBoundQueryEnumRemainsRequired() {
        var failure=assertThrows(ValidationException.class,()->JoiValidation.requireEnumParam("couponType",null,"COUPON","PROMOCODE","OFFERS"));
        assertEquals("\"couponType\" is required",failure.getMessage());
    }
    @Test void explicitBodyNullKeepsItsEnumErrorInsteadOfBecomingAbsent() {
        Map<String,Object> input=new LinkedHashMap<>();input.put("couponType",null);
        var failure=assertThrows(ValidationException.class,()->JoiValidation.requireEnum(input,"couponType","COUPON","PROMOCODE","OFFERS"));
        assertEquals("\"couponType\" must be one of [COUPON, PROMOCODE, OFFERS]",failure.getMessage());
    }
}
