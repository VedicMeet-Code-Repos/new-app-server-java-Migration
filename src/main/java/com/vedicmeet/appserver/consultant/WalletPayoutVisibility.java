package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.model.UpdateOptions;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Port of Node utils/functions/consultant-wallet-payout-visibility.js (commit 99034c0).
 *
 * <p>An admin chooses one payout period (month + year) whose payout the consultant wallet screen
 * shows. The choice is one seed_masters row keyed {@code for: consultantWalletPayoutVisibility}.
 * The consultant wallet reads it as {@code walletPaymentInfo}. Nothing here moves money.</p>
 */
public final class WalletPayoutVisibility {

    public static final String SETTINGS_KEY = "consultantWalletPayoutVisibility";

    private WalletPayoutVisibility() {}

    /** emptyWalletPayoutInfo() */
    public static Map<String, Object> empty() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("visible", false);
        info.put("hasPayoutData", false);
        info.put("month", null);
        info.put("year", null);
        info.put("period", null);
        info.put("paymentAmount", null);
        info.put("paymentDate", null);
        info.put("chequeUtrNumber", null);
        return info;
    }

    /** JavaScript truthiness for a value read from JSON or Mongo. */
    static boolean jsTruthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.doubleValue() != 0 && !Double.isNaN(n.doubleValue());
        return !String.valueOf(v).isEmpty();
    }

    /** normalizeVisibility(data) */
    @SuppressWarnings("unchecked")
    static Map<String, Object> normalize(Map<String, Object> data) {
        Map<String, Object> d = data == null ? Map.of() : data;
        boolean showOnWallet = jsTruthy(d.get("showOnWallet"));
        String month = jsTruthy(d.get("month")) ? String.valueOf(d.get("month")).trim() : null;
        Object yearRaw = d.get("year");
        String year = yearRaw != null && !String.valueOf(yearRaw).trim().isEmpty()
                ? String.valueOf(yearRaw).trim() : null;
        String period;
        if (jsTruthy(d.get("period"))) {
            period = String.valueOf(d.get("period")).trim();
        } else {
            List<String> parts = new ArrayList<>();
            if (month != null && !month.isEmpty()) parts.add(month);
            if (year != null && !year.isEmpty()) parts.add(year);
            period = String.join(" ", parts);
        }
        boolean hasPeriod = !period.isEmpty();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("showOnWallet", showOnWallet && hasPeriod);
        out.put("month", showOnWallet ? month : null);
        out.put("year", showOnWallet ? year : null);
        out.put("period", showOnWallet ? (hasPeriod ? period : null) : null);
        return out;
    }

    /** getWalletPayoutVisibility() */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> get(MongoTemplate mongo) {
        Document doc = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", SETTINGS_KEY)).first();
        Object data = doc == null ? null : doc.get("data");
        return normalize(data instanceof Map ? (Map<String, Object>) data : Map.of());
    }

    /** setWalletPayoutVisibility({month, year, showOnWallet}) */
    public static Map<String, Object> set(MongoTemplate mongo, Map<String, Object> input) {
        Map<String, Object> in = input == null ? Map.of() : input;
        String monthName = jsTruthy(in.get("month")) ? String.valueOf(in.get("month")).trim() : "";
        String yearValue = in.get("year") != null ? String.valueOf(in.get("year")).trim() : "";
        boolean turningOn = jsTruthy(in.get("showOnWallet"));
        if (turningOn && (monthName.isEmpty() || yearValue.isEmpty())) {
            throw new IllegalArgumentException("MONTH_AND_YEAR_REQUIRED");
        }

        Map<String, Object> current = get(mongo);
        String period = (monthName + " " + yearValue).replaceAll("\\s+", " ").trim();
        Object currentPeriod = current.get("period");
        boolean isSameMonth = currentPeriod != null && !String.valueOf(currentPeriod).isEmpty()
                && String.valueOf(currentPeriod).toLowerCase(Locale.ROOT).equals(period.toLowerCase(Locale.ROOT));

        Map<String, Object> next;
        if (turningOn) {
            next = new LinkedHashMap<>();
            next.put("showOnWallet", true);
            next.put("month", monthName);
            next.put("year", yearValue);
            next.put("period", period);
        } else if (isSameMonth || !Boolean.TRUE.equals(current.get("showOnWallet"))) {
            next = new LinkedHashMap<>();
            next.put("showOnWallet", false);
            next.put("month", null);
            next.put("year", null);
            next.put("period", null);
        } else {
            next = current;
        }

        mongo.getCollection(Collections.SEED_MASTERS).updateOne(
                new Document("for", SETTINGS_KEY),
                new Document("$set", new Document("for", SETTINGS_KEY).append("data", new Document(next))),
                new UpdateOptions().upsert(true));
        return normalize(next);
    }

    private static Document periodMatch(String field, String periodLabel) {
        return new Document("$expr", new Document("$eq", Arrays.asList(
                new Document("$toLower", new Document("$trim", new Document("input",
                        new Document("$ifNull", Arrays.asList(field, ""))))),
                periodLabel.trim().toLowerCase(Locale.ROOT))));
    }

    /**
     * getConsultantWalletPayoutInfo(consultantId): what the consultant wallet shows. Any failure
     * returns the empty (hidden) info, as Node does, so the wallet itself never fails because of it.
     */
    public static Map<String, Object> consultantInfo(MongoTemplate mongo, Object consultantId) {
        Map<String, Object> empty = empty();
        try {
            if (consultantId == null) return empty;
            Map<String, Object> visibility = get(mongo);
            Object period = visibility.get("period");
            if (!Boolean.TRUE.equals(visibility.get("showOnWallet")) || period == null) return empty;

            String text = consultantId instanceof ObjectId oid ? oid.toHexString() : String.valueOf(consultantId);
            Map<String, Object> visible = new LinkedHashMap<>(empty);
            visible.put("visible", true);
            visible.put("month", visibility.get("month"));
            visible.put("year", visibility.get("year"));
            visible.put("period", period);
            if (!ObjectId.isValid(text)) return visible;

            Document payout = mongo.getCollection(Collections.CONSULTANT_PAYOUTS)
                    .find(new Document("consultantId", new ObjectId(text)).append("status", true)
                            .append("$or", Arrays.asList(
                                    periodMatch("$monthOfPayOut", String.valueOf(period)),
                                    periodMatch("$period", String.valueOf(period)))))
                    .sort(new Document("payOutDate", -1).append("paymentDate", -1).append("_id", -1))
                    .first();
            if (payout == null) return visible;

            Object raw = payout.get("paidAmount") != null ? payout.get("paidAmount") : payout.get("monthlyPayoutAmount");
            Double amount = null;
            if (raw != null) {
                double n = raw instanceof Number num ? num.doubleValue() : parseJsNumber(String.valueOf(raw));
                if (Double.isFinite(n)) amount = n;
            }
            Object paymentDate = jsTruthy(payout.get("payOutDate")) ? payout.get("payOutDate")
                    : (jsTruthy(payout.get("paymentDate")) ? payout.get("paymentDate") : null);
            String utr = null;
            if (jsTruthy(payout.get("transactionId"))) {
                String t = String.valueOf(payout.get("transactionId")).trim();
                utr = t.isEmpty() ? null : t;
            }

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("visible", true);
            info.put("hasPayoutData", true);
            info.put("month", visibility.get("month"));
            info.put("year", visibility.get("year"));
            info.put("period", period);
            info.put("paymentAmount", amount);
            info.put("paymentDate", paymentDate);
            info.put("chequeUtrNumber", utr);
            return info;
        } catch (RuntimeException failure) {
            return empty;
        }
    }

    private static double parseJsNumber(String text) {
        String t = text.trim();
        if (t.isEmpty()) return 0;
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
