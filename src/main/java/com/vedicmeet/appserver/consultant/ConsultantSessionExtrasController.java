package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Current Node consultant/session endpoints added after the July migration baseline. */
@RestController
@RequestMapping("/v2/cons/session")
@RequireRole(Role.CONSULTANT)
public class ConsultantSessionExtrasController {
    private final AuthUserService users;
    private final ConsultantDirectCallService direct;
    private final ConsultantStoreCouponService coupons;
    private ConsultantUserStatsService userStats;
    private final boolean sessionsEnabled, directEnabled, couponsEnabled;
    public ConsultantSessionExtrasController(AuthUserService users, ConsultantDirectCallService direct,
            ConsultantStoreCouponService coupons,
            @Value("${vedicmeet.consultant-session.execution-enabled:false}") boolean sessionsEnabled,
            @Value("${vedicmeet.consultant-session.direct-call-enabled:false}") boolean directEnabled,
            @Value("${vedicmeet.consultant-session.store-coupon-enabled:false}") boolean couponsEnabled) {
        this.users = users; this.direct = direct; this.coupons = coupons;
        this.sessionsEnabled = sessionsEnabled; this.directEnabled = directEnabled; this.couponsEnabled = couponsEnabled;
    }
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setUserStats(ConsultantUserStatsService userStats) { this.userStats = userStats; }

    /**
     * Node GET /cons/session/user_stats (554e0d9): per-user relationship tiers and spend for the consultant.
     * A read, so it is not behind the execution switches. Errors use Node next(error) = HTTP 500.
     */
    @GetMapping("/user_stats")
    public ResponseEntity<Map<String, Object>> userStats(@CurrentUser AuthPrincipal principal,
            @RequestParam(required = false) String timeframe, @RequestParam(required = false) String tier,
            @RequestParam(required = false) String sortBy, @RequestParam(required = false) String sortOrder,
            @RequestParam(required = false) String page, @RequestParam(required = false) String limit,
            @RequestParam(required = false) String search) {
        Object id = principal == null ? null : principal.getId();
        if (id == null || !org.bson.types.ObjectId.isValid(String.valueOf(id)) || userStats == null) {
            return ResponseEntity.status(401).body(Map.of("success", false, "message", "Unauthorized"));
        }
        try {
            var query = new ConsultantUserStatsService.Query(timeframe == null ? "all" : timeframe,
                    tier == null ? "all" : tier, sortBy == null ? "recent" : sortBy, sortOrder, page, limit,
                    search == null ? "" : search);
            return ResponseEntity.ok(Map.of("success", true, "data", userStats.userStats(
                    new org.bson.types.ObjectId(String.valueOf(id)), query, java.time.Instant.now())));
        } catch (RuntimeException failure) {
            return ResponseEntity.status(500).body(Map.of("success", false, "message", "Internal server error"));
        }
    }

    @PostMapping("/call_user_now")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> call(@CurrentUser AuthPrincipal principal,
                                                   @RequestBody(required = false) Map<String, Object> input) {
        if (!sessionsEnabled || !directEnabled) return disabled("Java consultant direct call execution is disabled");
        return execute("Call initiated. You will receive an incoming call shortly.", () -> direct.call(actor(principal),
                input == null || input.get("waitlistId") == null ? "" : String.valueOf(input.get("waitlistId"))));
    }
    @PostMapping("/generate_and_share_ecommerce_coupon")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> coupon(@CurrentUser AuthPrincipal principal,
                                                     @RequestBody(required = false) Map<String, Object> input) {
        if (!sessionsEnabled || !couponsEnabled) return disabled("Java consultant store coupon execution is disabled");
        return execute("Coupon generated and shared in chat successfully!", () -> coupons.generate(actor(principal), input));
    }
    private Document actor(AuthPrincipal principal) {
        Document actor = users.load(principal);
        if (actor == null) throw new IllegalArgumentException("Consultant not found");
        return actor;
    }
    private ResponseEntity<Map<String, Object>> execute(String message, Work work) {
        try { return ResponseEntity.ok(Map.of("success", true, "message", message, "data", work.run())); }
        catch (RuntimeException failure) {
            // These two Node routes call next(error); worker.js sends HTTP 500, not the ordinary
            // caught-session HTTP-200 failure contract. No blanket REST-style normalization.
            return ResponseEntity.status(500).body(Map.of("success", false, "message",
                    failure instanceof IllegalArgumentException
                            || failure instanceof com.vedicmeet.appserver.telephony.ExotelGateway.SubmissionFailure
                            ? (failure.getMessage() == null ? "Internal server error" : failure.getMessage())
                            : "Internal server error"));
        }
    }
    private ResponseEntity<Map<String, Object>> disabled(String message) { return ResponseEntity.ok(Map.of("success", false, "message", message)); }
    @FunctionalInterface private interface Work { Object run(); }
}
