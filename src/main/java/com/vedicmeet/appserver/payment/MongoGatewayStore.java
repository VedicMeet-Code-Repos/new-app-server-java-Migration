package com.vedicmeet.appserver.payment;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/**
 * Production {@link GatewayStore}. Reads the {@code userMasterSettings} active-gateway list from
 * {@code seed_masters}. Money callbacks are provider-amount verified, transactionally claimed,
 * and still behind disabled migration gates. This is not a production sign-off.
 */
@Repository
public class MongoGatewayStore implements GatewayStore {

    private final MongoTemplate mongo;
    private final VerifiedPaymentConfirmationService confirmService;

    public MongoGatewayStore(MongoTemplate mongo, VerifiedPaymentConfirmationService confirmService) {
        this.mongo = mongo;
        this.confirmService = confirmService;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> readActivePaymentGatewaysRaw() {
        Document doc = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", "userMasterSettings")).first();
        if (doc == null) return null;
        Object raw = null;
        Object data = doc.get("data");
        if (data instanceof Document) {
            raw = ((Document) data).get("activePaymentGateways");
        }
        if (raw == null) raw = doc.get("activePaymentGateways");
        if (!(raw instanceof List)) return null;
        List<String> out = new ArrayList<>();
        for (Object o : (List<Object>) raw) out.add(String.valueOf(o));
        return out;
    }

    @Override
    public ConfirmResult confirmPayment(String orderId, String paymentId) {
        // The source-compatible service seam does not identify the provider. Production callers
        // must use the gateway-bound overload instead of silently accepting any stored gateway.
        throw new IllegalStateException("Callback payment gateway is required");
    }

    @Override
    public ConfirmResult confirmPayment(String orderId, String paymentId, String expectedGateway) {
        return confirmService.callback(orderId, paymentId, expectedGateway);
    }
}
