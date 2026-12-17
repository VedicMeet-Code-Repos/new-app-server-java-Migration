package com.vedicmeet.appserver.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.JSONAssert;

import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class AdminConsultantProfileNodeParityTest {
    private static final ObjectMapper MAPPER = new ObjectMapper().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .setDateFormat(new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"));
    static { MAPPER.setTimeZone(TimeZone.getTimeZone("UTC")); }
    static Stream<Map<String, Object>> cases() throws Exception { return fixtures("/admin-profile-node-735a12d.json"); }
    static Stream<Map<String, Object>> validations() throws Exception { return fixtures("/admin-profile-validation-node.json"); }
    static Stream<Map<String, Object>> fixtures(String name) throws Exception {
        try (var stream = AdminConsultantProfileNodeParityTest.class.getResourceAsStream(name)) {
            assertNotNull(stream, name);
            Map<String, Object> root = MAPPER.readValue(stream, new TypeReference<>() {});
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", root.get("sourceCommit"));
            if (name.contains("validation")) assertEquals("17.13.3", root.get("joiVersion"));
            return ((List<Map<String, Object>>) root.get("cases")).stream();
        }
    }
    @ParameterizedTest @MethodSource("cases") @SuppressWarnings("unchecked")
    void mappingMatchesExecutedNodeMethod(Map<String, Object> fixture) throws Exception {
        Map<String, Object> input = (Map<String, Object>) fixture.get("input");
        boolean file = Boolean.TRUE.equals(fixture.get("withFile"));
        Document actual = "CREATE".equals(fixture.get("mode"))
                ? AdminConsultantProfileMapper.create(input, "26NOV7", "FAKE01", file ? "Vedic_Meet/general/test-1.png" : null,
                        Date.from(Instant.parse("2026-11-12T10:20:30Z")))
                : AdminConsultantProfileMapper.update(input, Document.parse(MAPPER.writeValueAsString(fixture.get("existing"))),
                        file ? "Vedic_Meet/general/test-1.png" : null, file ? "Vedic_Meet/general/test-2.png" : null);
        JSONAssert.assertEquals(MAPPER.writeValueAsString(fixture.get("expected")), MAPPER.writeValueAsString(actual), true);
    }
    @ParameterizedTest @MethodSource("validations") @SuppressWarnings("unchecked")
    void validationMatchesActualProductionJoiSchema(Map<String, Object> fixture) {
        String actual = null;
        try { AdminConsultantProfileValidator.validate((Map<String, Object>) fixture.get("input"), "CREATE".equals(fixture.get("mode"))); }
        catch (com.vedicmeet.appserver.web.ValidationException rejected) { actual = rejected.getMessage(); }
        assertEquals(fixture.get("expected"), actual, () -> fixture.get("mode") + " " + fixture.get("input"));
    }
}
