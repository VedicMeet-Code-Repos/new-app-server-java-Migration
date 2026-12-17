package com.vedicmeet.appserver.web;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JoiValidationNodeParityTest {

    @Test
    void requiredEnumUsesRequiredMessageOnlyWhenKeyIsAbsent() {
        assertEquals("\"type\" is required", assertThrows(ValidationException.class,
                () -> JoiValidation.requireEnum(Map.of(), "type", "a", "b")).getMessage());
    }

    @Test
    void enumValuesUseOneOfMessageForEmptyNullAndNonStringInputs() {
        for (Object value : new Object[] {"", null, 3, true}) {
            Map<String, Object> input = new java.util.HashMap<>();
            input.put("type", value);
            assertEquals("\"type\" must be one of [a, b]", assertThrows(ValidationException.class,
                    () -> JoiValidation.requireEnum(input, "type", "a", "b")).getMessage());
        }
    }

    @Test
    void optionalEnumOnlySkipsAnAbsentKey() {
        assertEquals(null, JoiValidation.optionalEnum(Map.of(), "type", "a", "b"));
        Map<String, Object> input = new java.util.HashMap<>();
        input.put("type", null);
        assertEquals("\"type\" must be one of [a, b]", assertThrows(ValidationException.class,
                () -> JoiValidation.optionalEnum(input, "type", "a", "b")).getMessage());
    }
}
