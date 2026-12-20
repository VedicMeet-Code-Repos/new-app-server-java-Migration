package com.vedicmeet.appserver.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.skyscreamer.jsonassert.JSONAssert;

import java.io.InputStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BookingPricingNodeProductionParityTest {
    @TestFactory
    Stream<DynamicTest> purePriceBuildersMatchNodeProduction() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root;
        try (InputStream input = getClass().getResourceAsStream("/pricing-node-554e0d9.json")) {
            assertNotNull(input);
            root = mapper.readTree(input);
        }
        // 221 fixtures replayed from the 735a12d oracle (re-run against 554e0d9) + 13 rounding/free-coupon additions.
        assertEquals(234, root.path("fixtures").size());
        return StreamSupport.stream(root.path("fixtures").spliterator(), false).map(fixture ->
                DynamicTest.dynamicTest(fixture.path("name").asText(), () -> {
                    JsonNode input = fixture.path("input");
                    SessionOfferStore offers = mock(SessionOfferStore.class);
                    String kind = fixture.path("kind").asText();
                    SessionOfferStore.Selection selection = null;
                    if (kind.equals("COUPON")) {
                        selection = new SessionOfferStore.Selection(SessionOfferStore.Kind.MANUAL_COUPON,
                                "fake-user", "fake-state", null, null,
                                Document.parse(input.path("coupon").toString()), null, null);
                    } else if (kind.equals("OFFER")) {
                        selection = new SessionOfferStore.Selection(SessionOfferStore.Kind.SYSTEM_OFFER,
                                "fake-user", "fake-state", "fake-rule", "fake-variant", null,
                                Document.parse(input.path("rule").toString()), Document.parse(input.path("variant").toString()));
                    }
                    when(offers.select(any(), any(), anyString(), any())).thenReturn(selection);
                    var actual = new SessionBookingPricingService(offers).quote(input.path("mode").asText(),
                            Document.parse(input.path("user").toString()),
                            Document.parse(input.path("consultant").toString()), true, null);
                    JsonNode expected = fixture.path("expected");
                    assertAll(
                            () -> assertEquals(expected.path("basePrice").asDouble(), actual.basePrice(), 0.000001),
                            () -> assertEquals(expected.path("offerPrice").asDouble(), actual.price(), 0.000001),
                            () -> assertEquals(expected.path("isOfferApplied").asBoolean(), actual.offerApplied()),
                            () -> assertEquals(!expected.path("isMinimumBalance").asBoolean(), actual.minimumBalanceMissing()),
                            () -> assertEquals(expected.path("requiredBalance").asDouble(), actual.requiredBalance(), 0.000001),
                            () -> assertEquals(expected.path("_maxTimeInSeconds").asLong(), actual.maximumTimeSeconds()));
                    if (expected.path("_couponSnap").isNull()) assertNull(actual.couponSnapshot());
                    else JSONAssert.assertEquals(expected.path("_couponSnap").toString(),
                            mapper.writeValueAsString(actual.couponSnapshot()), true);
                    verify(offers, never()).consume(any());
                }));
    }
}
