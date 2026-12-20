package com.vedicmeet.appserver.content;

import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import com.vedicmeet.appserver.web.JoiValidation;
import com.vedicmeet.appserver.migration.MigrationWrite;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

/**
 * Port of Node modules/explore.js `GET /v1/explore` (authed via `authorization` =
 * user OR consultant). The action/comments/bookmark/counts routes in the Node file
 * are writes or extra reads outside this first slice.
 *
 * Resolves the caller's document (for user._id) via AuthUserService, mirroring how
 * Node's middleware attaches req.user.
 */
@RestController
@RequestMapping("/v2/v1/explore")
public class ExploreController {

    private final ExploreService exploreService;
    private final AuthUserService authUserService;
    private final CryptoService cryptoService;

    public ExploreController(ExploreService exploreService, AuthUserService authUserService,
                             CryptoService cryptoService) {
        this.exploreService = exploreService;
        this.authUserService = authUserService;
        this.cryptoService = cryptoService;
    }

    @GetMapping
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> list(@CurrentUser AuthPrincipal principal,
                               @RequestParam(required = false) Integer page,
                               @RequestParam(required = false) Integer limit,
                               @RequestParam(required = false) String search,
                               @RequestParam(required = false) String exploreId,
                               @RequestParam(required = false) String refresh,
                               @RequestParam(required = false) String following) {
        try {
            Document caller = authUserService.load(principal);
            ObjectId userId = caller == null ? null : caller.getObjectId("_id");
            Map<String, Object> result = exploreService.listExplore(userId, page, limit, search, exploreId,
                    refresh, following);
            return ApiResponse.ok("Explore list fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * GET /comments — Node modules/explore.js L48 (NO validateRequest). Returns getLikesAndComments.
     * FAITHFUL: Node returns the copy-pasted message 'Explore action performed successfully' here.
     */
    @GetMapping("/comments")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> comments(@CurrentUser AuthPrincipal principal,
                                   @RequestParam(required = false) String page,
                                   @RequestParam(required = false) String limit,
                                   @RequestParam(required = false) String type,
                                   @RequestParam(required = false) String exploreId) {
        try {
            Document caller = authUserService.load(principal);
            ObjectId userId = caller == null ? null : caller.getObjectId("_id");
            Map<String, Object> result = exploreService.getLikesAndComments(exploreId, page, limit, type, userId);
            return ApiResponse.ok("Explore action performed successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * GET /bookmark_list — Node L68 validateRequest(bookmarkListSchema): mediaType required,
     * page/limit optional. Returns bookmarkList.
     */
    @GetMapping("/bookmark_list")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> bookmarkList(@CurrentUser AuthPrincipal principal,
                                       @RequestParam(required = false) String mediaType,
                                       @RequestParam(required = false) String page,
                                       @RequestParam(required = false) String limit,
                                       @RequestParam(required = false) String search) {
        JoiValidation.requireStringParam("mediaType", mediaType);
        try {
            Document caller = authUserService.load(principal);
            ObjectId userId = caller == null ? null : caller.getObjectId("_id");
            Map<String, Object> result = exploreService.bookmarkList(userId, page, limit, search, mediaType);
            return ApiResponse.ok("Explore bookmark list fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * GET /counts — Node L91 validateRequest(countSchema): exploreId required. Returns
     * getCommentAndLikesCount. The caller doc is unused by the Node logic but loaded for auth parity.
     */
    @GetMapping("/counts")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> counts(@CurrentUser AuthPrincipal principal,
                                 @RequestParam(required = false) String exploreId) {
        JoiValidation.requireStringParam("exploreId", exploreId);
        try {
            Map<String, Object> result = exploreService.getCommentAndLikesCount(exploreId);
            return ApiResponse.ok("Explore counts fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * PUT /action — write. Node validateRequest(actionSchema) decrypts
     * reqData into the body; we accept an encrypted {@code reqData} field (preferred) or the plain
     * decrypted fields directly.
     */
    @PutMapping("/action")
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> action(@CurrentUser AuthPrincipal principal,
                                 @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> input = body;
        if (body != null && body.get("reqData") instanceof String) {
            try {
                input = cryptoService.decryptToMap((String) body.get("reqData"));
            } catch (Exception e) {
                return new ApiResponse<>(false, 500, "Internal server error during validation",
                        Collections.emptyMap());
            }
        }
        String actionType = JoiValidation.requireEnum(input, "actionType",
                "like", "notIntrest", "notRecommand", "bookmark", "comments", "reply", "commentLike", "report",
                "block", "blockConsultant");
        JoiValidation.requireString(input, "exploreId");
        // Node 554e0d9: reason is a free optional string for every action (report included)
        if (input != null && input.containsKey("reason")) {
            // Joi: an explicit null on an optional string is "must be a string", not "is required"
            if (input.get("reason") == null) {
                throw JoiValidation.mustBe("reason", "a string");
            }
            JoiValidation.requireString(input, "reason");
        }
        if ("comments".equals(actionType)) {
            JoiValidation.requireString(input, "comment");
        }
        if ("reply".equals(actionType) || "commentLike".equals(actionType)) {
            JoiValidation.requireString(input, "commentId");
        }
        if ("reply".equals(actionType)) {
            JoiValidation.requireString(input, "innerComment");
        }
        try {
            Document caller = authUserService.load(principal);
            exploreService.action(input, caller);
            return ApiResponse.ok("Explore action performed successfully", Collections.emptyMap());
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * PUT /view — Node 554e0d9: the app calls it after a reel has been watched for 15 seconds; adds 1
     * to its view count. Body (AES reqData or plain): { exploreId }. Failures are HTTP 200 with
     * code 500, like every other route in this controller.
     */
    @PutMapping("/view")
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> view(@CurrentUser AuthPrincipal principal,
                               @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> input = body;
        if (body != null && body.get("reqData") instanceof String) {
            try {
                input = cryptoService.decryptToMap((String) body.get("reqData"));
            } catch (Exception e) {
                return new ApiResponse<>(false, 500, "Internal server error during validation",
                        Collections.emptyMap());
            }
        }
        String exploreId = JoiValidation.requireString(input, "exploreId");
        try {
            Document caller = authUserService.load(principal);
            ObjectId userId = caller == null ? null : caller.getObjectId("_id");
            Map<String, Object> result = exploreService.addView(exploreId, userId);
            return ApiResponse.ok("Explore view added successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }
}
