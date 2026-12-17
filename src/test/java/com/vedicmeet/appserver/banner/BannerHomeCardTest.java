package com.vedicmeet.appserver.banner;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Node banner.js 921-948: the per-card touch-ups on the Home consultant strip. */
class BannerHomeCardTest {

    private static Map<String, Object> offer(boolean status, Object discountPrice) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.put("discountPrice", discountPrice);
        return out;
    }

    @Test
    void noOfferKeepsBasePriceFromPriceDefault() {
        Document card = new Document("price", new Document("default", 12)).append("name", "Asha")
                .append("accountName", "").append("profileImage", "consultants/a.jpg")
                .append("sessionsStatus", new Document("isChatLive", true).append("isVoiceLive", false));
        Object base = BannerService.basePrice(card.get("price"));

        BannerService.decoratePopularConsultant(card, base, offer(false, 12));

        assertEquals(12, card.get("discountPrice"));
        assertEquals(BannerService.PROFILE_IMAGE_BASE + "consultants/a.jpg", card.get("profileImage"));
        assertEquals("Asha", card.get("name"));
        assertEquals(true, card.get("isChatLive"));
        assertEquals(false, card.get("isCallLive"));
        // consultantList's own fields stay for the card (live dot colour reads sessionsStatus)
        assertTrue(card.containsKey("sessionsStatus"));
    }

    @Test
    void offerPriceWinsAndWholeNumbersPrintLikeNode() {
        Document card = new Document("price", 20).append("accountName", "Pandit R").append("name", "Ravi");

        BannerService.decoratePopularConsultant(card, BannerService.basePrice(20), offer(true, 18.0));

        assertEquals(18L, card.get("discountPrice"));
        assertEquals("Pandit R", card.get("name"));
        assertEquals("", card.get("profileImage"));
        assertEquals(false, card.get("isChatLive"));
        assertEquals(false, card.get("isCallLive"));
    }

    @Test
    void fractionalOfferPriceIsKept() {
        Document card = new Document();
        BannerService.decoratePopularConsultant(card, 15, offer(true, 13.5));
        assertEquals(13.5, card.get("discountPrice"));
    }

    @Test
    void absoluteImageUrlIsNotPrefixed() {
        Document card = new Document("profileImage", "https://cdn.example/x.png");
        BannerService.decoratePopularConsultant(card, 0, null);
        assertEquals("https://cdn.example/x.png", card.get("profileImage"));
        assertEquals(0, card.get("discountPrice"));
        assertEquals("", card.get("name"));
    }

    @Test
    void basePriceFollowsNodeRules() {
        assertEquals(0, BannerService.basePrice(null));
        assertEquals(0, BannerService.basePrice(new Document("default", null)));
        assertEquals(0, BannerService.basePrice(Arrays.asList(1, 2)));
        assertEquals(25, BannerService.basePrice(new Document("default", 25)));
        assertEquals("30", BannerService.basePrice("30"));
    }

    @Test
    void numberCoercesLikeJs() {
        assertEquals(30.0, BannerService.number("30"));
        assertEquals(7, BannerService.number(7));
        assertNull(BannerService.number("abc"));
        assertNull(BannerService.number(new Document()));
    }

    @Test
    void truthinessMatchesJs() {
        assertFalse(BannerService.truthy(null));
        assertFalse(BannerService.truthy(""));
        assertFalse(BannerService.truthy(0));
        assertFalse(BannerService.truthy(Double.NaN));
        assertFalse(BannerService.truthy(false));
        assertTrue(BannerService.truthy("x"));
        assertTrue(BannerService.truthy(1));
        assertTrue(BannerService.truthy(Collections.emptyList()));
        assertTrue(BannerService.truthy(new Document()));
    }

    @Test
    void lastDeviceTokenMatchesNodeIndexing() {
        assertEquals("b", BannerService.lastDeviceToken(Arrays.asList("a", "b")));
        assertNull(BannerService.lastDeviceToken(Collections.emptyList()));
        assertEquals("c", BannerService.lastDeviceToken("abc"));
        assertNull(BannerService.lastDeviceToken(""));
        assertNull(BannerService.lastDeviceToken(null));
    }
}
