package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import org.bson.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

/**
 * Consultant routes that Node has intentionally COMMENTED OUT (disabled) in source but that still have a
 * real backing service. Node stays the source of truth for what is reachable, so Java refuses to expose a
 * route Node has disabled: this controller is registered ONLY when
 * {@code vedicmeet.compat.legacy-disabled-routes.enabled=true} (default false). With the flag off the bean
 * is never created, so {@code PUT /v2/v1/cons/phone_update} returns 404 — matching Node, where
 * {@code consultant.js:219} has the route commented out.
 *
 * <p>The single route here is a faithful, behaviour-preserving port, kept so the route can be restored by
 * flipping one flag instead of re-implementing it. It stays {@code @MigrationWrite}-gated regardless, so
 * even when the flag is on the write is still blocked until migration writes are enabled.</p>
 */
@RestController
@RequestMapping("/v2/v1/cons")
@ConditionalOnProperty(name = "vedicmeet.compat.legacy-disabled-routes.enabled", havingValue = "true")
public class ConsultantLegacyDisabledController {

    private final AuthUserService users;
    private final ConsultantMobileWriteService writes;

    public ConsultantLegacyDisabledController(AuthUserService users, ConsultantMobileWriteService writes) {
        this.users = users;
        this.writes = writes;
    }

    /**
     * PUT /phone_update — faithful port of the commented-out Node route {@code consultant.js:219}, served on
     * Node's {@code /v1/cons} mount -&gt; Java {@code /v2/v1/cons}. Preserves the Node {@code $set} typo
     * {@code secondaryuMobileVerify:true} and the {@code "Sucess"} envelope message. Disabled by default by
     * BOTH the class-level compat flag (route absent) and {@code @MigrationWrite} (write blocked). The app
     * calls {@code PUT /v1/cons/phone_update}; cons prefixes are disjoint in Node, so this is served on
     * {@code /v2/v1/cons} only.
     */
    @PutMapping("/phone_update")
    @RequireRole(Role.CONSULTANT)
    @MigrationWrite
    public ApiResponse<?> phoneUpdate(@CurrentUser AuthPrincipal principal,
                                      @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> input = map(body);
        String mobile = text(input.get("mobile"));
        String countryCode = input.get("countryCode") == null ? null : text(input.get("countryCode"));
        return read("Sucess", () -> writes.updateSecondaryPhoneNumber(actor(principal), mobile, countryCode));
    }

    private Document actor(AuthPrincipal principal) {
        Document actor = users.load(principal);
        if (actor == null) throw new IllegalStateException("Invalid token");
        return actor;
    }

    private ApiResponse<?> read(String message, Work work) {
        try { return ApiResponse.ok(message, work.run()); }
        catch (RuntimeException failure) { return fail(failure); }
    }

    private ApiResponse<?> fail(RuntimeException failure) {
        return new ApiResponse<>(false, 500,
                failure.getMessage() == null ? "Internal server error" : failure.getMessage(), null);
    }
    private Map<String, Object> map(Map<String, Object> value) { return value == null ? Collections.emptyMap() : value; }
    private String text(Object value) { return value == null ? "" : String.valueOf(value); }
    @FunctionalInterface private interface Work { Object run(); }
}
