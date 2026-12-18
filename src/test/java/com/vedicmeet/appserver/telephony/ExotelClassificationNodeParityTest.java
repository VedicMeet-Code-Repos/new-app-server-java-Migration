package com.vedicmeet.appserver.telephony;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class ExotelClassificationNodeParityTest {
    static Stream<Map<String, Object>> cases() throws Exception {
        try (var source = ExotelClassificationNodeParityTest.class.getResourceAsStream("/exotel-node-735a12d.json")) {
            assertNotNull(source);
            Map<String, Object> root = new ObjectMapper().readValue(source, new TypeReference<>() {});
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", root.get("sourceCommit"));
            return ((List<Map<String, Object>>) root.get("cases")).stream();
        }
    }
    @ParameterizedTest @MethodSource("cases")
    void classifierMatchesExecutedProductionNode(Map<String, Object> fixture) {
        assertEquals(fixture.get("expected"), ExotelDirectWebhookService.classify((Map<String, Object>) fixture.get("payload")));
    }

    // ---- Node 9711863 (webhook.js): JSON Legs and consultant_answered while the user leg rings ----
    @org.junit.jupiter.api.Test void consultantAnsweredAlsoFiresWhileUserLegRingsOrQueues() {
        for (String user : new String[]{"", "ringing", "queued"}) {
            assertEquals("consultant_answered", ExotelDirectWebhookService.classify(Map.of("EventType", "answered",
                    "Legs[0][Status]", "in-progress", "Legs[1][Status]", user)), "user leg '" + user + "'");
        }
        assertEquals("user_answered", ExotelDirectWebhookService.classify(Map.of("EventType", "answered",
                "Legs[0][Status]", "in-progress", "Legs[1][Status]", "in-progress")));
    }

    @org.junit.jupiter.api.Test void jsonLegsArrayIsClassifiedLikeFlatKeys() {
        assertEquals("user_answered", ExotelDirectWebhookService.classify(Map.of("EventType", "answered",
                "Legs", List.of(Map.of("Status", "in-progress"), Map.of("Status", "in-progress")))));
        assertEquals("consultant_answered", ExotelDirectWebhookService.classify(Map.of("EventType", "answered",
                "Legs", List.of(Map.of("Status", "in-progress"), Map.of("Status", "ringing")))));
        assertEquals("user_missed", ExotelDirectWebhookService.classify(Map.of("EventType", "terminal",
                "Legs", List.of(Map.of("Status", "completed")))));
    }

    @org.junit.jupiter.api.Test void jsonLegsObjectKeyedByIndexAndLowerCaseFieldsAreAccepted() {
        assertEquals("consultant_declined", ExotelDirectWebhookService.classify(Map.of("EventType", "terminal",
                "Legs", Map.of("0", Map.of("status", "busy")))));
        assertEquals("user_declined", ExotelDirectWebhookService.classify(Map.of("EventType", "terminal",
                "Legs", Map.of("0", Map.of("Status", "completed"), "1", Map.of("Status", "busy")))));
    }

    @org.junit.jupiter.api.Test void flatKeysStillWinWhenLegsHasNoValueForTheIndex() {
        assertEquals("consultant_declined", ExotelDirectWebhookService.classify(Map.of("EventType", "terminal",
                "Legs", List.of(), "Legs[0][Status]", "busy")));
        assertNull(ExotelDirectWebhookService.legValue(Map.of(), 0, "Status"));
        assertEquals("12", ExotelDirectWebhookService.legValue(Map.of("Legs", List.of(Map.of("OnCallDuration", "12"))), 0, "OnCallDuration"));
    }

    @org.junit.jupiter.api.Test void exotelLegTimeoutIsRingTimeoutPlusFifteenGrace() {
        assertEquals(45, ExotelLegTimeout.seconds(30));
        assertEquals(45, ExotelLegTimeout.seconds(0));
        assertEquals(45, ExotelLegTimeout.seconds(-5));
        assertEquals(55, ExotelLegTimeout.seconds(40));
    }
}
