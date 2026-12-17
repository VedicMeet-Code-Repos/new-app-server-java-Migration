package com.vedicmeet.appserver.payment;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Preserve the provider body: a polling worker needs more than a lossy success enum. */
public record ProviderPaymentStatus(boolean available, PaymentReconciliationService.ReconStatus status,
                                    Map<String, Object> data) {
    public ProviderPaymentStatus {
        data = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    static ProviderPaymentStatus unavailable(PaymentReconciliationService.ReconStatus status) {
        return new ProviderPaymentStatus(false, status, Map.of());
    }
}
