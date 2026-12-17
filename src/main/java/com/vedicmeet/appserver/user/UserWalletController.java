package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node modules/user/wallet.js read route (mounted at /user/wallet). Node exposes the module at
 * both /api/user and /api/v1/user, so after the gateway /api->/v2 rewrite the Java paths are
 * /v2/user/wallet and /v2/v1/user/wallet.
 *
 * GET /pending-purchase plus the two money/call-state writes POST /create-order and
 * POST /playstore-review-added are ported. Both writes are double-gated: {@code @MigrationWrite}
 * (global writes OFF) and the service-level {@code vedicmeet.wallet.execution-enabled} switch (default
 * false), so neither Razorpay nor the live call timer is touched until wallet is signed off one-at-a-time.
 * test-verify-payment is excluded (test-only).
 *
 * FAITHFUL(node-envelope): every route returns the RAW {success, ...} shape; the catches mirror Node's
 * bodies exactly — pending-purchase uses 'Error getting pending purchase', while BOTH create-order and
 * playstore-review-added use the (copy-pasted) 'Error creating order' message at HTTP 500.
 */
@RestController
@RequestMapping({"/v2/user/wallet", "/v2/v1/user/wallet"})
public class UserWalletController {

    private final UserWalletService service;
    private final AuthUserService authUserService;

    public UserWalletController(UserWalletService service, AuthUserService authUserService) {
        this.service = service;
        this.authUserService = authUserService;
    }

    @GetMapping("/pending-purchase")
    @MigrationWrite
    @RequireRole(Role.USER)
    public Map<String, Object> pendingPurchase(@CurrentUser AuthPrincipal principal) {
        try {
            Document user = authUserService.load(principal);
            return service.pendingPurchase(user);
        } catch (Exception error) {
            Map<String, Object> fail = new LinkedHashMap<>();
            fail.put("success", false);
            fail.put("message", "Error getting pending purchase");
            fail.put("error", error.getMessage());
            return fail;
        }
    }

    @PostMapping("/create-order")
    @MigrationWrite
    @RequireRole(Role.USER)
    public ResponseEntity<Map<String, Object>> createOrder(@CurrentUser AuthPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> order = service.createOrder(user, body == null ? new LinkedHashMap<>() : body);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", true);
            response.put("message", "Order created successfully");
            response.put("data", order);
            return ResponseEntity.ok(response);
        } catch (Exception error) {
            return ResponseEntity.status(500).body(errorEnvelope(error));
        }
    }

    @PostMapping("/playstore-review-added")
    @MigrationWrite
    @RequireRole(Role.USER)
    public ResponseEntity<Map<String, Object>> playstoreReviewAdded(@CurrentUser AuthPrincipal principal,
            @RequestHeader(name = "platform-type", required = false) String platform) {
        try {
            Document user = authUserService.load(principal);
            return ResponseEntity.ok(service.playstoreReviewAdded(user, platform));
        } catch (Exception error) {
            return ResponseEntity.status(500).body(errorEnvelope(error));
        }
    }

    private static Map<String, Object> errorEnvelope(Exception error) {
        Map<String, Object> fail = new LinkedHashMap<>();
        fail.put("success", false);
        fail.put("message", "Error creating order");
        fail.put("error", error.getMessage());
        return fail;
    }
}
