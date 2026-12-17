package com.vedicmeet.appserver.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Node /api/webhook/razorpay/confirm verifies ONLY. Deliberately has no money/service dependency. */
@RestController
@RequestMapping("/v2/webhook")
public class LegacyPaymentWebhookController {
    private final RazorpaySignatureVerifier verifier;
    private final String secret;

    public LegacyPaymentWebhookController(RazorpaySignatureVerifier verifier,
            @Value("${vedicmeet.payment.razorpay-webhook-secret:}") String secret) {
        this.verifier = verifier; this.secret = secret;
    }

    @PostMapping(value = "/razorpay/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> verifyOnly(@RequestBody byte[] rawBody,
            @RequestHeader(value = "x-razorpay-signature", required = false) String signature) {
        if (!verifier.isValidBytes(rawBody, signature, secret)) {
            return Map.of("success", false, "message", "Payment verification failed");
        }
        return Map.of("status", true);
    }
}
