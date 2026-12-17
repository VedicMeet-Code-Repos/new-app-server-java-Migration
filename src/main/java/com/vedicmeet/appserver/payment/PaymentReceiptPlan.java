package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;
import java.util.Objects;

/** Immutable server-only delivery authority, never bound from an HTTP/Socket.IO body. */
public final class PaymentReceiptPlan {
    public enum Channel { EMAIL,CLEVERTAP }
    static final JsonWriterSettings JSON=JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build();
    private final String id,token,hash;
    private final Channel channel;
    private final Document work;
    PaymentReceiptPlan(Document work,Channel channel,String token){
        this.work=copy(work);this.id=work.getString("_id");this.channel=Objects.requireNonNull(channel);this.token=token;this.hash=work.getString("deliveryHash");
        if(id==null||!id.matches("PAYMENT_RECEIPT:[a-f0-9]{24}")||token==null||token.isBlank()||hash==null||!hash.matches("[a-f0-9]{64}"))throw PaymentReceiptPayloads.failure("PLAN_INVALID");
    }
    public String id(){return id;} public Channel channel(){return channel;} public String token(){return token;} public String hash(){return hash;}
    public Document payload(){return copy(work.get("payload",Document.class));}
    public String email(){return work.get("targets",Document.class).getString("email");}public String identity(){return work.get("targets",Document.class).getString("identity");}
    public Document event(){return copy(work.get("event",Document.class));}
    Document work(){return copy(work);}
    static Document copy(Document value){if(value==null)throw PaymentReceiptPayloads.failure("PLAN_INVALID");return Document.parse(value.toJson(JSON));}
    @Override public String toString(){return "PaymentReceiptPlan[redacted]";}
}
