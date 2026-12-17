package com.vedicmeet.appserver.admin;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/** getWalletDateRangeExclusiveIst; the Node export nevertheless uses $lte for its end. */
final class PayoutDateRanges {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Map<String, Integer> MONTHS = Map.ofEntries(Map.entry("jan",1),Map.entry("feb",2),Map.entry("mar",3),
            Map.entry("apr",4),Map.entry("may",5),Map.entry("jun",6),Map.entry("jul",7),Map.entry("aug",8),
            Map.entry("sep",9),Map.entry("sept",9),Map.entry("oct",10),Map.entry("nov",11),Map.entry("dec",12));
    record Range(Date startDate, Date endDate) { }
    static Range calculate(String filter, String from, String to, Instant instant) {
        String normalized = (filter == null || filter.isEmpty() ? "today" : filter).trim().toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", "");
        LocalDate today = instant.atZone(IST).toLocalDate(), start = today, end = today.plusDays(1);
        switch (normalized) {
            case "yesterday" -> { start = today.minusDays(1); end = today; }
            case "week", "weekly" -> { start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); end = start.plusWeeks(1); }
            case "currentmonth", "thismonth", "month", "monthly" -> { start = today.withDayOfMonth(1); end = start.plusMonths(1); }
            case "lastmonth", "last3months", "last6months" -> {
                end = today.withDayOfMonth(1); start = end.minusMonths(normalized.equals("lastmonth") ? 1 : normalized.equals("last3months") ? 3 : 6);
            }
            case "lastyear" -> { end = LocalDate.of(today.getYear(),1,1); start = end.minusYears(1); }
            case "custom" -> {
                try {
                    if (from == null || to == null || !from.trim().matches("\\d{4}-\\d{2}-\\d{2}") || !to.trim().matches("\\d{4}-\\d{2}-\\d{2}")) break;
                    LocalDate a = LocalDate.parse(from.trim()), b = LocalDate.parse(to.trim());
                    if (!a.isAfter(b)) { start = a; end = b.plusDays(1); }
                } catch (DateTimeException invalid) { /* source falls back to today */ }
            }
            default -> {
                Integer month = MONTHS.get(normalized);
                if (month != null) { start = LocalDate.of(month > today.getMonthValue() ? today.getYear()-1 : today.getYear(), month, 1); end = start.plusMonths(1); }
            }
        }
        return new Range(Date.from(start.atStartOfDay(IST).toInstant()), Date.from(end.atStartOfDay(IST).toInstant()));
    }
}
