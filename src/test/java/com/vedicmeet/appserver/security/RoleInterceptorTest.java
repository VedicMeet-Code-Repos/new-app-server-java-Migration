package com.vedicmeet.appserver.security;

import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoleInterceptorTest {

    @Test
    void matchedPatternNotEncodedUriDeterminesPrefixRoles() throws Exception {
        AuthUserService users = mock(AuthUserService.class);
        when(users.loadForHttp(any())).thenReturn(new Document("_id", "consultant"));
        RoleInterceptor interceptor = new RoleInterceptor(users);
        MockHttpServletRequest request = requestWith(new AuthPrincipal(Map.of("role", Role.CONSULTANT)));
        request.setRequestURI("/v2/v1/user%2Fprobe");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/v2/user/probe");
        MockHttpServletResponse rejected = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request, rejected, handler("userOnly")));
        verifyNoInteractions(users);

        request.setRequestURI("/v2/user/probe");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/v2/v1/user/probe");
        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), handler("userOnly")));
    }

    @Test
    void missingRoleIsRejectedRatherThanThrowing() throws Exception {
        AuthUserService users = mock(AuthUserService.class);
        MockHttpServletRequest request = requestWith(new AuthPrincipal(Map.of("_id", "account")));
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/v2/user/probe");
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertFalse(new RoleInterceptor(users).preHandle(request, response, handler("userOnly")));
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        assertEquals(mapper.readTree("{\"message\":\"Invalid token\",\"success\":false}"),
                mapper.readTree(response.getContentAsString()));
        verifyNoInteractions(users);
    }

    @Test
    void validTokenAlsoRequiresCurrentMongoAccountAndCachesIt() throws Exception {
        AuthUserService users = mock(AuthUserService.class);
        Document account = new Document("_id", "u1");
        when(users.loadForHttp(any())).thenReturn(account);
        RoleInterceptor interceptor = new RoleInterceptor(users);
        MockHttpServletRequest request = requestWith(new AuthPrincipal(Map.of(
                "phone", "9000000001", "phonePrefix", "+91", "role", Role.USER)));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertTrue(interceptor.preHandle(request, response, handler("userOnly")));
        assertSame(account, request.getAttribute(AuthUserService.AUTH_DOCUMENT_ATTR));
    }

    @Test
    void validJwtForMissingUserIsRejectedWithNodeStyleHttp200() throws Exception {
        AuthUserService users = mock(AuthUserService.class);
        when(users.loadForHttp(any())).thenReturn(null);
        RoleInterceptor interceptor = new RoleInterceptor(users);
        MockHttpServletRequest request = requestWith(new AuthPrincipal(Map.of(
                "phone", "9000000001", "phonePrefix", "+91", "role", Role.USER)));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, handler("userOnly")));
        assertEquals(200, response.getStatus());
        assertTrue(response.getContentAsString().contains("User not found"));
    }

    @Test
    void missingTokenPreservesExistingMobileContract() throws Exception {
        RoleInterceptor interceptor = new RoleInterceptor(mock(AuthUserService.class));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthFilter.AUTH_ERROR_ATTR, "missing");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, handler("userOnly")));
        assertEquals(200, response.getStatus());
        assertTrue(response.getContentAsString().contains("Authorization token required"));
    }

    private MockHttpServletRequest requestWith(AuthPrincipal principal) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, principal);
        return request;
    }

    private HandlerMethod handler(String name) throws NoSuchMethodException {
        return new HandlerMethod(new Probe(), Probe.class.getMethod(name, HttpServletRequest.class));
    }

    static class Probe {
        @GetMapping
        @RequireRole(Role.USER)
        public void userOnly(HttpServletRequest request) { }
    }
}
