package com.vedicmeet.appserver.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class NodeBodyParserFilterTest {
    private final NodeBodyParserFilter filter = new NodeBodyParserFilter();
    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {"null", "true", "42", "\"text\"", "   ", "{\"a\":}", "{} {}", "{\"a\":1"})
    void rejectsMalformedAndNonObjectJsonBeforeTheChain(String body) throws Exception {
        MockHttpServletResponse response = reject("application/json", body.getBytes(StandardCharsets.UTF_8));
        assertEquals(400, response.getStatus());
        Map<?, ?> payload = mapper.readValue(response.getContentAsByteArray(), Map.class);
        assertEquals(2, payload.size());
        assertEquals(false, payload.get("success"));
        assertNotNull(payload.get("message"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "[]", "{\"nested\":{\"x\":null}}", "\uFEFF{\"text\":\"hello\"}"})
    void acceptedBodyCanBeReadAgainWithoutLosingBytes(String body) throws Exception {
        MockHttpServletRequest request = request("application/json", body.getBytes(StandardCharsets.UTF_8));
        AtomicBoolean called = new AtomicBoolean();
        filter.doFilter(request, new MockHttpServletResponse(), (parsed, response) -> {
            called.set(true);
            assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), parsed.getInputStream().readAllBytes());
            assertArrayEquals(body.getBytes(StandardCharsets.UTF_8), parsed.getInputStream().readAllBytes());
        });
        assertTrue(called.get());
    }

    @Test
    void enforcesExactByteLimitIncludingChunkedJsonAndForms() throws Exception {
        byte[] atLimit = ("{\"p\":\"" + "x".repeat(NodeBodyParserFilter.LIMIT_BYTES - 8) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        assertEquals(NodeBodyParserFilter.LIMIT_BYTES, atLimit.length);
        AtomicBoolean called = new AtomicBoolean();
        filter.doFilter(request("application/json", atLimit), new MockHttpServletResponse(),
                (req, res) -> called.set(true));
        assertTrue(called.get());
        for (String type : new String[]{"application/json", "application/x-www-form-urlencoded"}) {
            MockHttpServletRequest chunked = new MockHttpServletRequest() {
                @Override public long getContentLengthLong() { return -1; }
                @Override public int getContentLength() { return -1; }
            };
            chunked.setContentType(type);
            chunked.setContent(new byte[NodeBodyParserFilter.LIMIT_BYTES + 1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(chunked, response, (req, res) -> fail("Oversized chunked body reached controller"));
            assertEquals(413, response.getStatus());
            assertEquals("request entity too large", mapper.readTree(response.getContentAsByteArray()).get("message").asText());
        }
    }

    @Test
    void compressedJsonIsInflatedBeforeLimitAndReplay() throws Exception {
        MockHttpServletRequest accepted = request("application/json", gzip("{\"ok\":true}"));
        accepted.addHeader("Content-Encoding", "gzip");
        filter.doFilter(accepted, new MockHttpServletResponse(), (req, res) ->
                assertEquals("{\"ok\":true}", new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));
        MockHttpServletRequest tooLarge = request("application/json",
                gzip("{\"p\":\"" + "x".repeat(NodeBodyParserFilter.LIMIT_BYTES) + "\"}"));
        tooLarge.addHeader("Content-Encoding", "gzip");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(tooLarge, response, (req, res) -> fail("Inflated limit not enforced"));
        assertEquals(413, response.getStatus());
    }

    @Test
    void formsRetainQueryAndRepeatedParametersAfterBoundedRead() throws Exception {
        MockHttpServletRequest request = request("application/x-www-form-urlencoded",
                "name=A+B&tag=one&tag=two&literal=%wrong".getBytes(StandardCharsets.UTF_8));
        request.setParameter("page", "2");
        filter.doFilter(request, new MockHttpServletResponse(), (parsed, response) -> {
            HttpServletRequest form = (HttpServletRequest) parsed;
            assertEquals("2", form.getParameter("page"));
            assertEquals("A B", form.getParameter("name"));
            assertArrayEquals(new String[]{"one", "two"}, form.getParameterValues("tag"));
            assertEquals("%wrong", form.getParameter("literal"));
        });
        assertEquals(413, reject("application/x-www-form-urlencoded",
                ("a=1&".repeat(1000) + "a=1").getBytes(StandardCharsets.UTF_8)).getStatus());
    }

    @Test
    void multipartAndOtherMediaTypesAreNotConsumed() throws Exception {
        MockHttpServletRequest request = request("multipart/form-data; boundary=example",
                new byte[NodeBodyParserFilter.LIMIT_BYTES + 1]);
        filter.doFilter(request, new MockHttpServletResponse(), (parsed, response) -> assertSame(request, parsed));
        MockHttpServletRequest text = request("application/jsonp", "not-json".getBytes(StandardCharsets.UTF_8));
        filter.doFilter(text, new MockHttpServletResponse(), (parsed, response) -> assertSame(text, parsed));
        assertEquals(415, reject("application/json; charset=ISO-8859-1", new byte[0]).getStatus());
    }

    private MockHttpServletResponse reject(String type, byte[] body) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request(type, body), response, (req, res) -> fail("Invalid body reached controller"));
        return response;
    }

    private MockHttpServletRequest request(String type, byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v2/test");
        request.setContentType(type);
        request.setContent(body);
        return request;
    }

    private byte[] gzip(String text) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(buffer)) {
            gzip.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return buffer.toByteArray();
    }
}
