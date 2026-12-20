package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.security.TokenRevocationService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.ecommerce.EcommerceValues.id;

/**
 * Node modules/ecommerce.js GET /delivery-options, GET and POST /addresses (mounted behind
 * optionalAuthorization, so a guest is allowed and simply has no addresses). Same envelope as the
 * rest of the store: HTTP 200 with code 200, or code 500 and an empty list on failure.
 */
@RestController
@RequestMapping("/v2/v1/ecommerce")
@MigrationWrite
public class EcommerceAddressController {

    private final EcommerceAddressService service;
    private final AuthUserService users;
    private final TokenRevocationService revoked;

    public EcommerceAddressController(EcommerceAddressService service, AuthUserService users,
                                      TokenRevocationService revoked) {
        this.service = service;
        this.users = users;
        this.revoked = revoked;
    }

    @GetMapping("/delivery-options")
    public Map<String, Object> deliveryOptions() {
        try {
            return ok("Delivery options fetched", service.listDeliveryOptions());
        } catch (RuntimeException error) {
            return fail(error);
        }
    }

    @GetMapping("/addresses")
    public Map<String, Object> addresses(@CurrentUser AuthPrincipal principal) {
        try {
            return ok("Addresses fetched", service.listAddresses(actor(principal)));
        } catch (RuntimeException error) {
            return fail(error);
        }
    }

    @PostMapping("/addresses")
    public Map<String, Object> save(@CurrentUser AuthPrincipal principal,
                                    @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> input = new LinkedHashMap<>(body == null ? Map.of() : body);
            // Node: userId = req.user._id || input.userId, but this only trusts the token (as the cart does)
            input.remove("userId");
            return ok("Address saved", service.saveAddress(input, actor(principal)));
        } catch (RuntimeException error) {
            return fail(error);
        }
    }

    private ObjectId actor(AuthPrincipal principal) {
        try {
            if (principal == null || !List.of(Role.USER, Role.CONSULTANT).contains(principal.getRole())
                    || revoked.isRevoked(principal)) return null;
            Document row = users.loadForHttp(principal);
            if (row == null || id(row.get("_id")) == null
                    || principal.getTokenVersion() != null && !users.tokenVersionValid(principal, row)) return null;
            return id(row.get("_id"));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Map<String, Object> ok(String message, Object result) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("success", true);
        out.put("message", message);
        out.put("result", result);
        return out;
    }

    private static Map<String, Object> fail(RuntimeException error) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 500);
        out.put("success", false);
        out.put("message", error.getMessage());
        out.put("result", new ArrayList<>());
        return out;
    }
}
