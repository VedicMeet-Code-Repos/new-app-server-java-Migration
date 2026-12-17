package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.*;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;
import java.util.function.Supplier;

import static com.vedicmeet.appserver.support.SupportBotValues.*;

@RestController
@RequestMapping("/v2/v1/support")
@RequireRole({Role.USER, Role.CONSULTANT})
public class SupportBotController {
    private final SupportBotCatalogService catalogs;
    private final SupportBotReadsService reads;
    private final SupportBotQueryService checks;
    private final SupportBotTicketService tickets;
    private final AuthUserService users;
    private final CryptoService crypto;
    private final boolean ticketsEnabled;
    public SupportBotController(SupportBotCatalogService catalogs, SupportBotReadsService reads, SupportBotQueryService checks,
            SupportBotTicketService tickets, AuthUserService users, CryptoService crypto,
            @Value("${vedicmeet.support.bot-ticket-enabled:false}") boolean ticketsEnabled) {
        this.catalogs = catalogs; this.reads = reads; this.checks = checks; this.tickets = tickets;
        this.users = users; this.crypto = crypto; this.ticketsEnabled = ticketsEnabled;
    }
    @GetMapping("/bot/categories") public ResponseEntity<?> categories(@CurrentUser AuthPrincipal principal, HttpServletRequest request) {
        return read("Bot categories fetched successfully", false, () -> catalogs.categories(principal.getRole(), language(request)));
    }
    @GetMapping("/bot/subcategories") public ResponseEntity<?> subcategories(@CurrentUser AuthPrincipal principal, HttpServletRequest request,
            @RequestParam(required = false) String mainCategory) {
        if (!truth(mainCategory)) return response(400, false, "mainCategory query parameter is required", Map.of());
        return read("Bot subcategories fetched successfully", false, () -> catalogs.subcategories(mainCategory, principal.getRole(), language(request)));
    }
    @GetMapping("/bot/queries") public ResponseEntity<?> queries(@CurrentUser AuthPrincipal principal, HttpServletRequest request,
            @RequestParam(required = false) String mainCategory, @RequestParam(required = false) String subCategory) {
        if (!truth(mainCategory) || !truth(subCategory)) return response(400, false, "mainCategory and subCategory query parameters are required", Map.of());
        return read("Bot queries fetched successfully", false, () -> catalogs.queries(mainCategory, subCategory, principal.getRole(), language(request)));
    }
    @GetMapping("/bot/recent-consultations") public ResponseEntity<?> consultations(@CurrentUser AuthPrincipal principal,
            @RequestParam(required = false) String mode, @RequestParam(required = false) String type) {
        return read("Recent consultations fetched successfully", true, () -> reads.consultations(actor(principal).get("_id"), text(or(mode, type, ""))));
    }
    @GetMapping("/bot/recent-payments") public ResponseEntity<?> payments(@CurrentUser AuthPrincipal principal) {
        return read("Recent payments fetched successfully", true, () -> reads.payments(actor(principal).get("_id")));
    }
    @GetMapping("/catalog") public ResponseEntity<?> catalog(@CurrentUser AuthPrincipal principal, HttpServletRequest request) {
        try {
            var result = catalogs.catalog(principal.getRole(), language(request), request.getHeader("if-none-match"));
            if (result.notModified()) return ResponseEntity.status(304).header("ETag", result.etag()).build();
            Map<String, Object> body = map("code", 200, "success", true, "message", "Catalog fetched successfully"); body.putAll(result.payload());
            return ResponseEntity.ok().header("ETag", result.etag()).body(body);
        } catch (RuntimeException failure) { return response(500, false, "Support catalog is temporarily unavailable", Map.of()); }
    }
    @PostMapping("/queries/{queryCode}/check") public ResponseEntity<?> check(@CurrentUser AuthPrincipal principal,
            @PathVariable String queryCode, @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> input = decode(body); SupportBotValidation.check(input);
        try {
            var result = checks.check(queryCode, input, actor(principal).get("_id"), principal.getRole());
            Map<String, Object> payload = map("code", result.status(), "success", result.status() != 404); payload.putAll(result.data());
            return ResponseEntity.status(result.status()).body(payload);
        } catch (RuntimeException failure) {
            return ResponseEntity.status(500).body(map("code", 500, "success", false, "outcome", "error", "message", "We could not verify this right now. Please raise a ticket.", "canRaiseTicket", true));
        }
    }
    @PostMapping(value = "/queries/{queryCode}/check", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<?> checkForm(@CurrentUser AuthPrincipal principal, @PathVariable String queryCode,
            @RequestParam Map<String, String> form) { return check(principal, queryCode, new LinkedHashMap<>(form)); }
    @PostMapping("/bot/raise-ticket") @MigrationWrite
    public ResponseEntity<?> ticketJson(@CurrentUser AuthPrincipal principal, @RequestBody(required = false) Map<String, Object> body) {
        if (!ticketsEnabled) return ticketDisabled();
        Map<String, Object> input = decode(body); SupportBotValidation.ticket(input); return ticket(principal, input, null);
    }
    @PostMapping(value = "/bot/raise-ticket", consumes = MediaType.MULTIPART_FORM_DATA_VALUE) @MigrationWrite
    public ResponseEntity<?> ticketMultipart(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> form,
            @RequestPart(required = false) MultipartFile file) {
        if (!ticketsEnabled) return ticketDisabled();
        Map<String, Object> input = decode(new LinkedHashMap<>(form)); SupportBotValidation.ticket(input); return ticket(principal, input, file);
    }
    @PostMapping(value = "/bot/raise-ticket", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE) @MigrationWrite
    public ResponseEntity<?> ticketForm(@CurrentUser AuthPrincipal principal, @RequestParam Map<String, String> form) {
        return ticketJson(principal, new LinkedHashMap<>(form));
    }
    private ResponseEntity<?> ticket(@CurrentUser AuthPrincipal principal, Map<String, Object> input, MultipartFile file) {
        try {
            Map<String, Object> result = tickets.raise(input, actor(principal), principal.getRole(), file);
            return response(200, true, Boolean.TRUE.equals(result.get("isExisting")) ? "Existing support ticket returned" : "Support ticket raised successfully", result);
        } catch (RuntimeException failure) { return ResponseEntity.ok(map("code", 500, "success", false, "message", "Support ticket could not be raised right now", "result", Map.of())); }
    }
    private ResponseEntity<?> ticketDisabled() { return ResponseEntity.ok(map("code", 503, "success", false, "message", "Support ticket execution is disabled", "result", Map.of())); }
    private Document actor(AuthPrincipal principal) {
        Document actor = users.load(principal); if (actor == null) throw new IllegalStateException("Account unavailable"); return actor;
    }
    private Map<String, Object> decode(Map<String, Object> body) {
        try { return body != null && body.get("reqData") instanceof String s ? crypto.decryptToMap(s) : body == null ? new LinkedHashMap<>() : body; }
        catch (RuntimeException malformed) { throw new DecodeFailure(); }
    }
    private static final class DecodeFailure extends RuntimeException { }
    @ExceptionHandler(DecodeFailure.class)
    public ResponseEntity<?> invalidCipher() {
        return ResponseEntity.status(500).body(map("code", 500, "success", false, "error", true,
                "message", "Internal server error during validation", "result", List.of()));
    }
    private String language(HttpServletRequest request) {
        return text(or(request.getHeader("vm-user-language"), request.getHeader("app-language"), request.getHeader("app-device-language"), "en"));
    }
    private ResponseEntity<?> read(String message, boolean list, Supplier<Object> call) {
        try { return response(200, true, message, call.get()); }
        catch (RuntimeException failure) { return ResponseEntity.ok(map("code", 500, "success", false, "message", "Support information is temporarily unavailable", "result", list ? List.of() : Map.of())); }
    }
    private ResponseEntity<?> response(int status, boolean success, String message, Object result) {
        return ResponseEntity.status(status).body(map("code", status, "success", success, "message", message, "result", result));
    }
}
