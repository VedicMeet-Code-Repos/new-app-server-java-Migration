package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import java.util.*;
public interface EcommerceOnlineGateway {
    void requireReady();
    Map<String,Object> create(Document request);
    boolean signature(String order,String payment,String signature);
    Proof status(Document intent,String expectedPayment);
    /** READ-ONLY recovery,never another create call. Empty means insufficient evidence,not unpaid. */
    Map<String,Object> recoverCreate(Document intent);
    record Proof(String state,String gateway,String orderId,String paymentId,long amountPaise,String currency,String receipt,Date observedAt){
        public Proof{observedAt=observedAt==null?null:new Date(observedAt.getTime());}
        @Override public Date observedAt(){return observedAt==null?null:new Date(observedAt.getTime());}
        public boolean paid(){return "PAID".equals(state);}
        public Document document(){return new Document("state",state).append("gateway",gateway).append("orderId",orderId).append("paymentId",paymentId).append("amountPaise",amountPaise).append("currency",currency).append("receipt",receipt).append("observedAt",observedAt());}
    }
}
