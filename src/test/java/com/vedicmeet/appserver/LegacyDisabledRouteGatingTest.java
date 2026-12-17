package com.vedicmeet.appserver;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves the default-OFF gating of Node-disabled routes. Node has {@code PUT /v1/cons/phone_update}
 * COMMENTED OUT ({@code consultant.js:219}), so Java must not expose it unless an operator explicitly opts
 * in via {@code vedicmeet.compat.legacy-disabled-routes.enabled=true}. This test boots WITHOUT that flag
 * (so it takes the {@code application.yml} default of {@code false}) and asserts the route is absent, while
 * a still-active cons route stays present (so gating the disabled route off does not disturb the rest of
 * the cons surface).
 *
 * <p>The complementary "route IS registered when the flag is true" assertion lives in
 * {@link MigratedRoutesRegistrationTest}, which sets the flag.</p>
 */
@SpringBootTest
@TestPropertySource(properties = {
        "vedicmeet.jwt.secret=test-only-jwt-secret-do-not-use-0123456789abcdefghij",
        "vedicmeet.crypto.secret-key=test-only-crypto-secret-do-not-use",
        "vedicmeet.chat.server-url=http://localhost:0/api",
        "vedicmeet.socket.enabled=false",
        // Deliberately do NOT set vedicmeet.compat.legacy-disabled-routes.enabled -> defaults to false.
        "spring.data.mongodb.uri=mongodb://localhost:27017/context-load-test",
        "spring.data.redis.host=localhost"
})
class LegacyDisabledRouteGatingTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private Set<String> allPatterns() {
        Set<String> patterns = new TreeSet<>();
        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
            patterns.addAll(info.getPatternValues());
        }
        return patterns;
    }

    @Test
    void phoneUpdateIsAbsentWhenCompatFlagIsOff() {
        Set<String> patterns = allPatterns();
        assertFalse(patterns.contains("/v2/v1/cons/phone_update"),
                "Node disabled PUT /v1/cons/phone_update (consultant.js:219) — Java must not expose it "
                        + "unless vedicmeet.compat.legacy-disabled-routes.enabled=true.");
        assertFalse(patterns.contains("/v2/cons/phone_update"),
                "/v2/cons/phone_update must never exist — cons prefixes are disjoint in Node.");
    }

    @Test
    void activeConsRoutesStayRegisteredWithTheFlagOff() {
        // Sanity: gating the disabled route off must not disturb the still-active cons surface.
        Set<String> patterns = allPatterns();
        assertTrue(patterns.contains("/v2/v1/cons/set_availability"),
                "Active cons route /v2/v1/cons/set_availability must remain mapped regardless of the compat flag.");
    }
}
