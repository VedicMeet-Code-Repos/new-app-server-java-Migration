package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.security.RequireRole;
import com.vedicmeet.appserver.security.Role;
import com.vedicmeet.appserver.web.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Payment-gateway controller — FAITHFUL port of the bf308ee transaction.js routes that were missing:
 * {@code GET /active-gateways} (authed read) and the {@code POST /phonepe-callback} /
 * {@code POST /paytm-callback} server-to-server callbacks (public, like Node). Served under {@code /v2}.
 *
 * <p>Public callbacks are treated only as notifications. PhonePe is independently checked through
 * its authenticated status API; Paytm requires both its checksum and an independent status check.
 * Only a provider-confirmed success reaches the shared idempotent wallet confirmation. Every money
 * route is additionally guarded by {@link MigrationWrite}, which remains off by default.</p>
 */
@RestController
@RequestMapping("/v2/v1/payment")
public class PaymentGatewayController {

    private final GatewayService service;
    private final PaymentInitiateService initiateService;
    private final PaymentWebhookService webhookService;
    private final RazorpaySignatureVerifier razorpaySignatureVerifier;
    private final GatewayCallbackVerificationService callbackVerification;
    private final ObjectMapper objectMapper;
    private final String razorpayWebhookSecret;
    private final boolean legacyWebhooksDisabled;
    private final PhonePePaymentTrackingService phonePeTracking;

    @Autowired
    public PaymentGatewayController(
            GatewayService service,
            PaymentInitiateService initiateService,
            PaymentWebhookService webhookService,
            RazorpaySignatureVerifier razorpaySignatureVerifier,
            GatewayCallbackVerificationService callbackVerification,
            ObjectMapper objectMapper,
            @Value("${vedicmeet.payment.razorpay-webhook-secret:}") String razorpayWebhookSecret,
            @Value("${vedicmeet.payment.legacy-webhooks-disabled:false}") String legacyDisabled,
            PhonePePaymentTrackingService phonePeTracking) {
        this.service = service;
        this.initiateService = initiateService;
        this.webhookService = webhookService;
        this.razorpaySignatureVerifier = razorpaySignatureVerifier;
        this.callbackVerification = callbackVerification;
        this.objectMapper = objectMapper;
        this.razorpayWebhookSecret = razorpayWebhookSecret;
        this.legacyWebhooksDisabled = "true".equals(legacyDisabled);
        this.phonePeTracking = phonePeTracking;
    }

    /** Source-comparison constructors never create a network-capable tracking adapter. */
    public PaymentGatewayController(GatewayService service, PaymentInitiateService initiateService,
            PaymentWebhookService webhookService, RazorpaySignatureVerifier razorpaySignatureVerifier,
            GatewayCallbackVerificationService callbackVerification, ObjectMapper objectMapper,
            String razorpayWebhookSecret, String legacyDisabled) {
        this(service,initiateService,webhookService,razorpaySignatureVerifier,callbackVerification,
                objectMapper,razorpayWebhookSecret,legacyDisabled,null);
    }

    /** Focused comparison constructor; production injects the explicit ownership switch above. */
    public PaymentGatewayController(GatewayService service, PaymentInitiateService initiateService,
            PaymentWebhookService webhookService, RazorpaySignatureVerifier razorpaySignatureVerifier,
            GatewayCallbackVerificationService callbackVerification, ObjectMapper objectMapper, String razorpayWebhookSecret) {
        this(service, initiateService, webhookService, razorpaySignatureVerifier, callbackVerification,
                objectMapper, razorpayWebhookSecret, "false");
    }

    /** Node GET /active-gateways (authorization). */
    @GetMapping("/active-gateways")
    @RequireRole({Role.USER, Role.CONSULTANT})
    public ApiResponse<?> activeGateways() {
        try {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("activePaymentGateways", service.getActivePaymentGateways());
            return ApiResponse.ok("Active payment gateways fetched successfully", result);
        } catch (RuntimeException e) {
            return new ApiResponse<>(false, 500, e.getMessage(), new LinkedHashMap<>());
        }
    }

    /** Node POST /phonepe-callback (public): only acts on event 'checkout.order.completed'. */
    @PostMapping("/phonepe-callback")
    @MigrationWrite
    @SuppressWarnings("unchecked")
    public Object phonePeCallback(@RequestBody(required = false) Map<String, Object> body) {
        if (legacyWebhooksDisabled) return legacyDisabled();
        try {
            GatewayCallbackVerificationService.Verification verification =
                    callbackVerification.verifyPhonePe(body);
            if (!verification.verified()) return callbackRejected(verification.message());
            return ApiResponse.ok("Payment callback received successfully",
                    service.phonePeCallback(verification.payload()));
        } catch (RuntimeException e) {
            return new ApiResponse<>(false, 500, e.getMessage(), new LinkedHashMap<>());
        }
    }

    /** Node POST /paytm-callback (public). */
    @PostMapping(value = "/paytm-callback", consumes = MediaType.APPLICATION_JSON_VALUE)
    @MigrationWrite
    public Object paytmCallback(@RequestBody(required = false) Map<String, Object> body) {
        if (legacyWebhooksDisabled) return legacyDisabled();
        try {
            return processPaytmCallback(body);
        } catch (RuntimeException e) {
            return new ApiResponse<>(false, 500, e.getMessage(), new LinkedHashMap<>());
        }
    }

    /** Paytm commonly posts callbacks as HTML form fields rather than JSON. */
    @PostMapping(value = "/paytm-callback", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    @MigrationWrite
    public Object paytmFormCallback(@RequestParam MultiValueMap<String, String> form) {
        if (legacyWebhooksDisabled) return legacyDisabled();
        Map<String, Object> body = new LinkedHashMap<>();
        if (form != null) form.forEach((key, values) ->
                body.put(key, values == null || values.isEmpty() ? null : values.get(0)));
        try {
            return processPaytmCallback(body);
        } catch (RuntimeException e) {
            return new ApiResponse<>(false, 500, e.getMessage(), new LinkedHashMap<>());
        }
    }

    /** Node POST /phonepe-initiate delegates to payment-service; Java provider flags default off. */
    @PostMapping("/phonepe-initiate")
    @MigrationWrite
    public ApiResponse<?> phonePeInitiate(@RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String,Object> result=initiateService.phonePeInitiatePayment(body);
            if(phonePeTracking!=null)phonePeTracking.track(body,result);
            return ApiResponse.ok("Payment initiated successfully", result);
        } catch (RuntimeException e) {
            return new ApiResponse<>(false, 500, e.getMessage(), new LinkedHashMap<>());
        }
    }

    /** Node POST /paytm-initiate (authorization): validate mobile/email, build payload, create the order. */
    @PostMapping("/paytm-initiate")
    @RequireRole({Role.USER, Role.CONSULTANT})
    @MigrationWrite
    public ApiResponse<?> paytmInitiate(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ApiResponse.ok("Payment initiated successfully", initiateService.paytmInitiatePayment(body));
        } catch (RuntimeException e) {
            return new ApiResponse<>(false, 500, e.getMessage(), new LinkedHashMap<>());
        }
    }

    /**
     * Razorpay server webhook. Signature verification is over the raw request body, as required by
     * Razorpay, before JSON parsing or any database write. The response shape preserves Node's
     * HTTP-200 webhook contract.
     */
    @PostMapping(value = "/confirm/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    @MigrationWrite
    public Map<String, Object> razorpayWebhookBytes(
            @RequestBody byte[] rawBody,
            @RequestHeader(value = "x-razorpay-signature", required = false) String signature,
            @RequestHeader(value = "x-razorpay-event-id", required = false) String eventId) {
        if (legacyWebhooksDisabled) return legacyDisabled();
        try {
            if (razorpayWebhookSecret == null || razorpayWebhookSecret.isBlank()) {
                throw new IllegalStateException("Razorpay webhook verification is not configured");
            }
            if (!razorpaySignatureVerifier.isValidBytes(rawBody, signature, razorpayWebhookSecret)) {
                throw new IllegalArgumentException("Invalid payment signature");
            }

            Map<String, Object> body = objectMapper.readValue(
                    rawBody, new TypeReference<LinkedHashMap<String, Object>>() {});
            if (eventId != null && !eventId.isBlank()) {
                body.put("razorpayEventId", eventId);
            }
            webhookService.confirmPaymentWithWebhook(body);
            return Map.of("status", true);
        } catch (Exception e) {
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("code", 500);
            response.put("success", false);
            response.put("message", safeWebhookFailure(e));
            response.put("result", new LinkedHashMap<>());
            return response;
        }
    }

    /** Convenience for source-comparison tests; the HTTP route receives untouched bytes. */
    public Map<String, Object> razorpayWebhook(String rawBody, String signature, String eventId) {
        return razorpayWebhookBytes(rawBody == null ? null : rawBody.getBytes(java.nio.charset.StandardCharsets.UTF_8), signature, eventId);
    }

    /** Node router.use /paytm-callback GET is an acknowledgment, never a payment proof. */
    @GetMapping("/paytm-callback")
    public Object paytmCallbackGet() {
        return legacyWebhooksDisabled ? legacyDisabled()
                : ApiResponse.ok("Payment callback received successfully", new LinkedHashMap<>());
    }

    private Map<String, Object> legacyDisabled() {
        return Map.of("success", true, "message", "Legacy payment webhook disabled; handled by payment-service");
    }

    private String safeWebhookFailure(Exception failure) {
        String message = failure.getMessage();
        return message != null && java.util.Set.of(
                "Razorpay webhook verification is not configured", "Invalid payment signature",
                "Payment event and state do not match", "Invalid payment event identifier",
                "Payment gateway does not match", "Unsupported payment gateway",
                "Order is not present or this order id and user", "Payment order is missing or ambiguous",
                "Payment order uniqueness has not been verified", "Stored payment changed; retry status verification",
                "Payment is not confirmed by provider", "Invalid stored payment amount or currency",
                "Payment amount does not match", "Payment currency does not match", "Payment order does not match",
                "Refunded payment requires reconciliation", "Invalid payment amount", "PAYMENT_USER_NOT_FOUND"
        ).contains(message) ? message : "Payment webhook processing failed";
    }

    private ApiResponse<?> processPaytmCallback(Map<String, Object> body) {
        GatewayCallbackVerificationService.Verification verification =
                callbackVerification.verifyPaytm(body);
        if (!verification.verified()) return callbackRejected(verification.message());
        return ApiResponse.ok("Payment callback received successfully",
                service.paytmCallback(verification.payload()));
    }

    private ApiResponse<?> callbackRejected(String message) {
        return new ApiResponse<>(false, 500,
                message == null ? "Payment callback verification failed" : message,
                new LinkedHashMap<>());
    }
}
