package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.CurrentUser;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Node 554e0d9 user-session status reads (private_session-status, last-disconnected-consultant). */
@RestController
// Node dual-mounts the full user module on /user and /v1/user (rest-apis/index.js:19-20).
@RequestMapping({"/v2/user/session", "/v2/v1/user/session"})
@RequireRole(Role.USER)
public class UserSessionStatusController {

    private final UserSessionStatusService status;

    public UserSessionStatusController(UserSessionStatusService status) {
        this.status = status;
    }

    /** Node answers every outcome with HTTP 200 and {@code success} in the body. */
    @PostMapping("/private_session-status")
    public Map<String, Object> privateSessionStatus(@CurrentUser AuthPrincipal principal,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        Object raw = body == null ? null : body.get("waitlistID");
        // JS falsy: undefined/null, "", 0 and false all mean "missing".
        boolean missing = raw == null || Boolean.FALSE.equals(raw) || "".equals(raw)
                || (raw instanceof Number n && n.doubleValue() == 0);
        if (missing) return failure("waitlistID is required");
        String waitlistId = String.valueOf(raw);
        try {
            Map<String, Object> data = status.privateSessionStatus(principal.getId(), waitlistId,
                    System.currentTimeMillis());
            if (data == null) return failure("Session not found");
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("success", true);
            response.put("message", "state");
            response.put("data", data);
            return response;
        } catch (RuntimeException error) {
            return failure(error.getMessage() == null ? "Internal server error" : error.getMessage());
        }
    }

    @GetMapping("/last-disconnected-consultant")
    public ResponseEntity<Map<String, Object>> lastDisconnectedConsultant(@CurrentUser AuthPrincipal principal) {
        String userId = principal == null ? null : principal.getId();
        Map<String, Object> response = new LinkedHashMap<>();
        if (userId == null || userId.isEmpty()) {
            response.put("success", false);
            response.put("message", "Unauthorized");
            response.put("data", null);
            return ResponseEntity.status(401).body(response);
        }
        try {
            response.put("success", true);
            response.put("data", status.lastDisconnectedConsultant(userId));
            return ResponseEntity.ok(response);
        } catch (RuntimeException error) {
            Map<String, Object> failed = new LinkedHashMap<>();
            failed.put("success", false);
            failed.put("message", error.getMessage() == null
                    ? "Failed to resolve last disconnected consultant" : error.getMessage());
            failed.put("data", null);
            return ResponseEntity.status(500).body(failed);
        }
    }

    private Map<String, Object> failure(String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", false);
        response.put("message", message);
        return response;
    }
}
