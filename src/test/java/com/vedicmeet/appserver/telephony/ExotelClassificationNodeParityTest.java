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
}
