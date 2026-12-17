package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.discovery.ConsultantListService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of the read routes under Node modules/user/cons.js (mounted at /user/cons):
 *   GET  /cons/get-single        -> RAW {success,data} envelope
 *   GET  /cons/available-coupon  -> RAW {success,data} envelope
 *   POST /cons/consultant_list   -> standard {code,success,message,result}; second mount of the
 *                                   discovery consultantList (ConsultantListService)
 *   GET  /cons/consultant_leave_a_message -> write-hybrid (RAW {success,data}); gated @MigrationWrite
 *
 * Node mounts the user module at BOTH /api/user (userAuthMiddleware, USER) and /api/v1/user; after the
 * gateway /api->/v2 rewrite these are /v2/user and /v2/v1/user, so both base paths are exposed. Role is
 * pinned to USER, matching UserSeedController / UserReadsController.
 *
 * FAITHFUL(node-envelope): get-single / available-coupon return the raw {success, data} shape (and, on
 * catch, {success:false, message:'Internal server error'}) — NOT the standard envelope. consultant_list
 * keeps the standard envelope with the HTTP-500 {code:500, success:false, message, result:{}} catch body.
 *
 * GET /cons/consultant_leave_a_message is delegated to {@link UserConsWriteService}: it performs mapping
 * writes, an external chat-server call and an FCM push, so it is gated with {@code @MigrationWrite} and
 * (like get-single) returns the raw envelope, with Node's generic catch rendering
 * {success:false, message:'Internal server error'}.
 */
@RestController
@RequestMapping({"/v2/user/cons", "/v2/v1/user/cons"})
public class UserConsController {

    private final UserConsService service;
    private final UserConsWriteService writeService;
    private final ConsultantListService consultantListService;
    private final AuthUserService authUserService;

    public UserConsController(UserConsService service,
                              UserConsWriteService writeService,
                              ConsultantListService consultantListService,
                              AuthUserService authUserService) {
        this.service = service;
        this.writeService = writeService;
        this.consultantListService = consultantListService;
        this.authUserService = authUserService;
    }

    @GetMapping("/get-single")
    @RequireRole(Role.USER)
    public Map<String, Object> getSingle(@CurrentUser AuthPrincipal principal,
                                         @RequestParam(required = false) String id) {
        try {
            Document user = authUserService.load(principal);
            return okData(service.getSingle(id, user));
        } catch (Exception error) {
            return fail("Internal server error");
        }
    }

    @GetMapping("/available-coupon")
    @RequireRole(Role.USER)
    public Map<String, Object> availableCoupon(@CurrentUser AuthPrincipal principal) {
        try {
            Document user = authUserService.load(principal);
            return okData(service.availableCoupon(user));
        } catch (Exception error) {
            return fail("Internal server error");
        }
    }

    @PostMapping("/consultant_list")
    @RequireRole(Role.USER)
    public ApiResponse<?> consultantList(@CurrentUser AuthPrincipal principal,
                                         @RequestHeader(name = "app-device-language", required = false) String appLang,
                                         @RequestBody(required = false) Map<String, Object> body) {
        try {
            // FAITHFUL(node): cons.js passes req.body DIRECTLY (no reqData decryption) with the
            // app-device-language header merged in, and user=req.user (raw — this route has no
            // checkUserHaveMembership middleware, so membership is NOT enriched before the call).
            Map<String, Object> input = new LinkedHashMap<>();
            if (body != null) input.putAll(body);
            input.put("language", (appLang == null || appLang.isEmpty()) ? "en" : appLang);
            Document user = authUserService.load(principal);
            Map<String, Object> result = consultantListService.consultantList(input, user);
            return ApiResponse.ok("Consultant list fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    @GetMapping("/consultant_leave_a_message")
    @MigrationWrite
    @RequireRole(Role.USER)
    public Map<String, Object> consultantLeaveAMessage(@CurrentUser AuthPrincipal principal,
                                                       @RequestParam(required = false) String consultantId,
                                                       @RequestParam(required = false) String isLeaveAMessage) {
        try {
            // FAITHFUL(node): both params come from req.query; isLeaveAMessage stays a raw string so the
            // JS loose-equality push guard is reproduced inside the service.
            Document user = authUserService.load(principal);
            return writeService.consultantLeaveAMessage(user, consultantId, isLeaveAMessage);
        } catch (Exception error) {
            return fail("Internal server error");
        }
    }

    /**
     * PUT /cons/relation-action — follow/unfollow upsert on user_cons_rels. FAITHFUL(node-envelope):
     * raw {success,data} shape with the generic {success:false,message:'Internal server error'} catch.
     * Gated @MigrationWrite (default OFF). Node passes req.body directly (no reqData decryption).
     */
    @PutMapping("/relation-action")
    @MigrationWrite
    @RequireRole(Role.USER)
    public Map<String, Object> relationAction(@CurrentUser AuthPrincipal principal,
                                             @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> input = body != null ? body : new LinkedHashMap<>();
            return okData(writeService.relationAction(input, user));
        } catch (Exception error) {
            return fail("Internal server error");
        }
    }

    /**
     * POST /cons/feedback — creates a consultancy feedback. FAITHFUL(node-envelope): raw {success,data}
     * with the generic 'Internal server error' catch (the unguarded waitlist lookup NPEs into it when the
     * waitlist is missing). Gated @MigrationWrite (default OFF). Node passes req.body directly.
     */
    @PostMapping("/feedback")
    @MigrationWrite
    @RequireRole(Role.USER)
    public Map<String, Object> feedback(@CurrentUser AuthPrincipal principal,
                                       @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> input = body != null ? body : new LinkedHashMap<>();
            return okData(writeService.feedback(input, user));
        } catch (Exception error) {
            return fail("Internal server error");
        }
    }

    private Map<String, Object> okData(Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("data", data);
        return m;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", message);
        return m;
    }
}
