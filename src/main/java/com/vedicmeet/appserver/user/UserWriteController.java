package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import com.vedicmeet.appserver.web.JoiValidation;
import org.bson.Document;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of the write/compute routes under Node modules/user/index.js (mounted at BOTH /api/user and
 * /api/v1/user -> /v2/user and /v2/v1/user after the gateway /api->/v2 rewrite). Role is pinned to
 * USER. Every route that mutates carries {@code @MigrationWrite} (default OFF).
 *
 * ENVELOPE: all index.js handlers use the standard {code,success,message,result} shape and a
 * {@code res.status(500).json({code:500,...,result:{}})} catch, so success renders HTTP 200 via
 * ApiResponse and failures render HTTP 500 — mirrored with {@code ResponseEntity<ApiResponse<?>>}
 * (see MobilePaymentController). The user.js /update variant is the ONLY exception: its catch uses
 * {@code res.json} (HTTP 200), so it returns a bare ApiResponse like UserController.update.
 *
 * THREE DEAD ROUTES: /upload_media, /decline_call and /save/community/message reference symbols that
 * are undefined in Node, so they ALWAYS throw and ALWAYS return HTTP 500 with the exact TypeError
 * message. They are ported as hard-coded 500s — no write, no {@code @MigrationWrite}.
 */
@RestController
@RequestMapping({"/v2/user", "/v2/v1/user"})
public class UserWriteController {

    private final AuthUserService authUserService;
    private final UserWriteService service;
    private final UserProfileService profileService;
    private final CryptoService cryptoService;
    private final MediaUploadService mediaUploadService;
    private final UserReadsService userReadsService;

    public UserWriteController(AuthUserService authUserService, UserWriteService service,
                              UserProfileService profileService, CryptoService cryptoService,
                              MediaUploadService mediaUploadService, UserReadsService userReadsService) {
        this.authUserService = authUserService;
        this.service = service;
        this.profileService = profileService;
        this.cryptoService = cryptoService;
        this.mediaUploadService = mediaUploadService;
        this.userReadsService = userReadsService;
    }

    /**
     * POST /upload_media — DEAD ROUTE.
     * FAITHFUL(node-bug): UserService.uploadMedia is undefined in Node (never defined); the route always
     * throws TypeError and returns HTTP 500. Ref modules/user/index.js:255.
     */
    @PostMapping("/upload_media")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> uploadMedia() {
        return dead("UserService.uploadMedia is not a function");
    }

    /**
     * POST /add-review — WRITE (review_and_ratings + 2 notifications). Gated @MigrationWrite.
     * Node passes req.body directly (validateRequest validates but does not reassign the body).
     */
    @PostMapping("/add-review")
    @MigrationWrite
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> addReview(@CurrentUser AuthPrincipal principal,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            Document result = service.addReviewAndRating(nonNull(body), user);
            return ResponseEntity.ok(ApiResponse.ok("Review added successfully", result));
        } catch (RuntimeException error) {
            return fail500(error);
        }
    }

    /**
     * POST /review — READ only (ratingAndReviewList just aggregates), so NOT gated. Node keeps it POST.
     */
    @PostMapping("/review")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> review(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(ApiResponse.ok("Review list fetched successfully",
                    service.ratingAndReviewList(nonNull(body))));
        } catch (RuntimeException error) {
            return fail500(error);
        }
    }

    /**
     * POST /save/community/message — DEAD ROUTE.
     * FAITHFUL(node-bug): models.chatMessage is not exported (index.js:8 -> undefined), so
     * chatMessage.findByIdAndUpdate throws TypeError and the route always returns HTTP 500.
     * Ref modules/user/index.js:337.
     */
    @PostMapping("/save/community/message")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> saveCommunityMessage(
            @RequestBody(required = false) Map<String, Object> body) {
        // Node runs validateRequest(communityMessageSaveSchema) BEFORE the dead handler: a bad
        // request is rejected with HTTP 400; a valid request still hits the undefined-symbol 500.
        JoiValidation.requireString(body, "chatMessageId");
        JoiValidation.requireBoolean(body, "isSaved");
        return dead("Cannot read properties of undefined (reading 'findByIdAndUpdate')");
    }

    /** POST /checkNumber — READ. */
    @PostMapping("/checkNumber")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> checkNumber(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(ApiResponse.ok("Number checked successfully",
                    service.checkNumber(nonNull(body))));
        } catch (RuntimeException error) {
            return fail500(error);
        }
    }

    /** POST /community_member — READ. */
    @PostMapping("/community_member")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> communityMember(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(ApiResponse.ok("Community member fetched successfully",
                    service.communityMember(nonNull(body))));
        } catch (RuntimeException error) {
            return fail500(error);
        }
    }

    /**
     * GET /decline_call — DEAD ROUTE.
     * FAITHFUL(node-bug): UserService.declineCall is undefined in Node (never defined); the route always
     * throws TypeError and returns HTTP 500. Ref modules/user/index.js:395.
     */
    @GetMapping("/decline_call")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> declineCall() {
        return dead("UserService.declineCall is not a function");
    }

    /**
     * POST /send-user-notification — WRITE (notifications, best-effort). Gated @MigrationWrite.
     * FAITHFUL(node-bug): a plain message with no matching template NPEs inside the service (the
     * template.body assignment runs before the null check) and renders HTTP 500.
     */
    @PostMapping("/send-user-notification")
    @MigrationWrite
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> sendUserNotification(@CurrentUser AuthPrincipal principal,
                                                               @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            return ResponseEntity.ok(ApiResponse.ok("User notification sent successfully",
                    service.sendUserNotification(nonNull(body), user)));
        } catch (RuntimeException error) {
            return fail500(error);
        }
    }

    /**
     * PUT /user/update — the modules/user/user.js variant (mounted at /user/user/update). Calls
     * UserService.update (NOT updateUser) and, uniquely, its catch uses res.json (HTTP 200), so this
     * returns a bare ApiResponse like UserController.update. Multipart: reqData (encrypted) + optional
     * profileImage. Gated @MigrationWrite.
     *
     * NOTE(port-decision): we decrypt reqData (consistent with the index.js /update port) rather than
     * replicating Node's validateRequest-no-reassign quirk, where req.body would be $set verbatim.
     */
    @PutMapping(value = "/user/update", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @MigrationWrite
    @RequireRole(Role.USER)
    public ApiResponse<?> userUpdate(@CurrentUser AuthPrincipal principal,
                                     @RequestParam(required = false) String reqData,
                                     @RequestPart(required = false) MultipartFile profileImage) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> input = (reqData != null && !reqData.isEmpty())
                    ? cryptoService.decryptToMap(reqData) : new LinkedHashMap<>();
            String imageUrl = (profileImage != null && !profileImage.isEmpty())
                    ? mediaUploadService.upload(profileImage, "user") : null;
            Document result = profileService.update(input, user, imageUrl);
            return ApiResponse.ok("User updated successfully", result);
        } catch (Exception error) {
            // FAITHFUL(node-envelope): user.js catch uses res.json (HTTP 200) with the standard body.
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * POST /applied_coupon — WRITE (applied_coupons insert). Gated @MigrationWrite.
     * Node runs checkUserHaveMembership BEFORE the handler, so req.user is enriched
     * (isMembership/planType/discountPercentage/walletTransactionId/consultantId) first; we mirror
     * that with enrichMembership(user) before couponApplied. Ref modules/user/index.js:233.
     */
    @PostMapping("/applied_coupon")
    @MigrationWrite
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> appliedCoupon(@CurrentUser AuthPrincipal principal,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            userReadsService.enrichMembership(user);
            Document result = service.couponApplied(nonNull(body), user);
            return ResponseEntity.ok(ApiResponse.ok("Coupon applied successfully", result));
        } catch (RuntimeException error) {
            return fail500(error);
        }
    }

    /**
     * PUT /save_amount_membership — DEAD ROUTE.
     * FAITHFUL(node-bug): UserService.saveAmount is undefined in Node (the class only defines
     * savedAmount at user.js:6762), so the handler always throws TypeError and returns HTTP 500. No
     * write is reached, so it is ungated. Ref modules/user/index.js:310.
     */
    @PutMapping("/save_amount_membership")
    @RequireRole(Role.USER)
    public ResponseEntity<ApiResponse<?>> saveAmountMembership(
            @RequestBody(required = false) Map<String, Object> body) {
        // Node runs validateRequest(saveAmountSchema) BEFORE the dead handler: a bad request is
        // rejected with HTTP 400; a valid request still hits the undefined-symbol 500.
        JoiValidation.requireInteger(body, "savedAmount");
        return dead("UserService.saveAmount is not a function");
    }

    private static Map<String, Object> nonNull(Map<String, Object> body) {
        return body != null ? body : new LinkedHashMap<>();
    }

    private ResponseEntity<ApiResponse<?>> dead(String message) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiResponse<>(false, 500, message, new LinkedHashMap<>()));
    }

    private ResponseEntity<ApiResponse<?>> fail500(RuntimeException error) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiResponse<>(false, 500, error.getMessage(), new LinkedHashMap<>()));
    }
}
