package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node modules/user/seed.js user-app seed reads. Node mounts the user module at BOTH
 * /api/user (userAuthMiddleware, USER) and /api/v1/user (authorization, USER|CONSULTANT); after
 * the gateway /api->/v2 rewrite these are /v2/user and /v2/v1/user, so both base paths are exposed.
 * Role is USER (the path the mobile apps use); the /v2/v1/user alias is intentionally no looser.
 *
 * FAITHFUL(node-envelope): these routes return {success, data, message} (NOT the standard
 * {code, success, message, result}); reproduced raw below.
 */
@RestController
@RequestMapping({"/v2/user/seed", "/v2/v1/user/seed"})
public class UserSeedController {

    private final UserSeedService service;
    private final AuthUserService authUserService;

    public UserSeedController(UserSeedService service, AuthUserService authUserService) {
        this.service = service;
        this.authUserService = authUserService;
    }

    /**
     * PUT /device — WRITE on users (device.*). Gated @MigrationWrite (default OFF). Node loads req.user
     * (userAuthMiddleware), so the controller resolves the current user and hands it to the service.
     * FAITHFUL(node-envelope): returns Node's raw {success,data,message}; the generic catch renders
     * {success:false, message:'Internal server error'}.
     */
    @PutMapping("/device")
    @MigrationWrite
    @RequireRole(Role.USER)
    public Map<String, Object> device(@CurrentUser AuthPrincipal principal,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     @RequestHeader(value = "app-language", required = false) String language) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> input = body != null ? body : new LinkedHashMap<>();
            return service.device(input, user, language);
        } catch (Exception error) {
            return fail("Internal server error");
        }
    }

    @GetMapping("/get-seed-data")
    @RequireRole(Role.USER)
    public Map<String, Object> getSeedData(@RequestParam(required = false) String type) {
        // Node: `if (!type)` -> { success:false, message:'Type is required' } (no data field).
        if (type == null || type.isEmpty()) {
            return fail("Type is required");
        }
        try {
            return ok(service.getSeedData(type), "Data fetched successfully");
        } catch (Exception error) {
            // Node: { success:false, message: error?.message || 'Internal server error' }.
            String msg = error.getMessage();
            return fail(msg == null || msg.isEmpty() ? "Internal server error" : msg);
        }
    }

    @GetMapping("/messages")
    @RequireRole(Role.USER)
    public Map<String, Object> messages() {
        try {
            return ok(service.messages(), "Messages fetched successfully");
        } catch (Exception error) {
            // Node: hardcoded 'Internal server error' (does not surface error.message).
            return fail("Internal server error");
        }
    }

    private Map<String, Object> ok(Object data, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("data", data);
        m.put("message", message);
        return m;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", message);
        return m;
    }
}
