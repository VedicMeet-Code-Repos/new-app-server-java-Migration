package com.vedicmeet.appserver.banner;

import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import com.vedicmeet.appserver.web.JoiValidation;
import jakarta.servlet.http.HttpServletResponse;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

/**
 * Port of Node modules/banner.js `GET /v1/banner` (authed via `authorization` =
 * user OR consultant). Language comes from the `app-device-language` header (default
 * `en`), userType from the query, exactly as Node. Same success/error envelopes.
 *
 * Only the consultant branch writes (boost state in consultant_boosts), so only that
 * branch follows the migration write switch. The user branch is a read and stays on with
 * writes off: it feeds the user app's whole Home screen (banners, consultant strip,
 * intro video, reviews, explore preview).
 */
@RestController
@RequestMapping("/v2/v1/banner")
public class BannerController {

    static final String WRITE_HEADER = "X-VedicMeet-Migration-Write";

    private final BannerService bannerService;
    private final AuthUserService authUserService;
    private final boolean writesEnabled;

    public BannerController(BannerService bannerService, AuthUserService authUserService,
                            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writesEnabled) {
        this.bannerService = bannerService;
        this.authUserService = authUserService;
        this.writesEnabled = writesEnabled;
    }

    @GetMapping
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> home(@CurrentUser AuthPrincipal principal,
                               @RequestParam(name = "userType", required = false) String userType,
                               @RequestHeader(name = "app-device-language", required = false) String appDeviceLanguage,
                               HttpServletResponse response) {
        // Node validateRequest(BannerValidator.ListSchema): userType required, "user" or "cons" -> HTTP 400.
        JoiValidation.requireEnumParam("userType", userType, "user", "cons");
        if ("cons".equals(userType) && !writesEnabled) {
            // Same answer MigrationWriteInterceptor gives for a gated route.
            response.setHeader(WRITE_HEADER, "disabled");
            return ApiResponse.fail("Migration write route is disabled");
        }
        try {
            String language = (appDeviceLanguage == null || appDeviceLanguage.isEmpty()) ? "en" : appDeviceLanguage;
            Document user = authUserService.load(principal);
            Map<String, Object> result = bannerService.home(userType, language, user);
            return ApiResponse.ok("Banner list fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }
}
