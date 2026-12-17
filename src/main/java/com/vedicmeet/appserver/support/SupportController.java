package com.vedicmeet.appserver.support;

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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node modules/support.js GET list (authed) and GET /i18n (PUBLIC).
 * The query/chat/customer routes are writes or user-specific reads out of this slice.
 */
@RestController
@RequestMapping("/v2/v1/support")
public class SupportController {

    private final SupportService service;
    private final AuthUserService authUserService;
    private final CryptoService cryptoService;

    /**
     * Legacy support-refund gate retained at default false. The pinned source path fails
     * before financial writes; the shared port must not invent a successful refund.
     * This is separate from the approved scheduled-session cancellation refund.
     */
    private final boolean refundExecutionEnabled;

    public SupportController(SupportService service, AuthUserService authUserService, CryptoService cryptoService,
                            @Value("${vedicmeet.support.refund.execution-enabled:false}") boolean refundExecutionEnabled) {
        this.service = service;
        this.authUserService = authUserService;
        this.cryptoService = cryptoService;
        this.refundExecutionEnabled = refundExecutionEnabled;
    }

    @GetMapping
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> list(@RequestParam(required = false) String supportType,
                               @RequestParam(required = false) Integer page,
                               @RequestParam(required = false) Integer limit,
                               @RequestParam(required = false) String search) {
        try {
            return ApiResponse.ok("Support master list fetched successfully",
                    service.listSupportMaster(supportType, page, limit, search));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /** PUBLIC in Node (no auth middleware). */
    @GetMapping("/i18n")
    public ResponseEntity<Object> i18n(@RequestParam(required = false) String type,
                                       @RequestParam(required = false) String language) {
        try {
            Map<String, Object> result = service.i18n(type, language);
            if (result == null) {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("code", 400);
                body.put("success", false);
                body.put("message", "Invalid type. Use languages, version, or language");
                body.put("result", new LinkedHashMap<>());
                return ResponseEntity.status(400).body(body);
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("code", 200);
            body.put("success", true);
            body.put("message", "Translations fetched successfully");
            body.put("result", result); // { result: {languages:...} } or { result: {language:...} }
            return ResponseEntity.ok(body);
        } catch (Exception error) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("code", 500);
            body.put("success", false);
            body.put("message", error.getMessage());
            body.put("result", new LinkedHashMap<>());
            return ResponseEntity.status(500).body(body);
        }
    }

    // ---- Prompt C writes (diff-pending). userType comes from the JWT role (user|consultant). ----

    /** POST /initiate_query — encrypted reqData body. */
    @PostMapping("/initiate_query")
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> initiateQuery(@CurrentUser AuthPrincipal principal,
                                        @RequestBody(required = false) Map<String, Object> body) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> input = decode(body);
            return ApiResponse.ok("Query initiated successfully",
                    service.customerQueryInitiate(input, user, principal.getRole()));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * POST /chat_send — Node multer route: encrypted `reqData` field + optional `file`. userType is
     * always user|consultant here (the admin chat_send is a separate admin route), so isByAdmin=false.
     */
    @PostMapping(value = "/chat_send", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> chatSend(@CurrentUser AuthPrincipal principal,
                                   @RequestParam(required = false) String reqData,
                                   @RequestPart(required = false) MultipartFile file) {
        try {
            Document user = authUserService.load(principal);
            Map<String, Object> input = (reqData != null && !reqData.isEmpty())
                    ? cryptoService.decryptToMap(reqData) : new LinkedHashMap<>();
            return ApiResponse.ok("Chat sent successfully",
                    service.supportChat(input, user, principal.getRole(), file));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * POST /costomer_query_init — consultQuerysupportChatInit(req.body, 'user', req.files, req.user).
     * userType is HARDCODED "user" in Node; this is NOT a multer route (no `file`), so req.files is
     * undefined -> the service's media branch is dead (file=null). req.user is unused by the handler
     * (userObj=null). Encrypted reqData body, decoded in-controller like /initiate_query.
     */
    @PostMapping("/costomer_query_init")
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> customerQueryInit(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ApiResponse.ok("Consultant support query sent successfully",
                    service.consultQuerysupportChatInit(decode(body), "user", null, null));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /** Source-compatible legacy failure path, independently gated and never a new money operation. */
    @PostMapping("/refund/amount")
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ResponseEntity<?> refundAmount(@RequestBody(required = false) Map<String, Object> body,
            @RequestParam Map<String,String> query) {
        if (!refundExecutionEnabled) {
            return ResponseEntity.ok(new ApiResponse<>(false, 503,
                    "Refund execution disabled pending human review", Collections.emptyMap()));
        }
        var failure=LegacySupportRefundValidation.check(body,query,cryptoService);
        if(failure!=null)return ResponseEntity.status(failure.status()).body(failure.body());
        try {
            // Node validates a decrypted/merged copy but invokes its helper with the RAW body.
            return ResponseEntity.ok(ApiResponse.ok("Refund amount to user fetched successfully",
                    service.refundAmountToUser(body)));
        } catch (Exception error) {
            return ResponseEntity.ok(new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap()));
        }
    }

    // ============================================================================================
    // PROMPT 5 — Cluster B: support reads. authorization middleware -> USER|CONSULTANT.
    // Services return the inner payload; wrap in the standard envelope here.
    // ============================================================================================

    /** GET /query -> supportQueryList(req.query, req.user, req.role). query params unused in Node. */
    @GetMapping("/query")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> query(@CurrentUser AuthPrincipal principal) {
        try {
            Document user = authUserService.load(principal);
            return ApiResponse.ok("Query list fetched successfully",
                    service.supportQueryList(user, principal.getRole()));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /** GET /support-number -> getSupportNumber(). */
    @GetMapping("/support-number")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> supportNumber() {
        try {
            return ApiResponse.ok("Support number fetched successfully", service.getSupportNumber());
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /** GET /chat -> supportChatList(req.query) [ONE arg -> from=undefined -> DESC sort]. */
    @GetMapping("/chat")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> chat(@RequestParam(required = false) Map<String, String> query) {
        JoiValidation.requireString(asObjectMap(query), "customerSupportQueryId");
        try {
            return ApiResponse.ok("Chat list fetched successfully", service.supportChatList(asObjectMap(query)));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * GET /consultant/read_list -> readMessagesByConsultant(req.query, req.user).
     * GET-that-writes: the handler updateMany($push readBy) -> gate the WHOLE route with
     * @MigrationWrite (precedent: consultant_leave_a_message).
     */
    @GetMapping("/consultant/read_list")
    @MigrationWrite
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> consultantReadList(@CurrentUser AuthPrincipal principal,
                                             @RequestParam(required = false) Map<String, String> query) {
        JoiValidation.requireString(asObjectMap(query), "consultantId");
        try {
            Document user = authUserService.load(principal);
            return ApiResponse.ok("Consultant support query read list fetched successfully",
                    service.readMessagesByConsultant(asObjectMap(query), user));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /** GET /costomer_message_count -> userConsultantTodayMessageLeft(req.query) [ONE arg]. */
    @GetMapping("/costomer_message_count")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> customerMessageCount(@RequestParam(required = false) Map<String, String> query) {
        JoiValidation.requireString(asObjectMap(query), "consultantId");
        try {
            return ApiResponse.ok("User consultant message count fetched successfully",
                    service.userConsultantTodayMessageLeft(asObjectMap(query)));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /** GET /consultant/support_queries -> getConsultantSupportQueries(req.query). */
    @GetMapping("/consultant/support_queries")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> consultantSupportQueries(@RequestParam(required = false) Map<String, String> query) {
        try {
            return ApiResponse.ok("Consultant support queries fetched successfully",
                    service.getConsultantSupportQueries(asObjectMap(query)));
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    /**
     * GET /costomer_query — DEAD ROUTE. Node calls SupportService.consultantSuportQuery(req.query),
     * which does not exist -> TypeError -> 500. FAITHFUL(node-bug): reproduce the exact message.
     */
    @GetMapping("/costomer_query")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> customerQuery() {
        return new ApiResponse<>(false, 500,
                "SupportService.consultantSuportQuery is not a function", Collections.emptyMap());
    }

    /**
     * GET /admin_query — DEAD ROUTE. Node calls SupportService.adminqueryList(req.query) (lowercase
     * `q`; the class method is adminQueryList) -> TypeError -> 500. FAITHFUL(node-bug).
     */
    @GetMapping("/admin_query")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> adminQuery() {
        return new ApiResponse<>(false, 500,
                "SupportService.adminqueryList is not a function", Collections.emptyMap());
    }

    private static Map<String, Object> asObjectMap(Map<String, String> query) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (query != null) {
            out.putAll(query);
        }
        return out;
    }

    private Map<String, Object> decode(Map<String, Object> body) {
        if (body != null && body.get("reqData") instanceof String) {
            return cryptoService.decryptToMap((String) body.get("reqData"));
        }
        return body == null ? new LinkedHashMap<>() : body;
    }
}
