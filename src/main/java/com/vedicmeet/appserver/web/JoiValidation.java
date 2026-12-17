package com.vedicmeet.appserver.web;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Minimal re-implementation of the Joi default messages used by Node's mobile
 * validators (utils/validators/mobile/*.js), so Java rejects a bad request with the
 * SAME HTTP 400 status and the SAME message text as Node's {@code validateRequest}.
 *
 * Only the behaviours the schemas actually use are modelled: {@code required},
 * {@code valid(...)} (enum), and the {@code string/number/integer/boolean} types with
 * Joi's default {@code convert:true} coercion (numeric/boolean strings are accepted).
 *
 * Joi evaluates keys in declaration order with {@code abortEarly:true}, so a caller
 * MUST invoke these guards in the same order the schema lists its keys; the first
 * failure wins, exactly as Node reports {@code error.details[0].message}.
 *
 * Messages reproduced verbatim:
 *   missing        -> "field" is required
 *   empty string   -> "field" is not allowed to be empty
 *   wrong type     -> "field" must be a string | a number | a boolean
 *   non-integer    -> "field" must be an integer
 *   bad enum       -> "field" must be one of [a, b, c]
 */
public final class JoiValidation {

    private JoiValidation() {}

    // ----- required scalars -------------------------------------------------

    /** Joi.string().required() */
    public static String requireString(Map<String, Object> src, String field) {
        Object v = raw(src, field);
        if (v == null) throw required(field);
        if (v instanceof String s) {
            if (s.isEmpty()) throw new ValidationException(q(field) + " is not allowed to be empty");
            return s;
        }
        // Joi does not coerce non-strings to string by default.
        throw mustBe(field, "a string");
    }

    /** Joi.number().required() (convert:true accepts numeric strings). */
    public static Number requireNumber(Map<String, Object> src, String field) {
        Object v = raw(src, field);
        if (v == null) throw required(field);
        Number n = toNumber(v);
        if (n == null) throw mustBe(field, "a number");
        return n;
    }

    /** Joi.number().integer().required(). */
    public static long requireInteger(Map<String, Object> src, String field) {
        Object v = raw(src, field);
        if (v == null) throw required(field);
        Number n = toNumber(v);
        if (n == null) throw mustBe(field, "a number");
        double d = n.doubleValue();
        if (d != Math.floor(d) || Double.isInfinite(d)) throw mustBe(field, "an integer");
        return (long) d;
    }

    /** Joi.boolean().required() (convert:true accepts "true"/"false"). */
    public static boolean requireBoolean(Map<String, Object> src, String field) {
        Object v = raw(src, field);
        if (v == null) throw required(field);
        Boolean b = toBoolean(v);
        if (b == null) throw mustBe(field, "a boolean");
        return b;
    }

    /** Joi.string().valid(allowed...).required(). */
    public static String requireEnum(Map<String, Object> src, String field, String... allowed) {
        if (src == null || !src.containsKey(field)) throw required(field);
        Object value = src.get(field);
        if (!(value instanceof String text) || !Arrays.asList(allowed).contains(text)) {
            throw oneOf(field, allowed);
        }
        return text;
    }

    // ----- optional (present-but-invalid still fails, like Joi) -------------

    /** Joi.string().valid(allowed...).optional(): only validates when present. */
    public static String optionalEnum(Map<String, Object> src, String field, String... allowed) {
        if (src == null || !src.containsKey(field)) return null;
        Object value = src.get(field);
        if (!(value instanceof String text) || !Arrays.asList(allowed).contains(text)) {
            throw oneOf(field, allowed);
        }
        return text;
    }

    /** Joi.string().valid(allowed...).required() for a bound @RequestParam value. */
    public static String requireEnumParam(String field, String value, String... allowed) {
        // A missing bound query parameter represents JS undefined, not an explicit JSON null.
        // Keep requireEnum(Map,...) unchanged: a PRESENT body key with null still fails its enum.
        if (value == null) throw required(field);
        return requireEnum(java.util.Collections.singletonMap(field, (Object) value), field, allowed);
    }

    /** Joi.string().required() for a bound @RequestParam value. */
    public static String requireStringParam(String field, String value) {
        return requireString(java.util.Collections.singletonMap(field, (Object) value), field);
    }

    /** Joi.string().max(n).required(). */
    public static String requireStringMax(Map<String, Object> src, String field, int max) {
        String s = requireString(src, field);
        if (s.length() > max) {
            throw new ValidationException(q(field) + " length must be less than or equal to " + max
                    + " characters long");
        }
        return s;
    }

    /** True when the key is present and non-null (Joi treats null/undefined as absent). */
    public static boolean present(Map<String, Object> src, String field) {
        return raw(src, field) != null;
    }

    // ----- message builders (public so controllers can match .when() text) --

    public static ValidationException required(String field) {
        return new ValidationException(q(field) + " is required");
    }

    public static ValidationException mustBe(String field, String what) {
        return new ValidationException(q(field) + " must be " + what);
    }

    public static ValidationException oneOf(String field, String... allowed) {
        return new ValidationException(q(field) + " must be one of [" + String.join(", ", allowed) + "]");
    }

    // ----- internals --------------------------------------------------------

    private static Object raw(Map<String, Object> src, String field) {
        return src == null ? null : src.get(field);
    }

    private static String q(String field) {
        return "\"" + field + "\"";
    }

    private static Number toNumber(Object v) {
        if (v instanceof Number n) return n;
        if (v instanceof String s) {
            try { return Double.valueOf(s.trim()); } catch (NumberFormatException ignored) { return null; }
        }
        return null;
    }

    private static Boolean toBoolean(Object v) {
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) {
            if (s.equalsIgnoreCase("true")) return Boolean.TRUE;
            if (s.equalsIgnoreCase("false")) return Boolean.FALSE;
        }
        return null;
    }

    /** Exposed for tests: the enum allow-list formatting Joi uses. */
    public static List<String> allowed(String... allowed) {
        return Arrays.asList(allowed);
    }
}
