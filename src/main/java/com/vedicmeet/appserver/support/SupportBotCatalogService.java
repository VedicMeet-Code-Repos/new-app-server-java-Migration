package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.cache.CacheService;
import org.bson.Document;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

import static com.vedicmeet.appserver.support.SupportBotValues.*;

@Service
public class SupportBotCatalogService {
    private final SupportBotStore store;
    private final CacheService cache;
    private final ObjectMapper mapper;
    public SupportBotCatalogService(SupportBotStore store, CacheService cache, ObjectMapper mapper) {
        this.store = store; this.cache = cache; this.mapper = mapper;
    }
    public Object categories(String actorRole, String language) {
        String key = key("categories", actorRole, language);
        Object cached = cache.get(key, List.class); if (cached != null) return cached;
        Object result = store.distinct("mainCategory", active(actorRole, language));
        cache.set(key, result, 3600); return result;
    }
    public Object subcategories(String category, String actorRole, String language) {
        String key = key("subcategories", actorRole, language, category);
        Object cached = cache.get(key, List.class); if (cached != null) return cached;
        Object result = store.distinct("subCategory", active(actorRole, language).append("mainCategory", category));
        cache.set(key, result, 3600); return result;
    }
    public Object queries(String category, String subcategory, String actorRole, String language) {
        String key = key("queries", actorRole, language, category, subcategory);
        Object cached = cache.get(key, List.class); if (cached != null) return cached;
        Document filter = active(actorRole, language).append("mainCategory", category);
        if (subcategory != null && !subcategory.trim().isEmpty()) filter.put("subCategory", subcategory);
        Object result = store.find(SupportBotStore.QUERY_MASTERS, filter, null, 0,
                new Document("queryCode", 1).append("question", 1).append("answer", 1).append("systemCheck", 1));
        cache.set(key, result, 3600); return result;
    }

    public record Catalog(boolean notModified, String etag, Map<String, Object> payload) { }
    @SuppressWarnings("unchecked")
    public Catalog catalog(String actorRole, String language, String clientEtag) {
        String lang = truth(language) ? language : "en", cacheKey = "support:catalog:" + role(actorRole) + ":" + lang;
        Document cached = cache.get(cacheKey, Document.class);
        if (cached != null && truth(cached.get("etag")) && cached.get("payload") instanceof Map<?, ?>) {
            String etag = text(cached.get("etag")).replace("\"", "");
            return new Catalog(matches(clientEtag, etag), "\"" + etag + "\"", matches(clientEtag, etag)
                    ? null : (Map<String, Object>) cached.get("payload"));
        }
        List<Document> rows = store.find(SupportBotStore.QUERY_MASTERS, active(actorRole, lang),
                new Document("order", 1).append("queryCode", 1), 0, null);
        Map<Object, Map<Object, List<Map<String, Object>>>> grouped = new LinkedHashMap<>();
        for (Document row : rows) {
            boolean system = system(row);
            Map<String, Object> q = new LinkedHashMap<>();
            if (row.containsKey("queryCode")) q.put("code", row.get("queryCode"));
            if (row.containsKey("question")) q.put("question", row.get("question"));
            q.put("type", system ? "system_check" : or(row.get("type"), "static"));
            if (!system && row.containsKey("answer")) q.put("answer", row.get("answer"));
            if (row.containsKey("actionType")) q.put("actionType", row.get("actionType"));
            grouped.computeIfAbsent(row.get("mainCategory"), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(row.get("subCategory"), ignored -> new ArrayList<>()).add(q);
        }
        List<Map<String, Object>> categories = new ArrayList<>();
        grouped.forEach((name, subs) -> {
            List<Map<String, Object>> subcategories = new ArrayList<>();
            subs.forEach((sub, queries) -> subcategories.add(map("name", sub, "queries", queries)));
            categories.add(map("name", name, "subCategories", subcategories));
        });
        try {
            // UTF8JsonGenerator can escape non-BMP characters; Node hashes JSON's literal UTF-8.
            byte[] serialized = mapper.writeValueAsString(categories).getBytes(StandardCharsets.UTF_8);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(serialized)).substring(0, 16);
            Map<String, Object> payload = map("version", hash, "categories", categories);
            cache.set(cacheKey, map("etag", hash, "payload", payload), 3600);
            return new Catalog(matches(clientEtag, hash), "\"" + hash + "\"", matches(clientEtag, hash) ? null : payload);
        } catch (Exception failure) { throw new IllegalStateException("Support catalog is temporarily unavailable", failure); }
    }
    static boolean system(Document query) {
        return "system_check".equals(query.get("type")) || truth(query.get("checkKey"))
                || List.of("CONSULTATION", "PAYMENT", "OFFER", "HISTORY").contains(text(query.get("actionType")));
    }
    private Document active(String actorRole, String language) {
        return new Document("userType", role(actorRole)).append("status", true).append("lang", truth(language) ? language : "en");
    }
    private boolean matches(String client, String etag) {
        String cleaned = client == null ? "" : client.replaceFirst("^W/", "").replace("\"", "");
        return !cleaned.isEmpty() && cleaned.equals(etag);
    }
    private String key(String kind, String actorRole, String language, String... parts) {
        StringBuilder key = new StringBuilder("support:bot:java:").append(kind).append(':').append(role(actorRole))
                .append(':').append(encoded(truth(language) ? language : "en"));
        for (String part : parts) key.append(':').append(encoded(part == null ? "" : part));
        return key.toString();
    }
    private String encoded(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
}
