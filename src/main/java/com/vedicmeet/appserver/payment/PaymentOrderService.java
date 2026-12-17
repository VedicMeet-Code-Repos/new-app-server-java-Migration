package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Ports Node TransactionService.orderInitiate/makePayment without enabling the money routes. */
@Service
public class PaymentOrderService {
    private final MongoTemplate mongo;
    private final RechargePaymentServiceClient paymentService;
    private final CryptoService crypto;
    private final ObjectMapper mapper;

    public PaymentOrderService(MongoTemplate mongo, RechargePaymentServiceClient paymentService,
                               CryptoService crypto, ObjectMapper mapper) {
        this.mongo = mongo; this.paymentService = paymentService; this.crypto = crypto; this.mapper = mapper;
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public String initiate(Map<String, Object> request, Document user) {
        Map<String, Object> input = new LinkedHashMap<>(request);
        double paid = requiredNumber(input.get("paidAmount"), "paidAmount");
        Document settings = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", "userMasterSettings"))
                .projection(new Document("data", 1)).first();
        Document data = nested(settings, "data");
        Object rawMinimum = data == null ? null : data.get("minimumPaymentAmount");
        Object rawMaximum = data == null ? null : data.get("maximumPaymentAmount");
        double minimum = number(truthy(rawMinimum) ? rawMinimum : 50, 50);
        double maximum = number(truthy(rawMaximum) ? rawMaximum : 9999, 9999);
        if (paid < minimum) throw new IllegalArgumentException("Minimum payment amount is " + plain(minimum));
        if (paid > maximum) throw new IllegalArgumentException("Maximum payment amount is " + plain(maximum));

        Document master = mongo.getCollection(Collections.MASTERS).find()
                .projection(new Document("payment", 1).append("_id", 0)).first();
        Document rawPayment = nested(master, "payment");
        // Node guards tax metadata with commission, but reads first-recharge bonuses independently.
        Document payment = rawPayment != null && truthy(rawPayment.get("commission")) ? rawPayment : null;
        Object rawGst = payment == null ? null : payment.get("GST");
        double gstRate = number(truthy(rawGst) ? rawGst : 18, 18);
        ObjectId userId = id(user.get("_id"), "userId");
        mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS)
                .deleteMany(new Document("userId", userId));

        Object rawInclusive = data == null ? null : data.get("isGstInclusive");
        boolean gstInclusive = rawInclusive == null || truthy(rawInclusive);
        double recharge = gstInclusive ? paid / (1 + gstRate / 100.0) : paid;
        double finalGst = gstInclusive ? paid - recharge : paid * gstRate / 100.0;
        // Mongoose's initial-payment schema is strict and casts these fields before encryption.
        Document row = new Document("paidAmount", text(input,"paidAmount"))
                .append("status",true).append("couponCode",input.get("couponCode"))
                .append("couponId",input.get("couponId")).append("__v",0);
        row.put("_id", new ObjectId()); row.put("userId", userId);
        if(payment!=null) {
            for(String field:List.of("GST","SGST","IGST")) {
                if(payment.containsKey(field))row.put(field.toLowerCase(Locale.ROOT),schemaString(payment.get(field)));
            }
        }
        row.put("rechargeAmount", Double.parseDouble(money(recharge)));
        double coins = number(input.get("coins"), 0);
        if (coins == 0 || Double.isNaN(coins)) coins = paid;
        if (truthy(input.get("isFirstRecharge"))) {
            Object extras = rawPayment == null ? null : rawPayment.get("Extra");
            if (extras instanceof List<?> list) extras = list.isEmpty() ? null : list.get(0);
            if (extras instanceof Map<?, ?> values) {
                Object bonus = values.get(Long.toString(Math.round(paid)));
                if (!truthy(bonus)) bonus = values.get(String.valueOf(input.get("paidAmount")));
                double extra = number(bonus, 0);
                coins += Double.isNaN(extra) ? 0 : extra;
            }
        }
        row.put("coins", plain(coins));
        // Source subtracts the already-rounded recharge amount (and adds rounded GST when exclusive).
        finalGst = gstInclusive ? paid - ((Number)row.get("rechargeAmount")).doubleValue() : finalGst;
        row.put("finalGst", Double.parseDouble(money(finalGst)));
        if (!gstInclusive) row.put("paidAmount", money(paid + ((Number)row.get("finalGst")).doubleValue()));
        if (row.get("couponId") != null) row.put("couponId", id(row.get("couponId"), "couponId"));
        Date now = new Date(); row.put("createdAt", now); row.put("updatedAt", now);
        mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).insertOne(row);
        return crypto.encrypt(new Document(row).append("id",row.getObjectId("_id").toHexString()));
    }

    public String create(Map<String, Object> envelope, Document user) {
        Map<String, Object> input = decryptIfNeeded(envelope);
        ObjectId initiateId = id(input.get("orderInitiateId"), "orderInitiateId");
        ObjectId userId = id(user.get("_id"), "userId");
        Document initial = mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS)
                .find(new Document("_id", initiateId).append("userId", userId)).first();
        if (initial == null || !sameNumber(initial.get("paidAmount"), input.get("paidAmount"))
                || !sameNumber(initial.get("gst"), input.get("gst"))
                || !sameNumber(initial.get("sgst"), input.get("sgst"))
                || !sameNumber(initial.get("igst"), input.get("igst"))
                || number(initial.get("coins"), 0) > number(input.get("coins"), 0)) {
            throw new IllegalArgumentException("Current data is not matched with payment initiate data");
        }
        Map<String, Object> gateway = paymentService.createOrder(
                input.get("paidAmount"), text(input, "currency"), userId.toHexString());
        String orderId = requiredGatewayText(gateway, "id");
        // Node encrypts orderResponse, not transactionModel.create(orderResponse)'s cast/defaulted result.
        Document response = new Document("paidAmount", money(number(gateway.get("amount"), 0) / 100.0))
                .append("currency", gateway.get("currency"))
                .append("paymentMethod", firstNonBlank(text(input, "paymentMethod"), "razorpay").toLowerCase(Locale.ENGLISH))
                .append("orderId", orderId).append("userId", userId)
                .append("orderCreatedDate", gateway.get("created_at"))
                .append("status", "INITIATED")
                .append("platform", firstNonBlank(text(input, "platform"), "android"))
                .append("coins", input.get("coins"));
        if(input.containsKey("baseAmount"))response.put("baseAmount",input.get("baseAmount"));
        if (truthy(input.get("couponCode"))) response.put("couponCode", input.get("couponCode"));
        if (truthy(input.get("couponId"))) response.put("couponId", id(input.get("couponId"), "couponId"));
        List<Document> extra = extraCoins(input.get("extraCoins"));
        if (!extra.isEmpty()) response.put("extraCoins", extra);
        Document tx = new Document(response).append("_id",new ObjectId())
                .append("paidAmount",requiredNumber(response.get("paidAmount"),"paidAmount"))
                .append("coins",requiredNumber(response.get("coins"),"coins"))
                .append("metaEventRetryCount",0).append("metaEventFired",false).append("eventQueuedFired",false);
        if(response.get("baseAmount")!=null)tx.put("baseAmount",requiredNumber(response.get("baseAmount"),"baseAmount"));
        if(response.get("orderCreatedDate") instanceof Number timestamp) {
            // FAITHFUL(node-quirk): Mongoose Date casts the provider number as milliseconds, not seconds.
            tx.put("orderCreatedDate",new Date(timestamp.longValue()));
        }
        if(!extra.isEmpty()) {
            List<Document> castExtra=new ArrayList<>();
            for(Document coin:extra)castExtra.add(new Document("_id",new ObjectId())
                    .append("name",schemaString(coin.get("name")))
                    .append("value",requiredNumber(coin.get("value"),"extraCoins.value")));
            tx.put("extraCoins",castExtra);
        }
        Date now = new Date(); tx.put("createdAt", now); tx.put("updatedAt", now);
        mongo.getCollection(Collections.TRANSACTIONS).insertOne(tx);
        mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).deleteOne(new Document("_id", initiateId));
        return crypto.encrypt(response);
    }

    public void assertOrderOwner(String orderId, Object actorId) {
        Document tx = mongo.getCollection(Collections.TRANSACTIONS)
                .find(new Document("orderId", orderId).append("userId", actorId)).first();
        if (tx == null) throw new IllegalArgumentException("Order is not present or this order id and user");
    }

    public Map<String, Object> decryptIfNeeded(Map<String, Object> body) {
        if (body != null && body.get("reqData") instanceof String encrypted)
            return crypto.decryptToMap(encrypted);
        return body == null ? new LinkedHashMap<>() : new LinkedHashMap<>(body);
    }

    private List<Document> extraCoins(Object value) {
        Object decoded = value;
        if (value instanceof String text && !text.isBlank()) {
            try { decoded = mapper.readValue(text, new TypeReference<List<Map<String, Object>>>() {}); }
            catch (Exception ignored) { return List.of(); }
        }
        if (!(decoded instanceof Iterable<?> values)) return List.of();
        List<Document> result = new ArrayList<>();
        for (Object item : values) {
            if (!(item instanceof Map<?, ?> map)) continue;
            result.add(new Document("name", truthy(map.get("name")) ? map.get("name") : "")
                    .append("value", truthy(map.get("value")) ? map.get("value") : 0));
        }
        return result;
    }

    private Document nested(Document parent, String key) {
        if (parent == null) return null;
        Object value = parent.get(key);
        if (value instanceof Document d) return d;
        if (value instanceof Map<?, ?> map) return new Document((Map<String, Object>) map);
        return null;
    }
    private boolean sameNumber(Object left, Object right) {
        try { return Math.abs(Double.parseDouble(String.valueOf(left))
                - Double.parseDouble(String.valueOf(right))) < 0.000001; }
        catch (Exception invalid) { return left == null && right == null; }
    }
    private double requiredNumber(Object value, String field) {
        try { return Double.parseDouble(String.valueOf(value)); }
        catch (Exception invalid) { throw new IllegalArgumentException(field + " is required"); }
    }
    private double number(Object value, double fallback) {
        try { return value == null ? fallback : Double.parseDouble(String.valueOf(value)); }
        catch (Exception ignored) { return fallback; }
    }
    private static boolean truthy(Object value) {
        return value != null && !Boolean.FALSE.equals(value)
                && !(value instanceof String text && text.isEmpty())
                && !(value instanceof Number n && (n.doubleValue() == 0 || Double.isNaN(n.doubleValue())));
    }
    private ObjectId id(Object value, String field) {
        if (value instanceof ObjectId objectId) return objectId;
        if (value != null && ObjectId.isValid(String.valueOf(value))) return new ObjectId(String.valueOf(value));
        throw new IllegalArgumentException(field + " is required");
    }
    private String requiredGatewayText(Map<String, Object> input, String field) {
        String value = text(input, field);
        if (value == null || value.isBlank()) throw new IllegalStateException("RAZORPAY_ORDER_CREATE_FAILED");
        return value;
    }
    private String text(Map<String, Object> input, String field) {
        Object value = input == null ? null : input.get(field); return value == null ? null : String.valueOf(value);
    }
    private String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value; return null;
    }
    private String money(double value) {
        // Number.toFixed(2) rounds the actual binary double, not its shortest decimal spelling.
        // Example: 50.25 * 18 / 100 is below the decimal 9.045 midpoint and becomes "9.04".
        if (!Double.isFinite(value)) return Double.isNaN(value) ? "NaN" : value > 0 ? "Infinity" : "-Infinity";
        if (Math.abs(value) >= 1e21) return Double.toString(value).replace("E", "e+").replace("e+-", "e-").replace(".0e", "e");
        BigDecimal rounded = new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
        return (value < 0 && rounded.signum() == 0 ? "-" : "") + rounded.toPlainString();
    }
    private String schemaString(Object value) { return value==null?null:value instanceof Number n?plain(n.doubleValue()):String.valueOf(value); }
    private String plain(double value) { return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value); }
}
