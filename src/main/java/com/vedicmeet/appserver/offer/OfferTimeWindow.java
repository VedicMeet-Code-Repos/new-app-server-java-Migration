package com.vedicmeet.appserver.offer;

import org.bson.Document;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

public final class OfferTimeWindow {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private OfferTimeWindow() {}

    public static boolean isWithin(Document timeWindow, Date date) {
        if (!truthy(timeWindow.get("enabled"))) return true;
        Integer start = parseMinutes(timeWindow.get("start"));
        Integer end = parseMinutes(timeWindow.get("end"));
        if (start == null || end == null || start.equals(end)) return true;

        LocalTime local = date.toInstant().atZone(INDIA).toLocalTime();
        int now = local.getHour() * 60 + local.getMinute();
        return start < end ? now >= start && now < end : now >= start || now < end;
    }

    public static boolean ignoresUseLimit(Document rule) {
        return rule != null && Boolean.TRUE.equals(doc(rule.get("timeWindow")).get("unlimitedUses"));
    }

    static List<Document> filterRules(List<Document> rules, Date date) {
        return rules.stream().filter(rule -> isWithin(doc(rule.get("timeWindow")), date)).toList();
    }

    private static Integer parseMinutes(Object raw) {
        if (!(raw instanceof String value)) return null;
        String[] parts = value.split(":", -1);
        if (parts.length < 2) return null;
        double hour=OfferSegmentPolicy.number(parts[0]),minute=OfferSegmentPolicy.number(parts[1]);
        if(!Double.isFinite(hour)||!Double.isFinite(minute)||hour!=Math.rint(hour)||minute!=Math.rint(minute)
                ||hour<0||hour>23||minute<0||minute>59)return null;
        return (int)(hour*60+minute);
    }

    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0 && !Double.isNaN(n.doubleValue());
        return !String.valueOf(value).isEmpty();
    }

    private static Document doc(Object value) {
        return value instanceof Document document ? document : new Document();
    }
}
