package com.vedicmeet.appserver.notification;

import com.vedicmeet.appserver.migration.MigrationWrite;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Public Node notification-open callback routes; write effects remain migration-gated. */
@RestController
@RequestMapping("/v2/notification-open-routes")
public class NotificationOpenController {

    private final ConsultationFollowUpNotificationService followUp;

    public NotificationOpenController(ConsultationFollowUpNotificationService followUp) {
        this.followUp = followUp;
    }

    @PostMapping("/consultation-follow-up-message")
    @MigrationWrite
    public ResponseEntity<Map<String, Object>> consultationFollowUp(
            @RequestBody(required = false) Map<String, Object> body) {
        ConsultationFollowUpNotificationService.RouteResult result = followUp.send(body);
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
