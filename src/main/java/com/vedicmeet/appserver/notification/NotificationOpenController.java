package com.vedicmeet.appserver.notification;

import com.vedicmeet.appserver.migration.MigrationWrite;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Public Node notification-open callback routes; write effects remain migration-gated. */
@RestController
@RequestMapping("/v2/notification-open-routes")
public class NotificationOpenController {

    private final ConsultationFollowUpNotificationService followUp;
    private final QuickQueryNotificationOpenService quickQueries;

    public NotificationOpenController(ConsultationFollowUpNotificationService followUp,
                                      QuickQueryNotificationOpenService quickQueries) {
        this.followUp = followUp;
        this.quickQueries = quickQueries;
    }

    @PostMapping("/consultation-follow-up-message")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> consultationFollowUp(
            @RequestBody(required = false) Map<String, Object> body) {
        ConsultationFollowUpNotificationService.RouteResult result = followUp.send(body);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    /** Incoming-query notification "Accept": same claim rules as {@code /cons/session/accept-query}. */
    @GetMapping("/consultant-accepting-query")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> consultantAcceptingQuery(
            @RequestParam(value = "consultantId", required = false) String consultantId,
            @RequestParam(value = "queryId", required = false) String queryId) {
        QuickQueryNotificationOpenService.RouteResult result = quickQueries.accept(consultantId, queryId);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    /** Query-chat notification inline "Reply". */
    @GetMapping("/consultant-replied-query")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> consultantRepliedQuery(
            @RequestParam(value = "consultantId", required = false) String consultantId,
            @RequestParam(value = "queryId", required = false) String queryId,
            @RequestParam(value = "message", required = false) String message) {
        QuickQueryNotificationOpenService.RouteResult result = quickQueries.replied(consultantId, queryId, message);
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
