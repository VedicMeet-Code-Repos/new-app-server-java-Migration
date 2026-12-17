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
 * Routing-parity guard for the Node-&gt;Java migration.
 *
 * <p><b>Node mounting (rest-apis/index.js):</b>
 * <ul>
 *   <li>lines 19-20: the FULL user module is mounted on BOTH {@code /user} and {@code /v1/user}
 *       (only the auth middleware differs per prefix), so every user route is reachable on both. In
 *       Java those become {@code /v2/user/*} and {@code /v2/v1/user/*} and MUST both exist.</li>
 *   <li>lines 16-17: the consultant prefixes are <i>disjoint</i> — {@code /cons} mounts the consultant
 *       index sub-modules (availability/seed/session/feedback/support/analytics) while {@code /v1/cons}
 *       mounts {@code consultant.js} only. Nothing is served on both, so Java mirrors this with
 *       {@code /v2/cons/*} and {@code /v2/v1/cons/*} serving different route sets. Cons must therefore
 *       NOT be blindly dual-prefixed.</li>
 * </ul>
 *
 * <p>This boots the real {@link RequestMappingHandlerMapping}, so it reflects the actual
 * class&times;method URL cross-product, not just the source annotations. It fails if any user-module
 * route is single-prefix, or if the cons prefixes are accidentally merged.</p>
 *
 * <p>Mongo/Redis connect lazily, so no live datastore is needed (same as {@code AppServerContextLoadTest}).</p>
 */
@SpringBootTest
@TestPropertySource(properties = {
        "vedicmeet.jwt.secret=test-only-jwt-secret-do-not-use-0123456789abcdefghij",
        "vedicmeet.crypto.secret-key=test-only-crypto-secret-do-not-use",
        "vedicmeet.chat.server-url=http://localhost:0/api",
        "vedicmeet.socket.enabled=false",
        "spring.data.mongodb.uri=mongodb://localhost:27017/context-load-test",
        "spring.data.redis.host=localhost"
})
class DualPrefixRoutingTest {

    private static final String USER = "/v2/user";
    private static final String USER_V1 = "/v2/v1/user";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    /** Every registered URL pattern across all controllers. */
    private Set<String> allPatterns() {
        Set<String> patterns = new TreeSet<>();
        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
            patterns.addAll(info.getPatternValues());
        }
        return patterns;
    }

    private static boolean isUserModule(String p) {
        return p.equals(USER) || p.startsWith(USER + "/")
                || p.equals(USER_V1) || p.startsWith(USER_V1 + "/");
    }

    /** Strips the user prefix, leaving the route-relative suffix (e.g. {@code /session/book} or {@code ""}). */
    private static String userSuffix(String p) {
        if (p.equals(USER_V1) || p.startsWith(USER_V1 + "/")) {
            return p.substring(USER_V1.length());
        }
        return p.substring(USER.length());
    }

    @Test
    void everyUserModuleRouteIsRegisteredUnderBothPrefixes() {
        Set<String> patterns = allPatterns();
        Set<String> violations = new TreeSet<>();

        for (String p : patterns) {
            if (!isUserModule(p)) {
                continue;
            }
            String suffix = userSuffix(p);
            String nonV1 = USER + suffix;
            String v1 = USER_V1 + suffix;
            if (!patterns.contains(nonV1) || !patterns.contains(v1)) {
                violations.add(p + "  (need BOTH " + nonV1 + " AND " + v1 + ")");
            }
        }

        assertTrue(violations.isEmpty(),
                "Node serves the user module on BOTH /user and /v1/user (rest-apis/index.js:19-20), "
                        + "so every /v2/user route must also exist under /v2/v1/user and vice-versa. "
                        + "Single-prefix user route(s) found:\n  " + String.join("\n  ", violations));
    }

    @Test
    void consModuleKeepsNodeAccurateDisjointPrefixes() {
        Set<String> patterns = allPatterns();

        boolean hasCons = patterns.stream()
                .anyMatch(p -> p.equals("/v2/cons") || p.startsWith("/v2/cons/"));
        boolean hasConsV1 = patterns.stream()
                .anyMatch(p -> p.equals("/v2/v1/cons") || p.startsWith("/v2/v1/cons/"));

        assertTrue(hasCons, "Expected Node's /cons index routes under /v2/cons/*");
        assertTrue(hasConsV1, "Expected Node's /v1/cons (consultant.js) routes under /v2/v1/cons/*");

        // signUp is a consultant.js-only route (Node /v1/cons/signUp). It must stay single-prefix:
        // its presence under /v2/cons would mean cons was wrongly dual-prefixed (rest-apis/index.js:16-17).
        assertTrue(patterns.contains("/v2/v1/cons/signUp"),
                "Node /v1/cons/signUp must exist at /v2/v1/cons/signUp");
        assertFalse(patterns.contains("/v2/cons/signUp"),
                "/v2/cons/signUp must NOT exist — Node mounts the cons prefixes disjointly; "
                        + "dual-prefixing cons would invent phantom routes.");
    }

    @Test
    void appCriticalRoutesExistOnExactAppCalledPath() {
        Set<String> patterns = allPatterns();
        // The app calls POST /user/session/book -> Java /v2/user/session/book. It previously existed
        // only under /v2/v1/user/session, so the app 404'd. Both must now be present.
        for (String required : List.of("/v2/user/session/book", "/v2/v1/user/session/book")) {
            assertTrue(patterns.contains(required),
                    "App-critical route missing: " + required + ". Registered user patterns: "
                            + patterns.stream().filter(DualPrefixRoutingTest::isUserModule).sorted().toList());
        }
    }

    @Test
    void internalPaymentWorkersHaveBothExactNodeMountAliases() {
        Set<String> patterns = allPatterns();
        for (String base : List.of("/v2/payment/internal", "/v2/api/wallet")) {
            for (String route : List.of("check-phonepe-status", "check-paytm-status", "confirm-payment")) {
                assertTrue(patterns.contains(base + "/" + route), "Missing internal worker alias: " + base + "/" + route);
            }
        }
    }
    @Test
    void currentSupportBotAndCatalogPathsAreRegistered() {
        Set<String> patterns = allPatterns();
        for (String path : List.of("/bot/categories", "/bot/subcategories", "/bot/queries", "/bot/recent-consultations", "/bot/recent-payments", "/catalog", "/queries/{queryCode}/check", "/bot/raise-ticket")) {
            assertTrue(patterns.contains("/v2/v1/support" + path), "Missing app-called support route: " + path);
        }
    }
    @Test
    void razorpayCreditAndVerificationOnlyWebhookRemainDistinctRoutes() {
        Set<String> patterns = allPatterns();
        assertTrue(patterns.contains("/v2/v1/payment/confirm/webhook"));
        assertTrue(patterns.contains("/v2/webhook/razorpay/confirm"));
    }
}
