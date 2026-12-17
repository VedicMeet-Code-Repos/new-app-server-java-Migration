package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Financial proof from authenticated provider APIs; never trusts callback amount/state. */
@Service
public class PaymentProviderVerifier {
    private final PhonePeGatewayClient phonepe;
    private final PaytmGatewayClient paytm;
    private final RazorpayPaymentStatusClient razorpay;

    public PaymentProviderVerifier(PhonePeGatewayClient phonepe, PaytmGatewayClient paytm,
                                   RazorpayPaymentStatusClient razorpay) {
        this.phonepe = phonepe; this.paytm = paytm; this.razorpay = razorpay;
    }

    public String gateway(Document tx) {
        String selected = null;
        for (String field : new String[]{"paymentMethod", "gateway", "paymentGateway"}) {
            if (!tx.containsKey(field)) continue;
            String value = Objects.toString(tx.get(field), "").toLowerCase(Locale.ROOT);
            if (selected != null && !selected.equals(value)) throw rejected("Payment gateway does not match");
            selected = value;
        }
        if (!java.util.List.of("phonepe", "paytm", "razorpay").contains(selected == null ? "" : selected)) {
            throw rejected("Unsupported payment gateway");
        }
        return selected;
    }

    public void verify(Document tx, String orderId, String paymentId, boolean allowRazorpay) {
        BigDecimal expected = storedAmount(tx);
        String gateway = gateway(tx);
        if ("razorpay".equals(gateway) && !allowRazorpay) throw rejected("Unsupported internal payment gateway");
        ProviderPaymentStatus status = switch (gateway) {
            case "phonepe" -> phonepe.statusDetails(orderId);
            case "paytm" -> paytm.statusDetails(orderId);
            default -> razorpay == null ? null : razorpay.statusDetails(paymentId);
        };
        if (status == null || !status.available() || status.status() != PaymentReconciliationService.ReconStatus.SUCCESS) {
            throw rejected("Payment is not confirmed by provider");
        }
        Map<String, Object> data = status.data();
        if ("phonepe".equals(gateway)) {
            if (!"COMPLETED".equals(data.get("state"))) throw rejected("Payment is not confirmed by provider");
            minorAmount(data.get("amount"), expected);
            // Native orderId is provider-generated, unlike merchantOrderId.
            if (data.containsKey("merchantOrderId") && !orderId.equals(data.get("merchantOrderId"))) {
                throw rejected("Payment order does not match");
            }
        } else if ("paytm".equals(gateway)) {
            Map<?, ?> info = data.get("resultInfo") instanceof Map<?, ?> map ? map : Map.of();
            if (!"TXN_SUCCESS".equals(info.get("resultStatus"))
                    || (info.containsKey("resultCode") && !"01".equals(info.get("resultCode")))) {
                throw rejected("Payment is not confirmed by provider");
            }
            if (!orderId.equals(data.get("orderId"))) throw rejected("Payment order does not match");
            if (data.containsKey("mid") && !paytm.matchesMerchant(data.get("mid"))) throw rejected("Payment merchant does not match");
            if (amount(data.get("txnAmount")).compareTo(expected) != 0) throw rejected("Payment amount does not match");
        } else {
            verifyRazorpayEntity(orderId, paymentId, expected, data);
        }
        // Some valid INR-only PhonePe/Paytm API responses omit currency.
        if (data.containsKey("currency") && !"INR".equals(data.get("currency"))) throw rejected("Payment currency does not match");
    }

    /** Only call after the controller authenticated the raw webhook bytes. No provider IO here. */
    public void verifySignedRazorpayCapture(Document tx, String orderId, String paymentId, Map<String, Object> entity) {
        if (!"razorpay".equals(gateway(tx))) throw rejected("Payment gateway does not match");
        verifyRazorpayEntity(orderId, paymentId, storedAmount(tx), entity);
    }

    private BigDecimal storedAmount(Document tx) {
        BigDecimal expected = amount(tx.get("paidAmount"));
        if (expected.signum() <= 0 || expected.stripTrailingZeros().scale() > 2
                || amount(tx.get("coins")).signum() < 0 || !"INR".equals(tx.get("currency"))) {
            throw rejected("Invalid stored payment amount or currency");
        }
        return expected;
    }

    private void verifyRazorpayEntity(String orderId, String paymentId, BigDecimal expected, Map<String, Object> data) {
        if (!Objects.equals(paymentId, data.get("id")) || paymentId == null || paymentId.isBlank()
                || !orderId.equals(data.get("order_id"))) throw rejected("Payment order does not match");
        if (!"captured".equals(data.get("status")) || !Boolean.TRUE.equals(data.get("captured"))) {
            throw rejected("Payment is not confirmed by provider");
        }
        minorAmount(data.get("amount"), expected);
        if (data.containsKey("amount_refunded") && amount(data.get("amount_refunded")).signum() != 0) {
            throw rejected("Refunded payment requires reconciliation");
        }
        if (!"INR".equals(data.get("currency"))) throw rejected("Payment currency does not match");
    }

    private void minorAmount(Object value, BigDecimal expected) {
        BigDecimal minor = amount(value);
        if (minor.stripTrailingZeros().scale() > 0 || minor.compareTo(expected.movePointRight(2)) != 0) {
            throw rejected("Payment amount does not match");
        }
    }

    private static BigDecimal amount(Object value) {
        try {
            if (!(value instanceof Number || value instanceof String || value instanceof org.bson.types.Decimal128)) {
                throw new NumberFormatException();
            }
            BigDecimal result = new BigDecimal(String.valueOf(value));
            if (result.precision() > 30 || Math.abs((long) result.scale()) > 10) throw new NumberFormatException();
            return result;
        } catch (NumberFormatException invalid) { throw rejected("Invalid payment amount"); }
    }

    private static InternalPaymentService.Rejected rejected(String message) { return new InternalPaymentService.Rejected(message); }
}
