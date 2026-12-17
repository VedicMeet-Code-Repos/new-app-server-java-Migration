package com.vedicmeet.appserver.updates;

import org.bson.Document;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node modules/app-updates.js `GET /updates/manifest.json` (PUBLIC).
 * Returns the manifest object directly (not the ApiResponse envelope), matching Node.
 * Missing manifest -> HTTP 404 {success:false,message}; error -> HTTP 500
 * {success:false,message,error}. Other source routes are in UpdatesOperationsController;
 * release writes are separately default-OFF/admin-only, not anonymous Node write compatibility.
 */
@RestController
@RequestMapping("/v2/updates")
public class UpdatesController {

    private final UpdatesService updatesService;

    public UpdatesController(UpdatesService updatesService) {
        this.updatesService = updatesService;
    }

    @GetMapping("/manifest.json")
    public ResponseEntity<Object> manifest(@RequestParam(required = false) String platform) {
        try {
            Object manifest = updatesService.getManifest(platform);
            return ResponseEntity.ok(OtaJsonBody.of(manifest));
        } catch (UpdatesOperationsService.Rejected rejected) {
            return ResponseEntity.status(rejected.status).body(Map.of("success",false,"message",rejected.getMessage()));
        } catch (Exception error) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("message", "Error reading manifest file");
            body.put("error", "OTA_OPERATION_FAILED");
            return ResponseEntity.status(500).body(body);
        }
    }
}
