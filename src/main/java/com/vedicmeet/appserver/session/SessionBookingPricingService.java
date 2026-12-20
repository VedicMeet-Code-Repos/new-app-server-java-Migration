package com.vedicmeet.appserver.session;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.util.List;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Pure price/duration port of business-logics.js calculateSessionPriceAndDuration. */
@Service
public class SessionBookingPricingService {

    public record Quote(double basePrice, double price, boolean offerApplied, String bookType,
                        boolean minimumBalanceMissing, double requiredBalance,
                        long maximumTimeSeconds, Document couponSnapshot,
                        SessionOfferStore.Selection selection) {}

    private final SessionOfferStore offers;

    public SessionBookingPricingService(SessionOfferStore offers) {
        this.offers = offers;
    }

    public Quote quote(String requestedMode, Document user, Document consultant,
                       boolean applyOffer, String couponCode) {
        double wallet = number(user.get("wallet"));
        Document consultantPrice = doc(consultant.get("price"));
        double base = number(consultantPrice.get("default"));
        if (base <= 0) throw new IllegalStateException("Consultant price is not configured!");

        SessionOfferStore.Selection selection = applyOffer
                ? offers.select(user, consultant, requestedMode, couponCode) : null;
        if (selection == null) return baseQuote(base, wallet);

        if (selection.kind() == SessionOfferStore.Kind.MANUAL_COUPON) {
            Document coupon = selection.coupon();
            double discount = number(coupon.get("discountPercent"));
            String type = text(coupon.get("pricingType"));
            if (type.isBlank()) type = "PER_MINUTE";
            long duration = whole(coupon.get("duration"));
            double price;
            double required;
            double minimumMinutes = 5;
            long maximum;
            switch (type) {
                case "PER_MINUTE" -> {
                    double discounted = base * (1 - discount / 100.0);
                    // Node parseFloat(number.toFixed(2)): round the binary double, not its display text.
                    price = new BigDecimal(discounted).setScale(2, RoundingMode.HALF_UP).doubleValue();
                    // Node 52abc61: a free (price 0) per-minute coupon without a duration gets 300 s.
                    maximum = duration != 0 ? duration
                            : price > 0 ? (long) Math.floor((wallet / price) * 60) : 300;
                    minimumMinutes = duration != 0 ? duration / 60.0 : 5;
                    required = roundCoins(price * minimumMinutes);
                }
                case "FIXED" -> {
                    price = roundCoins(coupon.get("fixedPrice") == null ? base : number(coupon.get("fixedPrice")));
                    maximum = duration != 0 ? duration : 300;
                    minimumMinutes = maximum / 60.0;
                    required = roundCoins(price);
                }
                case "PERCENT" -> {
                    price = roundCoins(base * (1 - discount / 100.0));
                    maximum = duration != 0 ? duration : 300;
                    minimumMinutes = maximum / 60.0;
                    required = roundCoins(price * minimumMinutes);
                }
                default -> throw new IllegalStateException("Unsupported consultation coupon type");
            }
            boolean missing = wallet < required;
            Document snapshot = new Document("source", "COUPON").append("code", coupon.get("code"))
                    .append("couponId", coupon.get("_id")).append("type", type).append("pricingType", type)
                    .append("price", price).append("duration", maximum)
                    .append("discountWindowSeconds", duration == 0 ? null : duration)
                    .append("discountPercent", discount).append("basePrice", base)
                    .append("influencerId", coupon.get("influencerId"))
                    .append("consultantId", coupon.get("consultantId"))
                    .append("applicableModes", coupon.getOrDefault("applicableModes", List.of()))
                    .append("variantMode", null).append("bookMode", normalizeMode(requestedMode))
                    .append("connectButtonText", coupon.getOrDefault("connectButtonText", ""));
            return new Quote(base, price, true, type, missing, required, maximum, snapshot, selection);
        }

        Document rule = selection.rule();
        Document variant = selection.variant();
        if (!applicable(rule, variant, consultant, requestedMode)) return baseQuote(base, wallet);

        String type = text(variant.get("type"));
        double configuredPrice = number(variant.get("price"));
        long duration = Math.max(0L, whole(variant.get("duration")));
        double price = roundCoins(configuredPrice);
        double required;
        boolean missing;
        long maximum = duration > 0 ? duration : 300;
        switch (type) {
            case "PER_MINUTE" -> {
                double minutes = duration > 0 ? Math.round(duration) / 60.0 : 5;
                required = roundCoins(price * minutes);
            }
            case "FIXED" -> required = roundCoins(price);
            case "PERCENT" -> {
                double minutes = duration > 0 ? Math.round(duration) / 60.0 : 5;
                price = roundCoins(base * (1 - configuredPrice / 100.0));
                required = roundCoins(price * minutes);
            }
            default -> throw new IllegalStateException("Unsupported consultation offer type");
        }
        missing = wallet < required;
        Document snapshot = new Document("source", "OFFER").append("offerId", selection.offerRuleId())
                .append("variantId", selection.variantId()).append("type", type).append("pricingType", type)
                .append("price", price).append("duration", maximum)
                .append("discountWindowSeconds", duration == 0 ? null : duration)
                .append("discountPercent", "PERCENT".equals(type) ? configuredPrice : 0)
                .append("basePrice", base).append("applicableModes", rule.getOrDefault("applicableModes", List.of()))
                .append("variantMode", variant.get("mode")).append("bookMode", normalizeMode(requestedMode))
                .append("connectButtonText", variant.getOrDefault("connectButtonText", ""));
        return new Quote(base, price, true, type, missing, required, maximum,
                snapshot, selection);
    }

    public void consume(Quote quote) {
        if (quote != null && quote.offerApplied() && quote.selection() != null) {
            offers.consume(quote.selection());
        }
    }

    static boolean applicable(Document rule, Document variant, Document consultant,
                              String requestedMode) {
        String mode = normalizeMode(requestedMode);
        List<String> applicableModes = strings(rule.get("applicableModes"));
        if (!applicableModes.isEmpty() && !applicableModes.contains(mode)) return false;

        Document target = doc(rule.get("consultants"));
        if ("SELECTED".equals(text(target.get("type")))) {
            String consultantId = text(consultant.get("_id"));
            if (values(target.get("ids")).stream().noneMatch(id -> consultantId.equals(text(id)))) return false;
        }

        Document status = doc(consultant.get("sessionsStatus"));
        boolean online = bool(status.get("isChatLive")) || bool(status.get("isVoiceLive"));
        String requiredStatus = text(rule.get("consultantStatus"));
        if ("ONLINE".equals(requiredStatus) && !online) return false;
        return !"OFFLINE".equals(requiredStatus) || !online;
    }

    static String normalizeMode(String mode) {
        if ("audio".equalsIgnoreCase(mode) || "call".equalsIgnoreCase(mode)) return "CALL";
        return mode == null ? "" : mode.toUpperCase(Locale.ROOT);
    }

    /** Node pricing.service buildBasePricing: gate is wallet >= round(base * 5). */
    private static Quote baseQuote(double base, double wallet) {
        double required = roundCoins(base * 5);
        long maximum = base > 0 ? (long) Math.floor((wallet / base) * 60) : 0;
        return new Quote(base, base, false, null, wallet < required, required, maximum, null, null);
    }

    /** Node roundCoins: Math.round(x * 100) / 100. */
    static double roundCoins(double value) { return Math.round(value * 100) / 100.0; }

    private static List<?> values(Object value) { return value instanceof List<?> list ? list : List.of(); }
    private static List<String> strings(Object value) {
        return values(value).stream().map(SessionBookingPricingService::text).toList();
    }
    private static Document doc(Object value) { return value instanceof Document d ? d : new Document(); }
    private static String text(Object value) { return value == null ? "" : String.valueOf(value); }
    private static boolean bool(Object value) { return Boolean.TRUE.equals(value); }
    private static long whole(Object value) {
        if (value instanceof Number n) return n.longValue();
        try { return Long.parseLong(text(value)); } catch (NumberFormatException ignored) { return 0; }
    }
    private static double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(text(value)); } catch (NumberFormatException ignored) { return 0; }
    }
}
