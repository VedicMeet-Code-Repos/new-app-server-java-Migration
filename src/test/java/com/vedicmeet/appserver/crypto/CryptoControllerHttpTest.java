package com.vedicmeet.appserver.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.web.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockPart;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-level tests for the JSON and multipart/form-data variants of /v2/v1/crypto. */
class CryptoControllerHttpTest {

    private static final String DUMMY_KEY = "dummy_test_key_not_a_real_secret";
    private static final String ENCRYPT = "/v2/v1/crypto/encrypt";
    private static final String DECRYPT = "/v2/v1/crypto/decrypt";
    private static final String MESSAGE = "CMS details fetched successfully";

    private final ObjectMapper mapper = new ObjectMapper();
    private final CryptoService service = new CryptoService(new CryptoUtil(DUMMY_KEY), mapper);
    private final MockMvc http = MockMvcBuilders.standaloneSetup(new CryptoController(service))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
            .build();

    @Test
    void multipartDecryptReturnsOriginalObject() throws Exception {
        Map<String, Object> original = paymentInit();

        JsonNode body = ok(multipart(DECRYPT).part(text("reqData", service.encrypt(original))));

        assertEquals(mapper.valueToTree(original), body.get("result"));
    }

    @Test
    void jsonDecryptStillWorks() throws Exception {
        Map<String, Object> original = paymentInit();
        String json = mapper.writeValueAsString(Map.of("reqData", service.encrypt(original)));

        JsonNode body = ok(post(DECRYPT).contentType(MediaType.APPLICATION_JSON).content(json));

        assertEquals(mapper.valueToTree(original), body.get("result"));
    }

    @Test
    void multipartDecryptWithoutReqDataReturnsEmptyString() throws Exception {
        JsonNode body = ok(multipart(DECRYPT).part(text("other", "value")));

        assertEquals(mapper.valueToTree(""), body.get("result"));
    }

    @Test
    void multipartDecryptWithInvalidTextReturnsNodeErrorEnvelope() throws Exception {
        http.perform(multipart(DECRYPT).part(text("reqData", "this is not encrypted")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.result").isEmpty());
    }

    @Test
    void multipartEncryptRoundTripsAllTextFields() throws Exception {
        JsonNode encrypted = ok(multipart(ENCRYPT)
                .part(text("paidAmount", "100")).part(text("note", "नमस्ते + a&b")));

        JsonNode decrypted = ok(multipart(DECRYPT)
                .part(text("reqData", encrypted.get("result").asText())));

        assertEquals(mapper.valueToTree(Map.of("paidAmount", "100", "note", "नमस्ते + a&b")),
                decrypted.get("result"));
    }

    @Test
    void jsonEncryptStillWorks() throws Exception {
        JsonNode body = ok(post(ENCRYPT).contentType(MediaType.APPLICATION_JSON)
                .content("{\"hello\":\"world\",\"num\":123}"));

        assertEquals(Map.of("hello", "world", "num", 123),
                service.dataDecryption(body.get("result").asText()));
    }

    @Test
    void requestsWithoutContentTypeOrBodyKeepTheirExistingResult() throws Exception {
        assertEquals("", ok(post(DECRYPT)).get("result").asText());
        assertEquals(Map.of(), service.dataDecryption(ok(post(ENCRYPT)).get("result").asText()));
    }

    private JsonNode ok(RequestBuilder request) throws Exception {
        String content = http.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value(MESSAGE))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(content);
    }

    private static MockPart text(String name, String value) {
        return new MockPart(name, value.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, Object> paymentInit() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("_id", "64b7f0c2a1b2c3d4e5f60718");
        value.put("paidAmount", "100");
        value.put("rechargeAmount", 84.75);
        value.put("coins", "100");
        value.put("status", true);
        return value;
    }
}
