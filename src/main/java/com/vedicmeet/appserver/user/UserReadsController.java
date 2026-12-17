package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import com.vedicmeet.appserver.web.JoiValidation;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;

/**
 * Port of the clean user-app read routes from Node modules/user/index.js:
 *   GET /guide_me            -> UserService.guideMe(req.body, req.user)
 *   GET /strings_per_service -> UserService.stringsPerService(req.query, req.user)
 *   GET /membership          -> checkUserHaveMembership + UserService.getMembershipDetails(req.user, req.query)
 *   GET /coupon              -> validate(couponListSchema) + UserService.coupponPromocodeList(req.query, req.user)
 *
 * Node mounts the user module at BOTH /api/user (userAuthMiddleware, USER) and /api/v1/user
 * (authorization, USER|CONSULTANT); after the gateway /api->/v2 rewrite these become /v2/user and
 * /v2/v1/user, so both base paths are exposed. Role is pinned to USER (the path the mobile apps use);
 * the /v2/v1/user alias is intentionally no looser, matching UserSeedController.
 *
 * Every route returns the standard {code, success, message, result} envelope and, on catch, the Node
 * HTTP-500 body {code:500, success:false, message:error.message, result:{}} — reproduced exactly.
 */
@RestController
@RequestMapping({"/v2/user", "/v2/v1/user"})
public class UserReadsController {

    private final UserReadsService service;
    private final AuthUserService authUserService;

    public UserReadsController(UserReadsService service, AuthUserService authUserService) {
        this.service = service;
        this.authUserService = authUserService;
    }

    @GetMapping("/guide_me")
    @RequireRole(Role.USER)
    public ApiResponse<?> guideMe(@CurrentUser AuthPrincipal principal) {
        try {
            Document user = authUserService.load(principal);
            return ApiResponse.ok("Guide me content fetched successfully", service.guideMe(user));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    @GetMapping("/strings_per_service")
    @RequireRole(Role.USER)
    public ApiResponse<?> stringsPerService(@CurrentUser AuthPrincipal principal,
                                            @RequestParam(name = "service", required = false) String serviceParam) {
        try {
            Document user = authUserService.load(principal);
            // Node reads req.query.service; bound explicitly since `service` is the injected field name.
            return ApiResponse.ok("Guide me content fetched successfully",
                    service.stringsPerService(serviceParam, user));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    @GetMapping("/membership")
    @RequireRole(Role.USER)
    public ApiResponse<?> membership(@CurrentUser AuthPrincipal principal,
                                     @RequestParam(required = false) String checkFor) {
        try {
            Document user = authUserService.load(principal);
            // Node runs checkUserHaveMembership before the handler; it enriches req.user in place.
            service.enrichMembership(user);
            return ApiResponse.ok("Membership data and list fetched successfully",
                    service.getMembershipDetails(user, checkFor));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    @GetMapping("/coupon")
    @RequireRole(Role.USER)
    public ApiResponse<?> coupon(@CurrentUser AuthPrincipal principal,
                                 @RequestParam(required = false) String couponType,
                                 @RequestParam(required = false) String page,
                                 @RequestParam(required = false) String limit) {
        // Port of validators.validateRequest(couponListSchema): couponType is required and must be
        // one of [COUPON, PROMOCODE, OFFERS]. Matches Node's HTTP 400 {code,success,message,result:[]}.
        JoiValidation.requireEnumParam("couponType", couponType, "COUPON", "PROMOCODE", "OFFERS");
        try {
            Document user = authUserService.load(principal);
            int pageNum = (page == null || page.isEmpty()) ? 1 : Integer.parseInt(page);
            int limitNum = (limit == null || limit.isEmpty()) ? 10 : Integer.parseInt(limit);
            return ApiResponse.ok("Coupon list fetched successfully",
                    service.coupponPromocodeList(pageNum, limitNum, couponType, user));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }
}
