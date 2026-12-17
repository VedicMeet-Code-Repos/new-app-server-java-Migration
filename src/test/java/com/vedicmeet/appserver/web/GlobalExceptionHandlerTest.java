package com.vedicmeet.appserver.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PROMPT 15 — verifies the single place that turns a thrown {@link ValidationException} into the
 * Node-shaped error envelope the mobile apps parse: {@code {success:false, code, message, result}}.
 *
 * <p>Node's {@code validateRequest} answers HTTP 400 with {@code result:[]}; a token failure is 401;
 * the existing Java generic fallback stays HTTP 200 with {@code success:false}.
 * Node next(error) handlers can return HTTP 500 and require separate endpoint contracts.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void validationExceptionMapsToNode400Envelope() {
        ResponseEntity<ApiResponse<Object>> res =
                handler.handleJoi(new ValidationException("\"meditationMediaId\" is required"));

        assertEquals(400, res.getStatusCode().value());
        ApiResponse<Object> body = res.getBody();
        assertNotNull(body);
        assertEquals(400, body.getCode());
        assertFalse(body.isSuccess());
        assertEquals(false, body.getError());
        assertEquals("\"meditationMediaId\" is required", body.getMessage());
        assertTrue(body.getResult() instanceof Collection<?> && ((Collection<?>) body.getResult()).isEmpty(),
                "Node returns result:[] (an empty array), not null");
    }

    @Test
    void missingRequestParamIsReportedAsRequiredWith400() {
        ResponseEntity<ApiResponse<Object>> res = handler.handleMissingParam(
                new org.springframework.web.bind.MissingServletRequestParameterException("couponType", "String"));

        assertEquals(400, res.getStatusCode().value());
        assertNotNull(res.getBody());
        assertFalse(res.getBody().isSuccess());
        assertEquals("\"couponType\" is required", res.getBody().getMessage());
    }

    @Test
    void tokenFailureMapsTo401() {
        ResponseEntity<ApiResponse<Object>> res =
                handler.handleToken(new GlobalExceptionHandler.TokenException("Invalid token"));

        assertEquals(401, res.getStatusCode().value());
        assertNotNull(res.getBody());
        assertFalse(res.getBody().isSuccess());
        assertEquals("Invalid token", res.getBody().getMessage());
    }

    @Test
    void genericFailureStaysHttp200WithSuccessFalse() {
        ResponseEntity<ApiResponse<Object>> res = handler.handleGeneric(new RuntimeException("boom"));

        assertEquals(200, res.getStatusCode().value());
        assertNotNull(res.getBody());
        assertFalse(res.getBody().isSuccess());
        assertEquals("boom", res.getBody().getMessage());
    }
}
