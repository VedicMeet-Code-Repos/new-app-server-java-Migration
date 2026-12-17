package com.vedicmeet.appserver.crypto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Faithful-behaviour tests for the public /v1/crypto routes (Node crypto.js).
 * Verifies the envelope message, the encrypt->decrypt round-trip, and the two
 * "empty string" edge cases Node produces (missing / non-string reqData).
 */
class CryptoControllerTest {

    private static final String TEST_KEY = "vedicmeet_test_key_do_not_use_in_prod";

    private final CryptoUtil cryptoUtil = new CryptoUtil(TEST_KEY);
    private final CryptoService service = new CryptoService(cryptoUtil, new ObjectMapper());
    private final CryptoController controller = new CryptoController(service);

    @Test
    void encryptReturnsSaltedCipherWithCmsMessage() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("hello", "world");
        body.put("num", 123);

        var res = controller.encrypt(body);

        assertTrue(res.isSuccess());
        assertEquals(200, res.getCode());
        assertEquals("CMS details fetched successfully", res.getMessage());
        assertTrue(res.getResult() instanceof String);
        assertTrue(((String) res.getResult()).startsWith("U2FsdGVkX1"),
                "result must be an OpenSSL Salted__ base64 string");
    }

    @Test
    void encryptThenDecryptRoundTrips() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("a", 1);
        body.put("b", "two");

        String cipher = (String) controller.encrypt(body).getResult();

        Map<String, Object> decBody = new LinkedHashMap<>();
        decBody.put("reqData", cipher);
        var res = controller.decrypt(decBody);

        assertTrue(res.isSuccess());
        assertEquals("CMS details fetched successfully", res.getMessage());
        assertEquals(body, res.getResult());
    }

    @Test
    void decryptWithNoBodyReturnsEmptyString() {
        // Node: req.body?.reqData === undefined -> default "" -> returns ""
        var res = controller.decrypt(null);
        assertTrue(res.isSuccess());
        assertEquals("", res.getResult());
    }

    @Test
    void decryptWithNonStringReqDataReturnsEmptyString() {
        // Node: typeof data !== "string" -> returns ""
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reqData", 42);
        var res = controller.decrypt(body);
        assertTrue(res.isSuccess());
        assertEquals("", res.getResult());
    }
}
