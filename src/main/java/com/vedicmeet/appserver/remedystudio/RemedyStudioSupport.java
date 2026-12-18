package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;
import org.bson.types.ObjectId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.first;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.number;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.string;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.truthy;

/**
 * Small value helpers mirroring the module-level helpers at the top of Node
 * {@code utils/classes/remedy-studio.js} (round2, toNumber, toDisplayList, mediaUrl, normalizeObjectId).
 */
public final class RemedyStudioSupport {
    private static final Pattern ABSOLUTE_URL = Pattern.compile("^https?://");

    private RemedyStudioSupport() {}

    /** {@code Math.round((Number(v||0)+Number.EPSILON)*100)/100} (JS Math.round rounds half up). */
    public static double round2(Object value) {
        double v = truthy(value) ? number(value) : 0;
        if (!Double.isFinite(v)) v = 0;
        return Math.floor((v + Math.ulp(1.0)) * 100 + 0.5) / 100;
    }

    public static double toNumber(Object value, double fallback) {
        if (value == null || "".equals(value)) return fallback;
        double parsed = number(value);
        return Double.isFinite(parsed) ? parsed : fallback;
    }

    /** {@code Number(x || 0)} with NaN collapsed to 0. */
    public static double num(Object value) {
        return toNumber(truthy(value) ? value : 0, 0);
    }

    /** Whole numbers print as ints so JSON matches JS number serialisation (30 not 30.0). */
    public static Number out(double value) {
        if (Double.isFinite(value) && value == Math.rint(value) && Math.abs(value) < 1e15) return (long) value;
        return value;
    }

    public static String mediaUrl(String base, Object value) {
        if (!truthy(value)) return "";
        String text = string(value);
        return ABSOLUTE_URL.matcher(text).find() ? text : base + text;
    }

    /** normalizeObjectId: the hex string when valid, else null. */
    public static String oidHex(Object value) {
        if (value instanceof ObjectId id) return id.toHexString();
        if (value instanceof Document d && d.get("_id") != null) return oidHex(d.get("_id"));
        if (value instanceof String s && ObjectId.isValid(s)) return s;
        return null;
    }

    public static ObjectId oid(Object value) {
        String hex = oidHex(value);
        return hex == null ? null : new ObjectId(hex);
    }

    public static String str(Object value) {
        return truthy(value) ? string(value) : "";
    }

    public static String trim(Object value) {
        return str(value).strip();
    }

    public static List<String> toDisplayList(Object value, int limit) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object entry : list.subList(0, Math.min(limit, list.size()))) {
                String text;
                if (entry instanceof Map<?, ?> m) {
                    text = str(first(m.get("title"), m.get("name"), ""));
                } else {
                    text = str(entry);
                }
                text = text.strip();
                if (!text.isEmpty()) out.add(text);
            }
        } else if (value instanceof String s) {
            for (String part : s.split(",", -1)) {
                String t = part.strip();
                if (!t.isEmpty()) out.add(t);
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    public static String istDayKey(Date date) {
        return Instant.ofEpochMilli(date.getTime() + 330L * 60 * 1000).toString().substring(0, 10);
    }

    /** Dotted-path read over nested Documents/Maps; null when any segment is missing. */
    public static Object path(Object root, String dotted) {
        Object current = root;
        for (String key : dotted.split("\\.")) {
            if (current instanceof Map<?, ?> map) current = map.get(key);
            else return null;
            if (current == null) return null;
        }
        return current;
    }

    public static List<Document> docs(Object value) {
        List<Document> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Document d) out.add(d);
                else if (o instanceof Map<?, ?> m) out.add(new Document(castMap(m)));
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    public static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> m ? castMap(m) : new LinkedHashMap<>();
    }

    public static List<Object> list(Object value) {
        return value instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
    }

    public static Document applicableDays(Object value) {
        Map<String, Object> m = map(value);
        return new Document("minDays", m.get("minDays") == null ? 0 : m.get("minDays"))
                .append("maxDays", m.get("maxDays") == null ? 0 : m.get("maxDays"))
                .append("label", m.get("label") == null ? "" : m.get("label"));
    }

    public static Document zeroDays() {
        return new Document("minDays", 0).append("maxDays", 0).append("label", "");
    }

    /** JS {@code a || b}. */
    public static Object first2(Object a, Object b) {
        return truthy(a) ? a : b;
    }

    public static List<Object> stringList(Object value) {
        List<Object> out = new ArrayList<>();
        if (value instanceof List<?> l) for (Object o : l) out.add(o);
        return out;
    }
}
