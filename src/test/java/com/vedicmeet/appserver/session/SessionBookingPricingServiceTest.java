package com.vedicmeet.appserver.session;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SessionBookingPricingServiceTest {

    @Test
    void basePrice_requiresFiveMinutesAndCapsTimeByWallet() {
        FakeOffers offers = new FakeOffers();
        var quote = new SessionBookingPricingService(offers).quote("chat",
                user(100), consultant(10), false, null);

        assertEquals(10, quote.basePrice());
        assertEquals(50, quote.requiredBalance());
        assertEquals(600, quote.maximumTimeSeconds());
        assertFalse(quote.minimumBalanceMissing());
        assertFalse(quote.offerApplied());
    }

    @Test
    void manualCouponDiscountsPerMinuteAndBuildsNodeSnapshot() {
        FakeOffers offers = new FakeOffers();
        Document coupon = new Document("_id", new ObjectId()).append("code", "SAVE20")
                .append("discountPercent", 20);
        offers.selected = new SessionOfferStore.Selection(SessionOfferStore.Kind.MANUAL_COUPON,
                new ObjectId(), new ObjectId(), null, null, coupon, null, null);

        var quote = new SessionBookingPricingService(offers).quote("chat",
                user(100), consultant(10), true, "SAVE20");

        assertEquals(8, quote.price());
        assertEquals(40, quote.requiredBalance());
        assertEquals(750, quote.maximumTimeSeconds()); // floor(100 / 8 * 60), not floor(minutes) * 60.
        assertEquals("PER_MINUTE", quote.couponSnapshot().getString("type"));
    }

    @Test
    void fixedOfferUsesOneFixedWalletCharge() {
        FakeOffers offers = new FakeOffers();
        offers.selected = systemOffer("FIXED", 49, 300, List.of("CHAT"));
        var quote = new SessionBookingPricingService(offers).quote("chat",
                user(50), consultant(10), true, null);
        assertEquals(49, quote.requiredBalance());
        assertEquals(300, quote.maximumTimeSeconds());
        assertFalse(quote.minimumBalanceMissing());
    }

    @Test
    void percentOfferUsesDiscountedPerMinutePrice() {
        FakeOffers offers = new FakeOffers();
        offers.selected = systemOffer("PERCENT", 50, 300, List.of("CALL"));
        var quote = new SessionBookingPricingService(offers).quote("audio",
                user(25), consultant(10), true, null);
        assertEquals(5, quote.price());
        assertEquals(25, quote.requiredBalance());
        assertFalse(quote.minimumBalanceMissing());
    }

    @Test
    void inapplicableOfferFallsBackWithoutConsumingIt() {
        FakeOffers offers = new FakeOffers();
        offers.selected = systemOffer("FIXED", 1, 300, List.of("CALL"));
        SessionBookingPricingService service = new SessionBookingPricingService(offers);
        var quote = service.quote("chat", user(100), consultant(10), true, null);
        service.consume(quote);
        assertFalse(quote.offerApplied());
        assertEquals(10, quote.price());
        assertNull(offers.consumed);
    }

    @Test
    void freePerMinuteCouponWithoutDurationGetsThreeHundredSeconds() {
        FakeOffers offers = new FakeOffers();
        Document coupon = new Document("_id", new ObjectId()).append("code", "FREE").append("discountPercent", 100);
        offers.selected = new SessionOfferStore.Selection(SessionOfferStore.Kind.MANUAL_COUPON,
                new ObjectId(), new ObjectId(), null, null, coupon, null, null);
        var quote = new SessionBookingPricingService(offers).quote("chat", user(0), consultant(10), true, "FREE");
        assertEquals(0, quote.price());
        assertEquals(300, quote.maximumTimeSeconds());
        assertEquals(0, quote.requiredBalance());
        assertFalse(quote.minimumBalanceMissing());
    }

    @Test
    void walletIsComparedToTheRoundedRequiredBalance() {
        FakeOffers offers = new FakeOffers();
        var service = new SessionBookingPricingService(offers);
        assertTrue(service.quote("chat", user(16.66), consultant(3.333), false, null).minimumBalanceMissing());
        var enough = service.quote("chat", user(16.67), consultant(3.333), false, null);
        assertFalse(enough.minimumBalanceMissing(), "round(3.333 * 5) = 16.67 (Node roundCoins)");
        assertEquals(16.67, enough.requiredBalance());
    }

    @Test
    void roundCoinsMatchesNodeMathRound() {
        assertEquals(16.67, SessionBookingPricingService.roundCoins(16.665));
        assertEquals(0.0, SessionBookingPricingService.roundCoins(0.004));
        assertEquals(12.35, SessionBookingPricingService.roundCoins(12.345));
    }

    @Test
    void variantsOfAnotherModeAreNotBookable() {
        assertTrue(MongoSessionOfferStore.variantMatchesMode(new Document("mode", "CHAT"), "chat"));
        assertTrue(MongoSessionOfferStore.variantMatchesMode(new Document("mode", "CALL"), "audio"));
        assertTrue(MongoSessionOfferStore.variantMatchesMode(new Document(), "video"), "a mode-less variant fits any mode");
        assertFalse(MongoSessionOfferStore.variantMatchesMode(new Document("mode", "CALL"), "chat"),
                "Node 52abc61 no longer falls back to the first active variant");
    }

    private SessionOfferStore.Selection systemOffer(String type, double price, long seconds,
                                                     List<String> modes) {
        ObjectId ruleId = new ObjectId();
        ObjectId variantId = new ObjectId();
        return new SessionOfferStore.Selection(SessionOfferStore.Kind.SYSTEM_OFFER,
                new ObjectId(), null, ruleId, variantId, null,
                new Document("_id", ruleId).append("applicableModes", modes)
                        .append("consultants", new Document("type", "ALL"))
                        .append("consultantStatus", "ALL"),
                new Document("_id", variantId).append("type", type).append("price", price)
                        .append("duration", seconds).append("isActive", true));
    }

    private Document user(double wallet) { return new Document("_id", new ObjectId()).append("wallet", wallet); }
    private Document consultant(double price) {
        return new Document("_id", new ObjectId()).append("price", new Document("default", price))
                .append("sessionsStatus", new Document("isChatLive", true).append("isVoiceLive", true));
    }

    private static class FakeOffers implements SessionOfferStore {
        Selection selected;
        Selection consumed;
        @Override public Selection select(Document user, Document consultant, String mode, String code) { return selected; }
        @Override public void consume(Selection selection) { consumed = selection; }
    }
}
