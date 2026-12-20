package com.vedicmeet.appserver.remedystudio;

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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every Remedy Studio route of Node 554e0d9 must be mounted: user /v1/remedy-studio (14 routes), consultant
 * /cons/remedy-studio (12) and the key-guarded internal order-sync. Boots the real handler mapping like
 * {@code MigratedRoutesRegistrationTest}.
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
class RemedyRoutesRegistrationTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private Set<String> patterns() {
        Set<String> out = new TreeSet<>();
        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) out.addAll(info.getPatternValues());
        return out;
    }

    @Test
    void userAndConsultantAndInternalRoutesAreRegistered() {
        Set<String> patterns = patterns();
        for (String required : List.of(
                "/v2/v1/remedy-studio/storefront", "/v2/v1/remedy-studio/performers", "/v2/v1/remedy-studio/service/{id}",
                "/v2/v1/remedy-studio/suggested", "/v2/v1/remedy-studio/my-remedies", "/v2/v1/remedy-studio/service-orders",
                "/v2/v1/remedy-studio/service-orders/quote", "/v2/v1/remedy-studio/service-orders/claim-free",
                "/v2/v1/remedy-studio/claim-free", "/v2/v1/remedy-studio/service-orders/payment/wallet",
                "/v2/v1/remedy-studio/service-orders/payment/initiate", "/v2/v1/remedy-studio/service-orders/payment/confirm",
                "/v2/v1/remedy-studio/service-orders/payment/fail", "/v2/v1/remedy-studio/service-orders/{id}/ensure-thread",
                "/v2/v1/remedy-studio/service-orders/{id}/session",
                "/v2/cons/remedy-studio/eligibility", "/v2/cons/remedy-studio/home", "/v2/cons/remedy-studio/catalog",
                "/v2/cons/remedy-studio/performers", "/v2/cons/remedy-studio/history", "/v2/cons/remedy-studio/preview-commission",
                "/v2/cons/remedy-studio/upload-custom-image", "/v2/cons/remedy-studio/share",
                "/v2/cons/remedy-studio/orders/{orderId}/ensure-thread", "/v2/cons/remedy-studio/orders/{orderId}/call/initiate",
                "/v2/cons/remedy-studio/orders/{orderId}/request-completion",
                "/v2/v1/remedy-studio/internal/order-sync")) {
            assertTrue(patterns.contains(required), "Remedy Studio route missing from the handler mapping: " + required);
        }
    }
}
