package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;

/** Expected values are executed from immutable Node 735a12d, not rewritten in this test. */
class SettlementNodeProductionParityTest {
    @TestFactory
    Stream<DynamicTest> exactLegacyCalculationsAcrossBoundaries() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root;
        try (InputStream input = getClass().getResourceAsStream("/settlement-node-735a12d.json")) {
            assertNotNull(input, "Run node tools/generate-settlement-fixtures.cjs to regenerate the oracle");
            root = mapper.readTree(input);
        }
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", root.path("sourceCommit").asText());
        assertEquals(693, root.path("fixtures").size(), "Do not silently drop parity cases");
        return StreamSupport.stream(root.path("fixtures").spliterator(), false).map(fixture ->
                DynamicTest.dynamicTest(fixture.path("name").asText(), () -> {
                    var input = mapper.treeToValue(fixture.path("input"), CallTimeoutSettlementService.Input.class);
                    JsonNode expected = fixture.path("expected");
                    var actual = new CallTimeoutSettlementService().compute(input);
                    assertAll(
                            () -> assertEquals(expected.path("baseAmount").asDouble(), actual.baseAmount, 0.000001),
                            () -> assertEquals(expected.path("platformAmount").asDouble(), actual.platformAmount, 0.000001),
                            () -> assertEquals(expected.path("consultantWallet").asDouble(), actual.consultantWallet, 0.000001),
                            () -> assertEquals(expected.path("userWallet").asDouble(), actual.userWallet, 0.000001),
                            () -> assertEquals(expected.path("typeOfSession").asText(), actual.typeOfSession),
                            () -> assertEquals(expected.path("platformFeeRate").asDouble(), actual.platformFeeRate, 0.000001),
                            () -> assertEquals(expected.path("extraDuration").asDouble(), actual.extraDuration, 0.000001),
                            () -> assertEquals(expected.path("extraDurationAmount").asDouble(), actual.extraDurationAmount, 0.000001));
                }));
    }
}
