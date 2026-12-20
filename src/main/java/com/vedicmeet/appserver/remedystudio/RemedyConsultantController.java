package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.first2;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.list;

/** Node {@code rest-apis/modules/consultant/remedy-studio.js}, mounted at /cons/remedy-studio. */
@RestController
@RequestMapping("/v2/cons/remedy-studio")
@RequireRole(Role.CONSULTANT)
public class RemedyConsultantController {
    private final RemedyCatalogService catalog;
    private final RemedySuggestionService suggestions;
    private final RemedyOrderService orders;
    private final RemedyUsageService usage;
    private final RemedyModels models;
    private final MediaUploadService media;
    private final AuthUserService users;

    public RemedyConsultantController(RemedyCatalogService catalog, RemedySuggestionService suggestions,
                                      RemedyOrderService orders, RemedyUsageService usage, RemedyModels models,
                                      MediaUploadService media, AuthUserService users) {
        this.catalog = catalog;
        this.suggestions = suggestions;
        this.orders = orders;
        this.usage = usage;
        this.models = models;
        this.media = media;
        this.users = users;
    }

    @GetMapping("/eligibility")
    public ResponseEntity<Map<String, Object>> eligibility(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> q) {
        return run("Eligibility checked", () -> catalog.checkEligibility(q.get("userId"), actor(principal).get("_id"),
                q.get("liveElapsedSeconds")));
    }

    @GetMapping("/home")
    public ResponseEntity<Map<String, Object>> home(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> q) {
        return run("Remedy Studio home fetched successfully",
                () -> catalog.studioHome(actor(principal), q.get("userId"), q.get("liveElapsedSeconds")));
    }

    @GetMapping("/catalog")
    public ResponseEntity<Map<String, Object>> catalogRoute(@RequestParam Map<String, String> q) {
        return run("Remedy catalog fetched successfully", () -> catalog.categoriesAndItems(q.get("typeId"),
                q.get("categoryId"), q.get("search"), q.get("userId"), q.getOrDefault("platform", "default")));
    }

    @GetMapping("/performers")
    public ResponseEntity<Map<String, Object>> performers(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> q) {
        return run("Performers fetched successfully", () -> catalog.categoryPerformers(q.get("categoryId"),
                q.get("search"), actor(principal).get("_id")));
    }

    @PostMapping("/preview-commission")
    public ResponseEntity<Map<String, Object>> previewCommission(@CurrentUser AuthPrincipal principal,
                                                                  @RequestBody(required = false) Map<String, Object> body) {
        return run("Commission preview calculated", () -> catalog.previewCommission(actor(principal).get("_id"),
                list(body == null ? null : body.get("items"))));
    }

    @PostMapping("/upload-custom-image") @MigrationWrite
    public ResponseEntity<Map<String, Object>> uploadImage(HttpServletRequest request) {
        return run("Custom remedy image uploaded", () -> {
            MultipartFile file = null;
            if (request instanceof MultipartHttpServletRequest multipart) {
                file = multipart.getFile("image");
                if (file == null) file = multipart.getFile("file");
            }
            if (file == null) throw new RemedyFailure("Image file is required");
            String key = media.upload(file, "remedy-studio/custom");
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("imageKey", key);
            result.put("imageUrl", models.media(key));
            return result;
        });
    }

    @PostMapping("/share") @MigrationWrite
    public ResponseEntity<Map<String, Object>> share(@CurrentUser AuthPrincipal principal,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? new LinkedHashMap<>() : body;
        return run("Remedies shared with user successfully", () -> suggestions.shareRemedies(actor(principal), b.get("userId"),
                b.get("waitlistId"), b.get("threadId"), b.get("deliveryNote"), b.get("liveElapsedSeconds"), list(b.get("items"))));
    }

    @GetMapping("/history") @MigrationWrite
    public ResponseEntity<Map<String, Object>> history(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> q) {
        return run("Consultant remedy history fetched successfully",
                () -> suggestions.consultantHistory(actor(principal).get("_id"), q.get("limit"), usage));
    }

    @PostMapping("/orders/{orderId}/ensure-thread") @MigrationWrite
    public ResponseEntity<Map<String, Object>> ensureThread(@PathVariable String orderId, @CurrentUser AuthPrincipal principal) {
        return run("Remedy session thread ready", () -> orders.ensureConsultantRemedyThread(actor(principal).get("_id"), orderId));
    }

    /**
     * NOT PORTED: Java has no remedy_session call engine yet (waitlist create + remedy_call_logs + LiveKit forcing +
     * the call/socket integration). Failing explicitly beats opening a waitlist the Java call lifecycle cannot finish.
     */
    @PostMapping("/orders/{orderId}/call/initiate") @MigrationWrite
    public ResponseEntity<Map<String, Object>> initiateCall(@PathVariable String orderId, @CurrentUser AuthPrincipal principal,
                                                             @RequestBody(required = false) Map<String, Object> body) {
        return run("Remedy call initiated", () -> {
            throw new RemedyFailure("Remedy calls are not available on this server yet.", "REMEDY_CALL_NOT_PORTED");
        });
    }

    @PostMapping("/orders/{orderId}/request-completion") @MigrationWrite
    public ResponseEntity<Map<String, Object>> requestCompletion(@PathVariable String orderId, @CurrentUser AuthPrincipal principal,
                                                                  @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> result = orders.requestCompletion(actor(principal).get("_id"), orderId,
                    first2(body == null ? null : body.get("note"), ""));
            return ResponseEntity.ok(RemedyResponses.ok(Boolean.TRUE.equals(result.get("alreadyRequested"))
                    ? "Completion request was already sent to Admin" : "Completion request sent to Admin for verification", result, true));
        } catch (RuntimeException error) {
            return RemedyResponses.consultantFail(error);
        }
    }

    private Document actor(AuthPrincipal principal) {
        Document actor = users.load(principal);
        if (actor == null) throw new RemedyFailure("CONSULTANT_NOT_FOUND");
        return actor;
    }

    private ResponseEntity<Map<String, Object>> run(String message, Supplier<Object> work) {
        try {
            return ResponseEntity.ok(RemedyResponses.ok(message, work.get(), true));
        } catch (RuntimeException error) {
            return RemedyResponses.consultantFail(error);
        }
    }

}
