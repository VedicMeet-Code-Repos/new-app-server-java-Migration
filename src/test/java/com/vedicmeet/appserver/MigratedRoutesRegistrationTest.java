package com.vedicmeet.appserver;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Registration guard for the five routes ported in the "port 5 routes" migration step:
 * <ul>
 *   <li>{@code PUT  /v1/cons/phone_update}      -&gt; {@code /v2/v1/cons/phone_update} (consultant.js, cons is disjoint; Node-disabled, so compat-gated)</li>
 *   <li>{@code POST /v1/meta/purchase-event}    -&gt; {@code /v2/v1/meta/purchase-event} (rest-apis/index.js)</li>
 *   <li>{@code GET  /waitlist/add}              -&gt; {@code /v2/waitlist/add}</li>
 *   <li>{@code GET  /waitlist/consultant-list}  -&gt; {@code /v2/waitlist/consultant-list}</li>
 *   <li>{@code GET  /waitlist/user-list}        -&gt; {@code /v2/waitlist/user-list}</li>
 * </ul>
 *
 * <p>Boots the real {@link RequestMappingHandlerMapping} (same lazy Mongo/Redis setup as
 * {@code DualPrefixRoutingTest}) so it reflects the actual registered URL cross-product.</p>
 */
@SpringBootTest
@TestPropertySource(properties = {
        "vedicmeet.jwt.secret=test-only-jwt-secret-do-not-use-0123456789abcdefghij",
        "vedicmeet.crypto.secret-key=test-only-crypto-secret-do-not-use",
        "vedicmeet.chat.server-url=http://localhost:0/api",
        "vedicmeet.socket.enabled=false",
        // phone_update is a Node-disabled route (consultant.js:219 is commented out), so its Java
        // controller is @ConditionalOnProperty-gated and absent by default. Enable the compat flag here
        // so the "route is registered" assertions below exercise the real mapping. The default-OFF
        // (route-absent) behaviour is asserted separately by LegacyDisabledRouteGatingTest.
        "vedicmeet.compat.legacy-disabled-routes.enabled=true",
        "spring.data.mongodb.uri=mongodb://localhost:27017/context-load-test",
        "spring.data.redis.host=localhost"
})
class MigratedRoutesRegistrationTest {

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
    void allFivePortedRoutesAreRegistered() {
        Set<String> patterns = allPatterns();
        for (String required : List.of(
                "/v2/v1/cons/phone_update",
                "/v2/v1/meta/purchase-event",
                "/v2/waitlist/add",
                "/v2/waitlist/consultant-list",
                "/v2/waitlist/user-list")) {
            assertTrue(patterns.contains(required),
                    "Ported route missing from the handler mapping: " + required);
        }
    }

    @Test
    void phoneUpdateStaysOnTheDisjointConsV1PrefixOnly() {
        Set<String> patterns = allPatterns();
        // Node's cons prefixes are disjoint (rest-apis/index.js:16-17) and phone_update lives in
        // consultant.js (/v1/cons), so it must exist ONLY under /v2/v1/cons — never /v2/cons.
        assertTrue(patterns.contains("/v2/v1/cons/phone_update"));
        assertFalse(patterns.contains("/v2/cons/phone_update"),
                "/v2/cons/phone_update must NOT exist — cons prefixes are disjoint in Node.");
    }
}
