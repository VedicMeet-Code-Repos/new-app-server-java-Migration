package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.web.ValidationException;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual source Joi 17.13.3 default validation outcomes, not hand-authored approximations. */
class SupportBotValidationParityTest {
    @SuppressWarnings("unchecked") @TestFactory Stream<DynamicTest> schemaBoundariesMatchCachedJoi() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var fixtures = mapper.readTree(getClass().getResourceAsStream("/support-bot-node-735a12d.json")).get("validations");
        return StreamSupport.stream(fixtures.spliterator(), false).map(row -> DynamicTest.dynamicTest(row.get("kind") + " " + row.get("input"), () -> {
            Map<String, Object> input = mapper.convertValue(row.get("input"), LinkedHashMap.class);
            Runnable validate = row.get("kind").asText().equals("check") ? () -> SupportBotValidation.check(input) : () -> SupportBotValidation.ticket(input);
            if (row.get("error").isNull()) assertDoesNotThrow(validate::run);
            else assertEquals(row.get("error").asText(), assertThrows(ValidationException.class, validate::run).getMessage());
        }));
    }
}
