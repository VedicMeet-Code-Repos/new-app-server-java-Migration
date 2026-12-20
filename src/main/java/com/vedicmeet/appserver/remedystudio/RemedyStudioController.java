package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.str;

/** Node {@code rest-apis/modules/remedy-studio.js}, mounted at /v1/remedy-studio behind {@code authorization}. */
@RestController
@RequestMapping("/v2/v1/remedy-studio")
@RequireRole({Role.USER, Role.CONSULTANT})
public class RemedyStudioController {
    private final RemedyCatalogService catalog;
    private final RemedySuggestionService suggestions;
    private final RemedyOrderService orders;
    private final AuthUserService users;

    public RemedyStudioController(RemedyCatalogService catalog, RemedySuggestionService suggestions,
                                  RemedyOrderService orders, AuthUserService users) {
        this.catalog = catalog;
        this.suggestions = suggestions;
        this.orders = orders;
        this.users = users;
    }

    @GetMapping("/storefront")
    public Map<String, Object> storefront(@RequestParam Map<String, String> query) {
        return run("Remedy studio storefront fetched successfully", () -> catalog.userStorefront(
                query.getOrDefault("typeId", ""), query.getOrDefault("categoryId", ""), query.getOrDefault("search", "")));
    }

    @GetMapping("/performers")
    public Map<String, Object> performers(@RequestParam Map<String, String> query) {
        return run("Performers fetched successfully", () -> catalog.categoryPerformers(
                query.getOrDefault("categoryId", ""), query.getOrDefault("search", ""), ""));
    }

    @GetMapping("/service/{id}")
    public Map<String, Object> service(@PathVariable String id, @CurrentUser AuthPrincipal principal,
                                       @RequestParam Map<String, String> query) {
        return run("Service detail fetched successfully", () -> catalog.userServiceDetail(id,
                query.getOrDefault("suggestionId", ""), query.getOrDefault("itemId", ""), actor(principal).get("_id")));
    }

    @GetMapping("/suggested") @MigrationWrite
    public Map<String, Object> suggested(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> query) {
        return run("Suggested remedies fetched successfully", () -> suggestions.userSuggested(actor(principal).get("_id"), new java.util.HashMap<String, Object>(query)));
    }

    @GetMapping("/my-remedies") @MigrationWrite
    public Map<String, Object> myRemedies(@CurrentUser AuthPrincipal principal) {
        return run("Purchased remedies fetched successfully", () -> orders.userMyRemedies(actor(principal).get("_id")));
    }

    @GetMapping("/service-orders") @MigrationWrite
    public Map<String, Object> serviceOrders(@CurrentUser AuthPrincipal principal) {
        return run("Service orders fetched successfully", () -> orders.userServiceOrders(actor(principal).get("_id")));
    }

    @PostMapping("/service-orders/quote")
    public Map<String, Object> quote(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body) {
        return run("Service order quote ready", () -> orders.buildQuote(actor(principal), RemedyOrderService.Input.from(map(body)), false));
    }

    @PostMapping("/service-orders/claim-free") @MigrationWrite
    public Map<String, Object> claimFreeOrder(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body) {
        return claimFree(principal, body, "Service added to My Remedies");
    }

    @PostMapping("/claim-free") @MigrationWrite
    public Map<String, Object> claimFreeLegacy(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body) {
        return claimFree(principal, body, "Remedy added to My Remedies");
    }

    private Map<String, Object> claimFree(AuthPrincipal principal, Map<String, Object> body, String message) {
        try {
            Map<String, Object> result = orders.claimFreeServiceOrder(actor(principal), RemedyOrderService.Input.from(map(body)));
            return RemedyResponses.ok(Boolean.TRUE.equals(result.get("alreadyPurchased")) ? "Already purchased" : message, result, false);
        } catch (RuntimeException error) {
            return RemedyResponses.userFail(error);
        }
    }

    @PostMapping("/service-orders/payment/wallet") @MigrationWrite
    public Map<String, Object> wallet(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body) {
        return run("Paid with wallet coins. Service booked successfully",
                () -> orders.payWithWallet(actor(principal), RemedyOrderService.Input.from(map(body))));
    }

    @PostMapping("/service-orders/payment/initiate") @MigrationWrite
    public Map<String, Object> initiate(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        Map<String, Object> b = map(body);
        return run("Service payment initiated successfully", () -> orders.initiateOnlinePayment(actor(principal), token(request),
                RemedyStudioSupport.first2(b.get("gateway"), b.get("paymentGateway")), RemedyOrderService.Input.from(b)));
    }

    @PostMapping("/service-orders/payment/confirm") @MigrationWrite
    public Map<String, Object> confirm(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body,
                                       HttpServletRequest request) {
        return run("Service payment confirmed and booked successfully",
                () -> orders.confirmOnlinePayment(actor(principal), token(request), map(body)));
    }

    @PostMapping("/service-orders/payment/fail") @MigrationWrite
    public Map<String, Object> fail(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        return run("Service payment failure recorded", () -> orders.failOnlinePayment(actor(principal), token(request), map(body)));
    }

    @PostMapping("/service-orders/{id}/ensure-thread") @MigrationWrite
    public Map<String, Object> ensureThread(@PathVariable String id, @CurrentUser AuthPrincipal principal,
                                            @RequestBody(required = false) Map<String, Object> body,
                                            @RequestParam Map<String, String> query) {
        Map<String, Object> b = map(body);
        return run("Remedy session thread ready", () -> orders.ensureUserServiceOrderThread(actor(principal).get("_id"),
                "legacy".equals(id) ? "" : id, str(RemedyStudioSupport.first2(b.get("suggestionId"), query.get("suggestionId"))),
                str(RemedyStudioSupport.first2(b.get("itemId"), query.get("itemId")))));
    }

    @GetMapping("/service-orders/{id}/session") @MigrationWrite
    public Map<String, Object> session(@PathVariable String id, @CurrentUser AuthPrincipal principal,
                                       @RequestParam Map<String, String> query) {
        return run("Remedy session state fetched", () -> orders.ensureUserServiceOrderThread(actor(principal).get("_id"),
                "legacy".equals(id) ? "" : id, query.getOrDefault("suggestionId", ""), query.getOrDefault("itemId", "")));
    }

    // ---- plumbing -----------------------------------------------------------------------------------------

    private Document actor(AuthPrincipal principal) {
        Document actor = users.load(principal);
        if (actor == null) throw new RemedyFailure("USER_NOT_FOUND");
        return actor;
    }

    /** getUserToken: the second token of "Bearer x" (or the raw value) from vm-user-auth, else authorization. */
    static String token(HttpServletRequest request) {
        String raw = request.getHeader("vm-user-auth");
        if (raw == null || raw.isEmpty()) raw = request.getHeader("authorization");
        if (raw == null) raw = "";
        String[] parts = raw.trim().split("\\s+");
        return parts.length > 1 ? parts[1] : parts[0];
    }

    private static Map<String, Object> map(Map<String, Object> body) {
        return body == null ? new LinkedHashMap<>() : body;
    }

    private Map<String, Object> run(String message, Supplier<Object> work) {
        try {
            return RemedyResponses.ok(message, work.get(), false);
        } catch (RuntimeException error) {
            return RemedyResponses.userFail(error);
        }
    }
}
