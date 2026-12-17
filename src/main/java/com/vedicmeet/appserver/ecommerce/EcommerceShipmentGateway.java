package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import java.util.Date;

/** Mutation acknowledgement and independent bound provider proof are deliberately separate. */
public interface EcommerceShipmentGateway {
    final class NotDispatched extends RuntimeException { public NotDispatched(){super("SHIPROCKET_UNAVAILABLE_BEFORE_DISPATCH");} }
    record Proof(String state,String providerId,String shipmentId,String channelId,String awb,
                 Document tracking,Document raw,Date observedAt) {
        public Proof {tracking=tracking==null?new Document():EcommerceOnlinePlan.copy(tracking);raw=raw==null?new Document():EcommerceOnlinePlan.copy(raw);observedAt=observedAt==null?null:new Date(observedAt.getTime());}
        @Override public Document tracking(){return EcommerceOnlinePlan.copy(tracking);}@Override public Document raw(){return EcommerceOnlinePlan.copy(raw);}
        @Override public Date observedAt(){return observedAt==null?null:new Date(observedAt.getTime());}
        public Document document(){return new Document("state",state).append("providerId",providerId).append("shipmentId",shipmentId).append("channelId",channelId).append("awb",awb).append("tracking",tracking()).append("raw",raw()).append("observedAt",observedAt());}
        public static Proof from(Document d){return new Proof(d.getString("state"),d.getString("providerId"),d.getString("shipmentId"),d.getString("channelId"),d.getString("awb"),new Document(EcommerceOrderModels.object(d.get("tracking"))),new Document(EcommerceOrderModels.object(d.get("raw"))),EcommerceValues.date(d.get("observedAt")));}
    }
    void requireReady();
    Document dispatch(Document command,Document order,Document user);
    Proof inspect(Document command,Document order);
}
