package com.vedicmeet.appserver.ecommerce;
import org.bson.Document;
import java.util.Date;
public interface EcommerceShippingGateway {
    record Proof(String state,String providerId,String channelId,Date observedAt){public Proof{observedAt=observedAt==null?null:new Date(observedAt.getTime());}public Date observedAt(){return observedAt==null?null:new Date(observedAt.getTime());}public Document document(){return new Document("state",state).append("providerId",providerId).append("channelId",channelId).append("observedAt",observedAt());}}
    class NotDispatched extends IllegalStateException{public NotDispatched(){super("SHIPROCKET_UNAVAILABLE_BEFORE_DISPATCH");}}
    void requireReady();
    Proof cancel(Document order);
    Proof inspect(Document order);
}
