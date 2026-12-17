package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Pinned transaction.js:208-253. A best-effort sidecar handoff, never payment proof or wallet credit. */
@Component
public class PhonePePaymentTrackingService {
    private static final Logger log=LoggerFactory.getLogger(PhonePePaymentTrackingService.class);
    private static final Pattern FLOAT=Pattern.compile("^[\\x{0009}-\\x{000D}\\x{0020}\\x{00A0}\\x{1680}\\x{2000}-\\x{200A}\\x{2028}\\x{2029}\\x{202F}\\x{205F}\\x{3000}\\x{FEFF}]*([+-]?(?:Infinity|(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?))");
    private final MongoTemplate mongo;
    private final PaymentHttpTransport http;
    private final ObjectMapper mapper;
    private final boolean writes,service,phonePe;
    private final String baseUrl;

    public PhonePePaymentTrackingService(MongoTemplate mongo,PaymentHttpTransport http,ObjectMapper mapper,
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writes,
            @Value("${vedicmeet.payment.service.enabled:false}") boolean service,
            @Value("${vedicmeet.payment.phonepe.enabled:false}") boolean phonePe,
            @Value("${MICRO_SERVICE_URL:}") String baseUrl) {
        this.mongo=mongo;this.http=http;this.mapper=mapper;this.writes=writes;
        this.service=service;this.phonePe=phonePe;this.baseUrl=baseUrl;
    }

    public void track(Map<String,Object> input,Map<String,Object> result) {
        if(!writes||!service||!phonePe||input==null||result==null||!truthy(result.get("success"))
                ||!(result.get("data") instanceof Map<?,?> data)||!truthy(data.get("orderId")))return;
        try {
            String endpoint=endpoint(); // No datastore lookup when sidecar configuration is missing/unsafe.
            Object merchant=input.get("merchantOrderId"), user=input.get("userId"), amount=input.get("amount"),
                    coins=input.get("coins"), transaction=input.get("orderId");
            if(!truthy(transaction)&&truthy(merchant)) {
                Document row=mongo.getCollection(Collections.TRANSACTIONS).find(new Document("orderId",merchant)).first();
                if(row!=null) {
                    transaction=String.valueOf(row.get("_id"));user=row.get("userId");
                    amount=row.get("paidAmount");coins=row.get("coins");
                }
            }
            if(!truthy(merchant)||!truthy(user)||!truthy(amount)||!truthy(coins)||!truthy(transaction))return;
            Map<String,Object> payload=new LinkedHashMap<>();
            payload.put("merchantOrderId",merchant);payload.put("userId",user);
            payload.put("amount",parseFloat(amount));payload.put("coins",parseFloat(coins));payload.put("orderId",transaction);
            var response=http.exchange("POST",endpoint,Map.of(),"application/json",mapper.writeValueAsString(payload),Duration.ofSeconds(10));
            if(response==null||!response.is2xx())throw new IllegalStateException("PHONEPE_TRACKING_UNAVAILABLE");
        } catch(Exception failure) {
            // The already-created order must still reach the app. Never log customer data, URLs, tokens or downstream text.
            log.warn("PhonePe tracking handoff failed: {}",failure.getClass().getSimpleName());
        }
    }
    private String endpoint() {
        URI uri=URI.create(baseUrl==null?"":baseUrl);
        boolean local="localhost".equals(uri.getHost())||"127.0.0.1".equals(uri.getHost())||"[::1]".equals(uri.getHost());
        if(uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null
                ||!("https".equals(uri.getScheme())||local&&"http".equals(uri.getScheme())))
            throw new IllegalStateException("PHONEPE_TRACKING_NOT_CONFIGURED");
        return baseUrl.replaceAll("/+$","")+"/payment/track-phonepe";
    }
    private static boolean truthy(Object value) {
        return value!=null&&!Boolean.FALSE.equals(value)&&!(value instanceof String s&&s.isEmpty())
                &&!(value instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));
    }
    private static Double parseFloat(Object value) {
        var match=FLOAT.matcher(jsString(value));
        if(!match.find())return null;
        double number=Double.parseDouble(match.group(1));return Double.isFinite(number)?number:null;
    }
    private static String jsString(Object value) {
        if(value==null)return "null";
        if(value instanceof java.util.List<?> values)return String.join(",",values.stream()
                .map(item->item==null?"":jsString(item)).toList());
        if(value instanceof Map<?,?>)return "[object Object]";
        return String.valueOf(value);
    }
}
