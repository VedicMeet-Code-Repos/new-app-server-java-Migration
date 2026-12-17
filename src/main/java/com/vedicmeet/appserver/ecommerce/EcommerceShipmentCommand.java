package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Private command protocol. No input or provider document is an authorization decision. */
public final class EcommerceShipmentCommand {
    public static final String COLLECTION="java_ecommerce_shipment_commands";
    public static final String POINTER="javaEcommerceShipmentCommand";
    public enum Operation { CREATE, AWB, PICKUP, SYNC }
    public enum RefundMode { LEGACY_SYNC, ATOMIC_ALL }
    private EcommerceShipmentCommand() {}
    public static Document input(Operation operation,Map<String,Object> body) {
        Object courier=operation==Operation.AWB?body.get("courierId"):null;
        if(truthy(courier) && !(courier instanceof Number||courier instanceof String)) throw new Rejected("INVALID_SHIPROCKET_COURIER_ID");
        if(truthy(courier) && !string(courier).matches("[0-9]{1,16}")) throw new Rejected("INVALID_SHIPROCKET_COURIER_ID");
        return new Document("operation",operation.name()).append("force",operation==Operation.CREATE&&truthy(body.get("force")))
                .append("courierId",operation==Operation.AWB?first(courier):"");
    }
    public static String commandId(ObjectId order,String key) {
        if(key==null||key.isBlank()) return "SHIPMENT:"+UUID.randomUUID();
        if(!key.matches("[!-~]{1,128}")) throw new Rejected("INVALID_IDEMPOTENCY_KEY");
        return "SHIPMENT:"+hash(order.toHexString()+"\n"+key);
    }
    public static Document orderFence(Document order) {
        return new Document("_id",order.get("_id")).append(EcommerceSharePlan.VERSION,order.get(EcommerceSharePlan.VERSION))
                .append("orderStatus",order.get("orderStatus")).append("shippingStatus",order.get("shippingStatus"))
                .append(POINTER,order.get(POINTER));
    }
    public static void noActiveShipment(Document order) {
        if(order.containsKey(POINTER)&&order.get(POINTER)!=null)throw new Rejected("SHIPMENT_PENDING");
    }
    public static String binding(Document order) {
        Document value=EcommerceCancelPlan.binding(order);
        for(String key:List.of("shipping","items","createdAt","shiprocketShipmentId","awbCode","orderStatus","shippingStatus","walletRefunded"))value.put(key,order.get(key));
        return hash(canonical(value));
    }
    static String canonical(Object value) {
        try{return new ObjectMapper().writeValueAsString(normalize(value));}catch(Exception invalid){throw new Rejected("SHIPMENT_BINDING_INVALID");}
    }
    private static Object normalize(Object value) {
        if(value instanceof ObjectId id)return id.toHexString();if(value instanceof Date d)return d.getTime();
        if(value instanceof Map<?,?> map){Map<String,Object> out=new TreeMap<>();map.forEach((k,v)->out.put(String.valueOf(k),normalize(v)));return out;}
        if(value instanceof List<?> list)return list.stream().map(EcommerceShipmentCommand::normalize).toList();
        if(value instanceof Number n){if(!Double.isFinite(n.doubleValue()))throw new Rejected("SHIPMENT_BINDING_INVALID");return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();}
        return value;
    }
    static String hash(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception impossible){throw new IllegalStateException("SHA256_REQUIRED");}}
    public static String providerNumber(Object value){return EcommerceCancelPlan.providerId(new Document("shiprocketOrderId",value));}
    static String verifiedStatus(Object raw){
        String state=EcommerceShipmentPlan.normalized(raw);
        if(!Set.of("CONFIRMED","NEW","PENDING","INVOICED","AWB_ASSIGNED","LABEL_GENERATED","MANIFEST_GENERATED","PICKUP_SCHEDULED","PICKUP_GENERATED","PICKUP_QUEUED","PICKUP_QUEUE","PICKUP_RESCHEDULED","PICKUP_ERROR","READY_TO_SHIP","PACKED","SHIPPED","IN_TRANSIT","PICKED_UP","REACHED_DESTINATION_HUB","REACHED_AT_DESTINATION","DELIVERED","OUT_FOR_DELIVERY","OUT_FOR_DELIVERY_OTP_BASED","CANCELED","CANCELLED","CANCELLATION_REQUESTED","RTO","RTO_INITIATED","RTO_DELIVERED","RTO_ACKNOWLEDGED","RTO_IN_TRANSIT","RETURNED","LOST","OUT_FOR_PICKUP","PICKUP_EXCEPTION","UNDELIVERED","DELAYED","PARTIAL_DELIVERED","DESTROYED","DAMAGED","FULFILLED","MISROUTED","RTO_NDR","RTO_OFD","SELF_FULFILLED","DISPOSED_OFF","QC_FAILED","REACHED_WAREHOUSE","CUSTOM_CLEARED","IN_FLIGHT","HANDOVER_TO_COURIER","SHIPMENT_BOOKED","BOX_PACKING").contains(state))throw new Rejected("SHIPMENT_STATUS_UNVERIFIED");
        return state;
    }
    /** Native writes must reproduce Mongoose save middleware for newly appended subdocuments. */
    static void stampSavedHistory(Document before,Document changes,Date now){
        if(!(changes.get("statusHistory") instanceof List<?> entries))return;
        int original=list(before.get("statusHistory")).size();List<Object> saved=new ArrayList<>();
        for(int i=0;i<entries.size();i++){Document entry=new Document(EcommerceOrderModels.object(entries.get(i)));if(i>=original){entry.putIfAbsent("createdAt",now);entry.put("updatedAt",now);}saved.add(entry);}
        changes.put("statusHistory",saved);
    }
    public static Document sanitized(Map<String,Object> raw){return new Document(safeMap(raw,0,new int[]{0}));}
    private static Map<String,Object> safeMap(Map<?,?> map,int depth,int[] count){
        if(depth>16||++count[0]>20000)throw new Rejected("SHIPROCKET_RESPONSE_INVALID");
        Map<String,Object> out=new LinkedHashMap<>();for(var e:map.entrySet()){
            String k=String.valueOf(e.getKey()),compact=k.replaceAll("[^a-zA-Z0-9]","").toLowerCase(Locale.ROOT);
            if(k.startsWith("$")||k.contains(".")||k.indexOf('\0')>=0||compact.matches(".*(password|secret|token|authorization|credential|apikey|cookie).*"))continue;
            out.put(k,safeValue(e.getValue(),depth+1,count));
        }return out;
    }
    private static Object safeValue(Object v,int depth,int[] count){
        if(depth>16||++count[0]>20000)throw new Rejected("SHIPROCKET_RESPONSE_INVALID");
        if(v instanceof Map<?,?> m)return safeMap(m,depth,count);if(v instanceof List<?> l){List<Object> out=new ArrayList<>();for(Object x:l)out.add(safeValue(x,depth+1,count));return out;}
        if(v==null||v instanceof String||v instanceof Boolean||v instanceof Number||v instanceof Date||v instanceof ObjectId)return v;
        throw new Rejected("SHIPROCKET_RESPONSE_INVALID");
    }
}
