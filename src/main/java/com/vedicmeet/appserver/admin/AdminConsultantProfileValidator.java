package com.vedicmeet.appserver.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.web.ValidationException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only the constructs used by the two pinned Joi schemas. Never mutates the raw handler input. */
final class AdminConsultantProfileValidator {
    private static final JsonNode SCHEMAS;
    private static final Set<String> TLDS;
    static {
        try (var schema = AdminConsultantProfileValidator.class.getResourceAsStream("/admin-profile-joi-schema.json");
             var tlds = AdminConsultantProfileValidator.class.getResourceAsStream("/legacy-joi-tlds.txt")) {
            if (schema == null || tlds == null) throw new IllegalStateException("Pinned validation resources missing");
            SCHEMAS = new ObjectMapper().readTree(schema);
            TLDS = new HashSet<>();
            new BufferedReader(new InputStreamReader(tlds, StandardCharsets.UTF_8)).lines().forEach(value -> TLDS.add(value.toLowerCase(Locale.ROOT)));
        } catch (Exception failure) { throw new ExceptionInInitializerError(failure); }
    }
    static void validate(Map<String, Object> input, boolean create) {
        Map<String, Object> body = input == null ? Map.of() : input;
        JsonNode fields = SCHEMAS.path(create ? "CREATE" : "UPDATE").path("keys");
        fields.fields().forEachRemaining(entry -> {
            String key = entry.getKey(); JsonNode schema = entry.getValue();
            if (!body.containsKey(key)) {
                if ("required".equals(schema.path("flags").path("presence").asText())) fail(q(key) + " is required");
            } else check(key, body.get(key), schema);
        });
        for (String key : body.keySet()) if (!fields.has(key)) fail(q(key) + " is not allowed");
    }
    private static void check(String field, Object value, JsonNode schema) {
        for (JsonNode allowed : schema.path("allow")) {
            if (allowed.isNull() && value == null || value instanceof String text && allowed.isTextual() && text.equals(allowed.asText())) return;
        }
        switch (schema.path("type").asText()) {
            case "any" -> { }
            case "string" -> string(field, value, schema);
            case "number" -> {
                double number;
                try {
                    if (value == null || value instanceof Boolean || value instanceof Collection<?> || value instanceof Map<?, ?> || value.toString().trim().isEmpty()) throw new NumberFormatException();
                    number = Double.parseDouble(value.toString());
                    if (!Double.isFinite(number)) throw new NumberFormatException();
                } catch (NumberFormatException invalid) { fail(q(field) + " must be a number"); return; }
                for (JsonNode rule : schema.path("rules")) if ("integer".equals(rule.path("name").asText()) && Math.floor(number) != number) fail(q(field) + " must be an integer");
            }
            case "boolean" -> { if (!(value instanceof Boolean) && !(value instanceof String text && Set.of("true", "false").contains(text.toLowerCase(Locale.ROOT)))) fail(q(field) + " must be a boolean"); }
            case "alternatives" -> {
                boolean single = schema.path("matches").get(0).path("schema").path("flags").path("single").asBoolean();
                if (value instanceof List<?> list) {
                    for (int index = 0; index < list.size(); index++) {
                        Object item = list.get(index);
                        if (!(item instanceof String)) fail(q(field + "[" + index + "]") + " must be a string");
                        if ("".equals(item)) fail(q(field + "[" + index + "]") + " is not allowed to be empty");
                    }
                } else if (value instanceof String text) {
                    if (text.isEmpty()) fail(q(field) + (single ? " does not match any of the allowed types" : " is not allowed to be empty"));
                } else fail(q(field) + (single ? " must be a string" : " must be one of [array, string]"));
            }
            default -> throw new IllegalStateException("Unsupported pinned Joi schema type");
        }
    }
    private static void string(String field, Object value, JsonNode schema) {
        if (!(value instanceof String)) { fail(q(field) + " must be a string"); return; }
        String text = value.toString();
        boolean trim = false;
        for (JsonNode rule : schema.path("rules")) if ("trim".equals(rule.path("name").asText())) trim = true;
        if (trim) text = text.trim();
        if (text.isEmpty()) {
            for (JsonNode allowed : schema.path("allow")) if (allowed.isTextual() && allowed.asText().isEmpty()) return;
            fail(q(field) + " is not allowed to be empty");
        }
        for (JsonNode rule : schema.path("rules")) {
            String name = rule.path("name").asText(); int limit = rule.path("args").path("limit").asInt();
            if ("min".equals(name) && text.length() < limit) fail(q(field) + " length must be at least " + limit + " characters long");
            if ("max".equals(name) && text.length() > limit) fail(q(field) + " length must be less than or equal to " + limit + " characters long");
            if ("email".equals(name) && !email(text)) fail(q(field) + " must be a valid email");
            if ("pattern".equals(name)) {
                boolean valid;
                if ("name".equals(field)) {
                    String allowed = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!@#$%^&*()_+{}|:\"<>?[];',./\\ -";
                    valid = text.matches(".*[a-zA-Z].*") && text.chars().allMatch(character -> allowed.indexOf(character) >= 0);
                } else if ("email".equals(field)) valid = text.matches("^[a-zA-Z0-9]+(?:[._][a-zA-Z0-9]+)*@[a-zA-Z0-9]+(?:\\.[a-zA-Z0-9]+)*$");
                else throw new IllegalStateException("Unsupported pinned Joi string pattern");
                if (!valid) fail(schema.path("preferences").path("messages").path("string.pattern.base").asText(q(field) + " has invalid format"));
            }
        }
    }
    private static boolean email(String text) {
        if (text.length() > 254 || text.indexOf('@') != text.lastIndexOf('@') || text.indexOf('@') <= 0 || text.indexOf('@') > 64) return false;
        String local = text.substring(0, text.indexOf('@')), domain = text.substring(text.indexOf('@') + 1);
        if (local.startsWith(".") || local.endsWith(".") || local.contains("..") || text.chars().anyMatch(Character::isWhitespace)) return false;
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2 || !TLDS.contains(labels[labels.length - 1].toLowerCase(Locale.ROOT))) return false;
        for (String label : labels) if (!label.matches("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?")) return false;
        return true;
    }
    private static String q(String value) { return "\"" + value + "\""; }
    private static void fail(String message) { throw new ValidationException(message); }
}
