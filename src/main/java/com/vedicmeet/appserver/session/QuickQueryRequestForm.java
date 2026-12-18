package com.vedicmeet.appserver.session;

import org.bson.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Port of Node {@code normalizeAndValidateQueryRequestForm} (user/session.js, production 554e0d9). */
final class QuickQueryRequestForm {

    private static final Pattern ISO_DATE = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2}).*", Pattern.DOTALL);
    private static final Pattern DMY_DATE = Pattern.compile("^(\\d{2})[-/](\\d{2})[-/](\\d{4})$");
    private static final List<DateTimeFormatter> LENIENT_DATES = List.of(
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("M/d/yyyy", Locale.ENGLISH));

    private QuickQueryRequestForm() {}

    /**
     * @return the stored request form: the caller's fields with the trimmed values, dateOfBirth as YYYY-MM-DD
     *         and {@code concern}
     * @throws UserSessionCommandService.QuickQueryRejectedException code INVALID_REQUEST_FORM
     */
    static Document normalize(Object rawForm, String concern) {
        if (!(rawForm instanceof Map<?, ?> form)) throw invalid("Request form details are required.");

        String firstName = trimmedString(form.get("firstName"));
        String gender = trimmedString(form.get("gender"));
        String timeOfBirth = trimmedString(form.get("timeOfBirth"));
        String placeOfBirth = trimmedString(form.get("placeOfBirth"));
        String maritalStatus = trimmedString(form.get("maritalStatus"));

        if (firstName.isEmpty()) throw invalid("First name is required in request form.");
        if (gender.isEmpty()) throw invalid("Gender is required in request form.");

        String dateOfBirth = normalizeDateOfBirth(form.get("dateOfBirth"));
        if (dateOfBirth.isEmpty()) throw invalid("Valid date of birth is required in request form.");

        if (timeOfBirth.isEmpty()) throw invalid("Time of birth is required in request form.");
        if (placeOfBirth.isEmpty()) throw invalid("Place of birth is required in request form.");
        if (maritalStatus.isEmpty()) throw invalid("Marital status is required in request form.");

        Document result = new Document();
        form.forEach((key, value) -> result.put(String.valueOf(key), value));
        result.put("firstName", firstName);
        result.put("gender", gender);
        result.put("dateOfBirth", dateOfBirth);
        result.put("timeOfBirth", timeOfBirth);
        result.put("placeOfBirth", placeOfBirth);
        result.put("maritalStatus", maritalStatus);
        result.put("concern", concern);
        return result;
    }

    private static String trimmedString(Object value) {
        return value instanceof String text ? text.strip() : "";
    }

    /** ISO prefix, then DD-MM-YYYY / DD/MM/YYYY, then a best-effort stand-in for JavaScript's Date parser. */
    static String normalizeDateOfBirth(Object rawDob) {
        if (!(rawDob instanceof String text) || text.isBlank()) return "";
        String value = text.strip();
        Matcher iso = ISO_DATE.matcher(value);
        if (iso.matches()) return iso.group(1) + "-" + iso.group(2) + "-" + iso.group(3);
        Matcher dmy = DMY_DATE.matcher(value);
        if (dmy.matches()) return dmy.group(3) + "-" + dmy.group(2) + "-" + dmy.group(1);
        return parseLenient(value);
    }

    private static String parseLenient(String value) {
        try {
            return Instant.parse(value).atZone(ZoneOffset.UTC).toLocalDate().toString();
        } catch (DateTimeParseException ignored) { /* try the next shape */ }
        try {
            return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().toString();
        } catch (DateTimeParseException ignored) { /* try the next shape */ }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(ZoneOffset.UTC).toLocalDate().toString();
        } catch (DateTimeParseException ignored) { /* try the next shape */ }
        try {
            return LocalDateTime.parse(value).toLocalDate().toString();
        } catch (DateTimeParseException ignored) { /* try the next shape */ }
        for (DateTimeFormatter format : LENIENT_DATES) {
            try {
                return LocalDate.parse(value, format).toString();
            } catch (DateTimeParseException ignored) { /* try the next shape */ }
        }
        return "";
    }

    private static UserSessionCommandService.QuickQueryRejectedException invalid(String message) {
        return new UserSessionCommandService.QuickQueryRejectedException("INVALID_REQUEST_FORM", message);
    }
}
