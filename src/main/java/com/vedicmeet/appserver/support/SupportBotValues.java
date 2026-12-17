package com.vedicmeet.appserver.support;

import org.bson.Document;
import org.bson.types.ObjectId;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Source display/coercion helpers only. Never use bot display calculations to settle money. */
final class SupportBotValues {
    private SupportBotValues() { }
    static final Document NEWEST = new Document("createdAt", -1);
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }
    static boolean truth(Object value) {
        return value != null && !Boolean.FALSE.equals(value) && !"".equals(value)
                && (!(value instanceof Number n) || n.doubleValue() != 0 && !Double.isNaN(n.doubleValue()));
    }
    static Object or(Object... values) { for (Object value : values) if (truth(value)) return value; return values.length == 0 ? null : values[values.length - 1]; }
    static String text(Object value) {
        if (value == null) return "";
        if (value instanceof Double d && Double.isFinite(d) && d == Math.rint(d)) return String.format(Locale.ROOT, "%.0f", d);
        if (value instanceof Map<?, ?>) return "[object Object]";
        return String.valueOf(value);
    }
    static String role(String role) { return "cons".equals(role) || "consultant".equals(role) ? "cons" : "user"; }
    static Object at(Object value, String path) {
        for (String part : path.split("\\.")) value = value instanceof Map<?, ?> map ? map.get(part) : null;
        return value;
    }
    static double number(Object value) {
        if (value == null || "".equals(value)) return 0;
        if (value instanceof Boolean b) return b ? 1 : 0;
        try { return Double.parseDouble(String.valueOf(value).trim()); } catch (RuntimeException invalid) { return Double.NaN; }
    }
    static String fixed(Object value) {
        double n = number(value);
        return Double.isFinite(n) ? new BigDecimal(n).setScale(2, RoundingMode.HALF_UP).toPlainString() : String.valueOf(n);
    }
    static double round(double value) { return Math.floor(value + 0.5); }
    static String capital(Object value) { String text = text(value); return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1); }
    static Document owner(String field, Object userId) {
        String value = text(userId);
        return ObjectId.isValid(value) ? new Document("$or", List.of(new Document(field, value), new Document(field, new ObjectId(value))))
                : new Document(field, value);
    }
    static Document id(Object value) { return new Document("_id", new ObjectId(text(value))); }
    static Instant instant(Object value) {
        if (value instanceof Date date) return date.toInstant();
        if (value instanceof Number n) return Instant.ofEpochMilli(n.longValue());
        try { return Instant.parse(text(value)); } catch (RuntimeException invalid) { return null; }
    }
    static String shortDate(Object value) {
        return shortDate(value, Locale.US, ZoneOffset.UTC);
    }
    static String shortDate(Object value, Locale locale, ZoneId zone) {
        Instant date = instant(value); if (date == null) return "";
        String pattern = java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                java.time.format.FormatStyle.SHORT, null, java.time.chrono.IsoChronology.INSTANCE, locale)
                .replaceAll("y+", "uuuu").replaceAll("M+", "M").replaceAll("d+", "d");
        return DateTimeFormatter.ofPattern(pattern, locale).withZone(zone).format(date);
    }
    static String indiaDate(Object value) {
        return indiaDate(value, ZoneOffset.UTC);
    }
    static String indiaDate(Object value, ZoneId zone) {
        Instant date = instant(value); if (date == null) return "Invalid Date";
        String formatted = DateTimeFormatter.ofPattern("d MMM uuuu, hh:mm a", Locale.forLanguageTag("en-IN"))
                .withZone(zone).format(date);
        return formatted.replace(" Sep ", " Sept ").replace("AM", "am").replace("PM", "pm");
    }
    static String duration(Document row) {
        Object raw = at(row, "onCompletion.callDurationInSeconds");
        if (raw == null) raw = at(row, "onCompletion.duration");
        double seconds = number(raw);
        if (!(seconds > 0)) {
            Instant from = instant(at(row, "timeLap.startTime")), to = instant(at(row, "timeLap.endTime"));
            seconds = from == null || to == null ? 0 : Math.max(0, Math.floor((to.toEpochMilli() - from.toEpochMilli()) / 1000.0));
        }
        return text(Math.floor(seconds / 60)) + "m " + text(Math.floor(seconds % 60)) + "s";
    }
    static String charged(Document row) {
        Object amount = at(row, "onCompletion.amountToDeduct");
        if (amount == null) amount = at(row, "onCompletion.baseAmount");
        return amount == null ? "0.00" : fixed(amount);
    }
    static boolean audio(Document row, boolean broad) {
        String courier = text(at(row, "session_info.callModeCourier")).trim().toLowerCase(Locale.ROOT);
        String mode = text(at(row, "session_info.mode")).trim().toLowerCase(Locale.ROOT);
        return "exotel".equals(courier) || "audio".equals(mode) || broad
                && ("livekit".equals(courier) || "call".equals(mode) || "voice".equals(mode));
    }
}
