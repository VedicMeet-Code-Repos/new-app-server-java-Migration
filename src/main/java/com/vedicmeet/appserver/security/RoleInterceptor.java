package com.vedicmeet.appserver.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Enforces @RequireRole on migrated endpoints, reproducing the Node middleware
 * responses (see RequireRole javadoc). User and consultant prefixes also enforce
 * their inherited Node mount middleware; other unannotated endpoints are public.
 *
 * Runs after JwtAuthFilter, which has already verified any token and set either
 * an AuthPrincipal or an auth-error marker on the request.
 */
@Component
public class RoleInterceptor implements HandlerInterceptor {

    private final ObjectMapper mapper = new ObjectMapper();
    private final AuthUserService authUserService;
    private final TokenRevocationService revocationService;
    private final JwtAuthFilter jwtAuthFilter;

    @Autowired
    public RoleInterceptor(AuthUserService authUserService, TokenRevocationService revocationService,
                           JwtAuthFilter jwtAuthFilter) {
        this.authUserService = authUserService;
        this.revocationService = revocationService;
        this.jwtAuthFilter = jwtAuthFilter;
    }

    /** Kept for focused unit tests. */
    public RoleInterceptor(AuthUserService authUserService) {
        this(authUserService, null, null);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {

        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true; // static resources, etc.
        }

        RequireRole requireRole = handlerMethod.getMethodAnnotation(RequireRole.class);
        if (requireRole == null) {
            requireRole = handlerMethod.getBeanType().getAnnotation(RequireRole.class);
        }
        String pattern = String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        boolean userPrefix = under(pattern, "/v2/user");
        boolean sharedUserPrefix = under(pattern, "/v2/v1/user");
        boolean consultantPrefix = under(pattern, "/v2/cons");
        if (requireRole == null && !userPrefix && !sharedUserPrefix && !consultantPrefix) {
            return true; // public endpoint
        }

        // Use Spring's matched pattern, not the raw URI: encoded paths must not choose a weaker policy.
        Set<String> roles = requireRole == null ? new LinkedHashSet<>()
                : new LinkedHashSet<>(Arrays.asList(requireRole.value()));
        if (userPrefix) roles = Set.of(Role.USER);
        else if (sharedUserPrefix) roles = Set.of(Role.USER, Role.CONSULTANT);
        else if (consultantPrefix) roles = Set.of(Role.CONSULTANT);

        if (jwtAuthFilter != null && (userPrefix || sharedUserPrefix || consultantPrefix
                || under(pattern, "/v2/admin"))) {
            String token = userPrefix ? request.getHeader("vm-user-auth") : request.getHeader("authorization");
            if (!userPrefix && !under(pattern, "/v2/admin") && (token == null || token.isEmpty())) {
                token = request.getHeader("vm-user-auth");
            }
            if (!userPrefix && !consultantPrefix && token != null) {
                String[] parts = token.split(" ", -1);
                token = parts.length > 1 && !parts[1].isEmpty() ? parts[1] : parts[0];
            }
            jwtAuthFilter.authenticate(request, token);
        }

        AuthPrincipal principal = (AuthPrincipal) request.getAttribute(JwtAuthFilter.PRINCIPAL_ATTR);

        if (principal == null) {
            String err = (String) request.getAttribute(JwtAuthFilter.AUTH_ERROR_ATTR);
            if ("invalid".equals(err)) {
                write(response, HttpServletResponse.SC_UNAUTHORIZED, "Invalid token");
            } else {
                write(response, HttpServletResponse.SC_OK, "Authorization token required");
            }
            return false;
        }

        if (revocationService != null && revocationService.isRevoked(principal)) {
            write(response, HttpServletResponse.SC_UNAUTHORIZED, "Invalid token");
            return false;
        }

        boolean allowed = principal.getRole() != null && roles.contains(principal.getRole());
        if (!allowed) {
            write(response, HttpServletResponse.SC_OK, "Invalid token");
            return false;
        }

        // Node middleware verifies both the JWT and the current Mongo account. A valid token for a
        // deleted/disabled/missing account must not enter a controller.
        var authDocument = authUserService.loadForHttp(principal);
        if (authDocument == null) {
            String message = consultantPrefix || (!sharedUserPrefix && Role.CONSULTANT.equals(principal.getRole()))
                    ? "Consultant not found" : "User not found";
            write(response, HttpServletResponse.SC_OK, message);
            return false;
        }
        if (principal.getTokenVersion() != null
                && !authUserService.tokenVersionValid(principal, authDocument)) {
            write(response, HttpServletResponse.SC_UNAUTHORIZED, "Invalid token");
            return false;
        }
        request.setAttribute(AuthUserService.AUTH_DOCUMENT_ATTR, authDocument);
        return true;
    }

    private void write(HttpServletResponse response, int status, String message) throws Exception {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(mapper.writeValueAsString(Map.of("success", false, "message", message)));
    }

    private boolean under(String pattern, String prefix) {
        return pattern.equals(prefix) || pattern.startsWith(prefix + "/");
    }
}
