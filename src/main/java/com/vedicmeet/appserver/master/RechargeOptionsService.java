package com.vedicmeet.appserver.master;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.mongodb.client.model.UpdateOptions;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Port of Node {@code utils/functions/recharge-options-helper.js} (production 554e0d9, 091602d): which
 * recharge plans a user is offered, chosen by how many private consultations they have completed, from the
 * admin-editable {@code seed_masters.rechargeOptionsConfig}. Read side only: no payment is processed here.
 *
 * <p>Like Node, the first read seeds the default config with an idempotent {@code $setOnInsert} upsert.</p>
 */
@Service
public class RechargeOptionsService {

    private static final Logger log = LoggerFactory.getLogger(RechargeOptionsService.class);
    static final String CONFIG_KEY = "rechargeOptionsConfig";

    private final MongoTemplate mongo;

    public RechargeOptionsService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Result of {@link #resolve}: the normalised config plus the plans shown for the user's stage. */
    public record Resolved(Document rechargeOptionsConfig, List<Document> rechargeOptions) {}

    // ------------------------------------------------------------------ defaults

    /** Node DEFAULT_RECHARGE_OPTIONS_CONFIG (a fresh copy each call; callers may mutate it). */
    public static Document defaultConfig() {
        Document stages = new Document()
                .append("0", stage(null, List.of(0), List.of(1), false))
                .append("1", stage(null, List.of(1), List.of(), false))
                .append("ongoing", stage(2, Arrays.asList(2, 3, "ongoing"), List.of(1), true));
        return new Document("stages", stages);
    }

    private static Document stage(Integer minConsultations, List<?> tiers, List<?> fallback,
                                  boolean includeGeneral) {
        Document rule = new Document();
        if (minConsultations != null) rule.append("minConsultations", minConsultations);
        return rule.append("selectionMode", "tiers").append("tiers", new ArrayList<>(tiers))
                .append("planIds", new ArrayList<>()).append("fallbackTiers", new ArrayList<>(fallback))
                .append("includeGeneral", includeGeneral).append("fallbackToAll", true)
                .append("maxOptions", null);
    }

    // ------------------------------------------------------------------ config

    /** Node normalizeDeviceType. */
    public static String normalizeDeviceType(String platform) {
        return "ios".equals(platform == null ? "" : platform.toLowerCase()) ? "iOS" : "ANDROID";
    }

    static Integer normalizeMaxOptions(Object value) {
        if (value == null || "".equals(value)) return null;
        double number;
        if (value instanceof Number n) number = n.doubleValue();
        else {
            try { number = Double.parseDouble(String.valueOf(value).trim()); }
            catch (NumberFormatException notANumber) { return null; }
        }
        if (!Double.isFinite(number) || number <= 0) return null;
        return (int) Math.floor(number);
    }

    @SuppressWarnings("unchecked")
    static Document mergeStageRule(Document base, Object override) {
        if (!(override instanceof Map<?, ?> over)) return new Document(base);
        Map<String, Object> overrides = (Map<String, Object>) over;
        String selectionMode = "specific".equals(overrides.get("selectionMode")) ? "specific"
                : base.get("selectionMode") instanceof String s && !s.isEmpty() ? s : "tiers";
        Document merged = new Document(base);
        merged.putAll(overrides);
        merged.put("selectionMode", selectionMode);
        merged.put("tiers", overrides.get("tiers") instanceof List<?> l ? new ArrayList<>(l)
                : listOf(base.get("tiers")));
        List<Object> planIds = new ArrayList<>();
        if (overrides.get("planIds") instanceof List<?> l) for (Object id : l) planIds.add(String.valueOf(id));
        else planIds.addAll(listOf(base.get("planIds")));
        merged.put("planIds", planIds);
        merged.put("fallbackTiers", overrides.get("fallbackTiers") instanceof List<?> l ? new ArrayList<>(l)
                : listOf(base.get("fallbackTiers")));
        merged.put("maxOptions", normalizeMaxOptions(overrides.containsKey("maxOptions")
                ? overrides.get("maxOptions") : base.get("maxOptions")));
        return merged;
    }

    /** Node normalizeRechargeOptionsConfig: defaults for 0/1/ongoing plus any explicit numeric stages. */
    @SuppressWarnings("unchecked")
    public static Document normalizeConfig(Object rawConfig) {
        Map<String, Object> rawStages = rawConfig instanceof Map<?, ?> cfg
                && cfg.get("stages") instanceof Map<?, ?> st ? (Map<String, Object>) st : Map.of();
        Document defaults = (Document) defaultConfig().get("stages");
        Document normalized = new Document()
                .append("0", mergeStageRule((Document) defaults.get("0"), rawStages.get("0")))
                .append("1", mergeStageRule((Document) defaults.get("1"), rawStages.get("1")))
                .append("ongoing", mergeStageRule((Document) defaults.get("ongoing"), rawStages.get("ongoing")));
        for (Map.Entry<String, Object> entry : rawStages.entrySet()) {
            String key = entry.getKey();
            if ("0".equals(key) || "1".equals(key) || "ongoing".equals(key)) continue;
            if (entry.getValue() instanceof Map<?, ?>) {
                normalized.put(key, mergeStageRule((Document) defaults.get("ongoing"), entry.getValue()));
            }
        }
        return new Document("stages", normalized);
    }

    /** Stage chosen for {@code count} completed consultations (Node getStageRule). */
    record Stage(long count, String key, Document rule) {}

    static Stage stageFor(Document config, long totalConsultationTaken) {
        long count = Math.max(0, totalConsultationTaken);
        Document stages = config.get("stages") instanceof Document d ? d : (Document) defaultConfig().get("stages");
        if (stages.get(String.valueOf(count)) instanceof Document exact) {
            return new Stage(count, String.valueOf(count), exact);
        }
        Document ongoing = stages.get("ongoing") instanceof Document d ? d
                : (Document) ((Document) defaultConfig().get("stages")).get("ongoing");
        return new Stage(count, count >= 2 ? "ongoing" : String.valueOf(count), ongoing);
    }

    // ------------------------------------------------------------------ matching

    private static boolean isGeneralTier(Object tier) {
        if (tier == null) return true;
        if (tier instanceof String s) return s.isEmpty() || "all".equals(s.trim().toLowerCase());
        return false;
    }

    /** Node itemMatchesTierList. */
    static boolean matchesTiers(Document item, List<?> tiers, long consultationCount,
                                boolean includeGeneral, boolean ongoing) {
        Object rawTier = item.get("applicableOnConsultationComplete");
        List<Object> values = rawTier instanceof List<?> list ? new ArrayList<>(list) : singleton(rawTier);
        if (includeGeneral && values.stream().anyMatch(RechargeOptionsService::isGeneralTier)) return true;

        Set<String> allowed = new HashSet<>();
        for (Object t : tiers) allowed.add(jsString(t).trim().toLowerCase());
        if (ongoing) {
            allowed.add(String.valueOf(consultationCount));
            allowed.add("ongoing");
            allowed.add("2+");
        }
        for (Object value : values) {
            if (value == null || "".equals(value)) continue;
            String token = jsString(value).trim().toLowerCase();
            if ("all".equals(token) && includeGeneral) return true;
            if (allowed.contains(token)) return true;
        }
        return false;
    }

    /** Ascending by {@code rechargeDiscount ?? rechargeAmount ?? 0}; stable. */
    static List<Document> sortOptions(List<Document> list) {
        List<Document> sorted = new ArrayList<>(list == null ? List.of() : list);
        sorted.sort((a, b) -> Double.compare(sortKey(a), sortKey(b)));
        return sorted;
    }

    private static double sortKey(Document item) {
        Object value = item.get("rechargeDiscount") != null ? item.get("rechargeDiscount")
                : item.get("rechargeAmount") != null ? item.get("rechargeAmount") : 0;
        if (value instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(value).trim()); }
        catch (NumberFormatException notANumber) { return 0; }
    }

    private static List<Document> limit(List<Document> list, Object maxOptions) {
        Integer cap = normalizeMaxOptions(maxOptions);
        return cap == null || list.size() <= cap ? list : new ArrayList<>(list.subList(0, cap));
    }

    /** Node filterRechargeOptionsForStage. */
    public static List<Document> filterForStage(List<Document> rechargeList, long totalConsultationTaken,
                                                Object rawConfig) {
        List<Document> sorted = sortOptions(rechargeList);
        if (sorted.isEmpty()) return new ArrayList<>();

        Document config = normalizeConfig(rawConfig);
        Stage stage = stageFor(config, totalConsultationTaken);
        Document rule = stage.rule();
        boolean ongoing = "ongoing".equals(stage.key()) || stage.count() >= 2;
        boolean includeGeneral = isTruthy(rule.get("includeGeneral"));

        List<?> planIds = rule.get("planIds") instanceof List<?> l ? l : List.of();
        if ("specific".equals(rule.get("selectionMode")) && !planIds.isEmpty()) {
            Set<String> selected = new HashSet<>();
            for (Object id : planIds) selected.add(String.valueOf(id));
            List<Document> specific = new ArrayList<>();
            for (Document item : sorted) {
                if (item.get("_id") != null && selected.contains(String.valueOf(item.get("_id")))) specific.add(item);
            }
            if (!specific.isEmpty()) return limit(specific, rule.get("maxOptions"));
        }

        List<?> tiers = rule.get("tiers") instanceof List<?> l ? l : List.of();
        List<Document> primary = new ArrayList<>();
        for (Document item : sorted) {
            if (matchesTiers(item, tiers, stage.count(), includeGeneral, ongoing)) primary.add(item);
        }
        if (!primary.isEmpty()) return limit(primary, rule.get("maxOptions"));

        List<?> fallback = rule.get("fallbackTiers") instanceof List<?> l ? l : List.of();
        if (!fallback.isEmpty()) {
            List<Document> matched = new ArrayList<>();
            for (Document item : sorted) {
                if (matchesTiers(item, fallback, stage.count(), includeGeneral, false)) matched.add(item);
            }
            if (!matched.isEmpty()) return limit(matched, rule.get("maxOptions"));
        }
        return !Boolean.FALSE.equals(rule.get("fallbackToAll")) ? limit(sorted, rule.get("maxOptions"))
                : new ArrayList<>();
    }

    // ------------------------------------------------------------------ store

    /**
     * Node getOrInitRechargeOptionsConfig. {@code existing} is the already-read seed row; pass
     * {@code existingProvided=false} to read it here (the master list does). A missing row is seeded.
     */
    public Document getOrInitConfig(Document existing, boolean existingProvided) {
        Document doc = existing;
        if (!existingProvided) {
            doc = mongo.getCollection(Collections.SEED_MASTERS).find(new Document("for", CONFIG_KEY)).first();
        }
        if (doc == null) {
            try {
                mongo.getCollection(Collections.SEED_MASTERS).updateOne(new Document("for", CONFIG_KEY),
                        new Document("$setOnInsert", new Document("for", CONFIG_KEY).append("data", defaultConfig())),
                        new UpdateOptions().upsert(true));
            } catch (RuntimeException failure) {
                log.warn("[recharge-options] failed to seed default rechargeOptionsConfig: {}", failure.getMessage());
            }
        }
        return normalizeConfig(doc == null ? null : doc.get("data"));
    }

    /** Node resolveRechargeOptionsForUser. */
    public Resolved resolve(long totalConsultationTaken, String platform, Document seedDoc) {
        String deviceType = normalizeDeviceType(platform);
        Document config = getOrInitConfig(seedDoc, true);
        List<Document> raw = mongo.getCollection(Collections.MEMBERSHIP_DISCOUNTS)
                .find(new Document("status", true).append("type", "recharge")
                        .append("platform", new Document("$in", List.of(deviceType, "ALL"))))
                .projection(new Document("rechargeAmount", 1).append("rechargeCoins", 1)
                        .append("rechargeDiscount", 1).append("rechargeOfferExpiry", 1)
                        .append("discountPercentage", 1).append("applicableOnConsultationComplete", 1))
                .sort(new Document("createdAt", -1)).into(new ArrayList<>());
        removeNullExpiry(raw);
        return new Resolved(config, filterForStage(raw, totalConsultationTaken, config));
    }

    /** Node master list: drop rechargeOfferExpiry when it is explicitly null. */
    public static void removeNullExpiry(List<Document> list) {
        for (Document item : list) {
            if (item.containsKey("rechargeOfferExpiry") && item.get("rechargeOfferExpiry") == null) {
                item.remove("rechargeOfferExpiry");
            }
        }
    }

    // ------------------------------------------------------------------ JS helpers

    private static boolean isTruthy(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0;
        return !String.valueOf(value).isEmpty();
    }

    private static List<Object> singleton(Object value) {
        List<Object> list = new ArrayList<>();
        list.add(value);
        return list;
    }

    private static List<Object> listOf(Object value) {
        return value instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
    }

    /** JS String(value): whole numbers print without a decimal point. */
    static String jsString(Object value) {
        if (value instanceof Double d && d == Math.rint(d) && !d.isInfinite()) return String.valueOf(d.longValue());
        return String.valueOf(value);
    }
}
