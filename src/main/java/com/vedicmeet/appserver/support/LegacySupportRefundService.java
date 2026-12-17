package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.util.Map;

/**
 * Pinned Node support.js legacy refund, NOT the modern waitlist refund. Both
 * source wallet helpers reference an unbound dataEncryption before any update.
 * Only reads/decryption/failures belong here; no invented financial success.
 */
@Service
public class LegacySupportRefundService {
    private final MongoTemplate mongo;
    private final CryptoService crypto;
    public LegacySupportRefundService(MongoTemplate mongo,CryptoService crypto) {this.mongo=mongo;this.crypto=crypto;}

    public Document refund(Map<String,Object> input) {
        Map<String,Object> body=input==null?Map.of():input;Object from=body.get("requestFrom");
        if("admin".equals(from)) {
            Document support=mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES)
                    .find(new Document("_id",id(body.get("customerSupportId"),"_id","customer_support_queries"))).first();
            if(support==null)throw new IllegalStateException("INVALID_CUSTOMER_SUPPORT_ID");
        }
        if(!"consultant".equals(from)&&!"admin".equals(from))throw new IllegalStateException("INVALID_ORDER_HISTORY_ID");
        Document form=mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS)
                .find(new Document("_id",id(body.get("consultantformrequestId"),"_id","consultantformrequests"))).first();
        if(form==null)throw new IllegalStateException("INVALID_ORDER_HISTORY_ID");
        if(sourceBoolean(form.get("isAmountRefunded")))throw new IllegalStateException("AMOUNT_ALREADY_REFUNDED");
        // Node starts both reads through Promise.all. Neither helper can reach a write.
        Document userWallet=wallet("userId",form.get("userId"));
        Document consultantWallet=wallet("consultantId",form.get("consultantId"));
        if(userWallet==null||consultantWallet==null)
            throw new IllegalStateException("Cannot read properties of null (reading 'coins')");
        crypto.dataDecryption(cipher(userWallet));crypto.dataDecryption(cipher(consultantWallet));
        throw new IllegalStateException("dataEncryption is not defined");
    }

    private Document wallet(String field,Object actor) {
        return mongo.getCollection(Collections.WALLETS).find(new Document(field,id(actor,field,"wallets")))
                .projection(new Document("coins",1)).first();
    }
    private String cipher(Document wallet) {Object value=wallet.get("coins");return value==null?null:String.valueOf(value);}
    private ObjectId id(Object value,String field,String model) {
        if(value instanceof ObjectId oid)return oid;
        if(value instanceof String text&&ObjectId.isValid(text))return new ObjectId(text);
        if(value==null)return null;
        String type=value instanceof String?"string":value instanceof Number?"number":"Object";
        throw new IllegalArgumentException("Cast to ObjectId failed for value \""+value+"\" (type "+type+") at path \""+field+"\" for model \""+model+"\"");
    }
    private boolean sourceBoolean(Object value) {
        return Boolean.TRUE.equals(value)||Integer.valueOf(1).equals(value)||Long.valueOf(1).equals(value)
                ||Double.valueOf(1).equals(value)||"true".equals(value)||"1".equals(value)||"yes".equals(value);
    }
}
