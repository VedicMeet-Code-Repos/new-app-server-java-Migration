package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.*;

/** Daily remedy call budget: {@code remedy_call_logs} COMPLETED/ENDED seconds for the current IST day. */
@Service
public class RemedyUsageService {
    private final RemedyStudioStore store;
    private final RemedyCatalogService catalog;

    public RemedyUsageService(RemedyStudioStore store, RemedyCatalogService catalog) {
        this.store = store;
        this.catalog = catalog;
    }

    /** Result of the per-order aggregation (Node getDailyRemedyCallUsageMap). */
    public record UsageMap(String dayKey, int defaultLimitMinutes, Map<String, Long> used) {
        public long usedSeconds(String orderId) {
            return used.getOrDefault(orderId, 0L);
        }
    }

    public Map<String, Object> dailyUsage(Object remedyOrderId, Object dailyLimitMinutes) {
        double given = toNumber(dailyLimitMinutes, Double.NaN);
        int limitMins = Double.isFinite(given) && given >= 1 ? (int) Math.floor(given) : catalog.dailyCallLimitMinutes();
        String dayKey = istDayKey(new Date());
        String orderId = oidHex(remedyOrderId);
        long used = 0;
        if (orderId != null) {
            List<Document> rows = store.c(RemedyStudioStore.CALL_LOGS).aggregate(List.of(
                    new Document("$match", new Document("remedyOrderId", new ObjectId(orderId)).append("dayKey", dayKey)
                            .append("status", new Document("$in", List.of("COMPLETED", "ENDED")))),
                    new Document("$group", new Document("_id", null).append("usedSeconds",
                            new Document("$sum", new Document("$ifNull", List.of("$durationSeconds", 0))))))).into(new ArrayList<>());
            if (!rows.isEmpty()) used = Math.max(0, (long) Math.floor(num(rows.get(0).get("usedSeconds"))));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dayKey", dayKey);
        out.put("dailyLimitMinutes", limitMins);
        out.put("dailyLimitSeconds", limitMins * 60);
        out.put("usedSecondsToday", used);
        out.put("remainingSecondsToday", Math.max(0, limitMins * 60L - used));
        return out;
    }

    public UsageMap usageMap(List<Object> orderIds) {
        int limit = catalog.dailyCallLimitMinutes();
        String dayKey = istDayKey(new Date());
        Set<ObjectId> ids = new LinkedHashSet<>();
        for (Object id : orderIds) {
            ObjectId oid = oid(id);
            if (oid != null) ids.add(oid);
        }
        Map<String, Long> used = new HashMap<>();
        if (!ids.isEmpty()) {
            List<Document> rows = store.c(RemedyStudioStore.CALL_LOGS).aggregate(List.of(
                    new Document("$match", new Document("remedyOrderId", new Document("$in", new ArrayList<>(ids)))
                            .append("dayKey", dayKey).append("status", new Document("$in", List.of("COMPLETED", "ENDED")))),
                    new Document("$group", new Document("_id", "$remedyOrderId").append("usedSeconds",
                            new Document("$sum", new Document("$ifNull", List.of("$durationSeconds", 0))))))).into(new ArrayList<>());
            for (Document r : rows) used.put(String.valueOf(r.get("_id")), Math.max(0, (long) Math.floor(num(r.get("usedSeconds")))));
        }
        return new UsageMap(dayKey, limit, used);
    }
}
