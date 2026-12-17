package com.vedicmeet.appserver.admin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/** Preserve JS binary-double toFixed at EACH step; not decimal-display HALF_UP. */
final class PayoutMath {
    static String payable(Object available, Map<String, Object> payment) {
        Object pg = payment == null ? null : payment.get("PG"), tds = payment == null ? null : payment.get("TDS");
        double balance = number(available);
        double gateway = Double.parseDouble(fixed(balance * number(truthy(pg) ? pg : 2.5) / 100d));
        double subtotal = balance - gateway;
        double tax = Double.parseDouble(fixed(subtotal * number(truthy(tds) ? tds : 10) / 100d));
        return fixed(subtotal - tax);
    }
    static String fixed(double value) {
        if (!Double.isFinite(value)) return Double.isNaN(value) ? "NaN" : value > 0 ? "Infinity" : "-Infinity";
        if (Math.abs(value) >= 1e21) return Double.toString(value).replace("E", "e+").replace("e+-", "e-").replace(".0e", "e");
        BigDecimal rounded = new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
        return (value < 0 && rounded.signum() == 0 ? "-" : "") + rounded.toPlainString();
    }
    static double number(Object value) {
        if (value == null) return 0;
        if (value instanceof Number number) return number.doubleValue();
        if (value instanceof Boolean bool) return bool ? 1 : 0;
        if (value instanceof List<?> list) return list.isEmpty() ? 0 : list.size() == 1 ? number(list.get(0) == null ? "" : list.get(0)) : Double.NaN;
        String text = value.toString().trim();
        if (text.isEmpty()) return 0;
        try { return Double.parseDouble(text); } catch (NumberFormatException invalid) { return Double.NaN; }
    }
    static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean bool) return bool;
        if (value instanceof Number number) return number.doubleValue() != 0 && !Double.isNaN(number.doubleValue());
        return !(value instanceof String text) || !text.isEmpty();
    }
}
