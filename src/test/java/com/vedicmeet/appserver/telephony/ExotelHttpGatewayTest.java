package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ExotelHttpGatewayTest {
    private static final String TOKEN = "test-only-callback-token-0123456789012345";
    private HttpServer server;
    private Map<String, String> lastForm;
    private String lastPath, lastAuthorization, lastType;
    private final AtomicInteger requests = new AtomicInteger();
    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void disabledTransportDoesNotMakeARequest() {
        var gateway = new ExotelHttpGateway(new ExotelHttpGateway.Settings(false, "http://127.0.0.1:1", "fake-account",
                "fake-key", "fake-token", "fake-caller", true, "trans", 30, "http://127.0.0.1/callback", TOKEN),
                new ObjectMapper(), HttpClient.newHttpClient());
        assertEquals("EXOTEL_ISSUE", assertThrows(ExotelGateway.SubmissionFailure.class,
                () -> gateway.connect(input(120))).getMessage());
    }
    @Test void exactNodeProviderFormAndCallbackCorrelationAreSent() throws Exception {
        start(200, "{\"Call\":{\"Sid\":\"sid-test\"}}");
        assertEquals("sid-test", gateway(TOKEN).connect(input(120)).sid());
        assertEquals("/v1/Accounts/fake-account/Calls/connect.json", lastPath);
        assertEquals("Basic ZmFrZS1rZXk6ZmFrZS10b2tlbg==", lastAuthorization);
        assertEquals("application/x-www-form-urlencoded", lastType);
        assertEquals("09000000001", lastForm.get("From"));
        assertEquals("09000000002", lastForm.get("To"));
        assertEquals("120", lastForm.get("TimeLimit"));
        assertEquals("30", lastForm.get("TimeOut"));
        assertEquals("direct_call:test-record", lastForm.get("CustomField"));
        assertEquals("answered", lastForm.get("StatusCallbackEvents[0]"));
        assertEquals("terminal", lastForm.get("StatusCallbackEvents[1]"));
        assertEquals("ringing", lastForm.get("StatusCallbackEvents[2]"));
        assertEquals("http://127.0.0.1/callback?source=java&token=" + TOKEN, lastForm.get("StatusCallback"));
        assertEquals(1, requests.get());
    }
    @ParameterizedTest @ValueSource(strings = {"{\"Call\":{\"Sid\":\"sid-test\"}}", "{\"Sid\":\"sid-test\"}", "{\"sid\":\"sid-test\"}"})
    void allNodeSidResponseShapesAreSupported(String json) throws Exception {
        start(200, json); assertEquals("sid-test", gateway(TOKEN).connect(input(99999)).sid());
        assertEquals("14400", lastForm.get("TimeLimit"));
    }
    @Test void absentSidKeepsNodeUndefinedContractWithoutInventingAnId() throws Exception {
        start(200, "{}"); assertNull(gateway(TOKEN).connect(input(120)).sid());
    }
    @Test void callbackWithoutStrongTokenFailsBeforeProviderSubmission() throws Exception {
        start(200, "{}");
        assertThrows(ExotelGateway.SubmissionFailure.class, () -> gateway("").connect(input(120)));
        assertEquals(0, requests.get());
    }
    @Test void httpClientErrorIsDefiniteRejectionAndProviderBodyIsNotLeaked() throws Exception {
        start(400, "private-provider-body");
        var failure = assertThrows(ExotelGateway.SubmissionFailure.class, () -> gateway(TOKEN).connect(input(120)));
        assertFalse(failure.outcomeUnknown()); assertEquals("Exotel returned HTTP 400", failure.getMessage());
        assertEquals(1, requests.get());
    }
    @Test void providerServerErrorIsUncertainAndIsNeverRetried() throws Exception {
        start(503, "private-provider-body");
        var failure = assertThrows(ExotelGateway.SubmissionFailure.class, () -> gateway(TOKEN).connect(input(120)));
        assertTrue(failure.outcomeUnknown()); assertFalse(failure.getMessage().contains("private"));
        assertEquals(1, requests.get());
    }
    @Test void invalidSuccessfulJsonIsUnknownOutcomeNotASafeRetry() throws Exception {
        start(200, "not-json");
        assertTrue(assertThrows(ExotelGateway.SubmissionFailure.class, () -> gateway(TOKEN).connect(input(120))).outcomeUnknown());
        assertEquals(1, requests.get());
    }
    @ParameterizedTest @CsvSource({"9000000001,09000000001", "+919000000001,09000000001", "09000000001,09000000001",
            "001919000000001,09000000001", "' 90000-00001 ',09000000001", "123,", "letters,", "0,"})
    void phoneNormalizationRetainsNodeBehavior(String input, String expected) {
        assertEquals(expected, ExotelGateway.normalizeIndianPhone(input, "91"));
    }
    private ExotelGateway.Connect input(double seconds) { return new ExotelGateway.Connect("09000000001", "09000000002", seconds, "direct_call:test-record"); }
    private ExotelHttpGateway gateway(String token) {
        return new ExotelHttpGateway(new ExotelHttpGateway.Settings(true, "http://127.0.0.1:" + server.getAddress().getPort(),
                "fake-account", "fake-key", "fake-token", "fake-caller", true, "trans", 30,
                "http://127.0.0.1/callback?source=java", token), new ObjectMapper(), HttpClient.newHttpClient());
    }
    private void start(int code, String body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet(); lastPath = exchange.getRequestURI().getPath();
            lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization"); lastType = exchange.getRequestHeaders().getFirst("Content-Type");
            String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastForm = Arrays.stream(form.split("&")).map(part -> part.split("=", 2)).collect(Collectors.toMap(
                    part -> URLDecoder.decode(part[0], StandardCharsets.UTF_8), part -> URLDecoder.decode(part[1], StandardCharsets.UTF_8)));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(code, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start();
    }
}
