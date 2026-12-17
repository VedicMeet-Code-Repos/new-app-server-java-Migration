package com.vedicmeet.appserver.integrations;

import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.web.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * POST /v1/meta/purchase-event (rest-apis/index.js L170). Node mounts this router at /v1, so the
 * app-facing path is /v1/meta/purchase-event; the Java gateway strips /api and routes /v2/* here.
 *
 * No {@code @RequireRole} — the Node route has no auth middleware. {@code @MigrationWrite} gates
 * the metaEventFired write (OFF by default). The handler maps {@link MetaPurchaseService.Result}
 * onto the HTTP-200 {success,code,message,result} envelope with code 200 on every branch.
 */
@RestController
@RequestMapping("/v2/v1/meta")
public class MetaController {

    private final MetaPurchaseService service;

    public MetaController(MetaPurchaseService service) {
        this.service = service;
    }

    @PostMapping("/purchase-event")
    @MigrationWrite
    public ApiResponse<?> purchaseEvent(@RequestBody(required = false) Map<String, Object> body) {
        String transactionId = body == null ? null : text(body.get("transactionId"));
        MetaPurchaseService.Result result = service.firePurchaseEvent(transactionId);
        return new ApiResponse<>(result.success(), 200, result.message(), result.data());
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
