package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.core.io.schubfach.DoubleToDecimal;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.*;

/** Source-owned money/SDK/hash shapes. Provider observations never come from public request bodies. */
public final class EcommerceOnlinePlan {
    private EcommerceOnlinePlan(){}
    public static final String INTENTS="ecommerce_payment_intents",COMMANDS="java_ecommerce_payment_commands",CLAIMS="java_ecommerce_checkout_claims",RECEIPTS="java_ecommerce_payment_receipts";
    public static final List<String> BINDING=List.of("userId","cartId","merchantOrderId","gateway","amount","amountPaise","currency","pricingPlatform","cartHash","couponCode","couponId","shipping");
    public static String gateway(Map<String,Object> input){String value=string(first(input.get("gateway"),input.get("paymentGateway"),"PHONEPE")).toUpperCase(Locale.ROOT);if("WALLET".equals(value))throw new Rejected("USE_WALLET_PAYMENT_ROUTE");if(!List.of("PHONEPE","RAZORPAY").contains(value))throw new Rejected("INVALID_PAYMENT_GATEWAY");return value;}
    public static double amount(Map<String,Object> summary){double amount=number(first(summary.get("total"),0));if(!Double.isFinite(amount)||amount<=0||amount>9_000_000_000_000d||paise(amount)<=0)throw new Rejected("INVALID_PAYMENT_AMOUNT");return amount;}
    public static long paise(double amount){return (long)Math.floor(amount*100+0.5);}
    public static Document binding(Document intent){Document bound=new Document();for(String key:BINDING)bound.put(key,deep(intent.get(key)));return bound;}
    public static void requireBinding(Document intent,Document command){
        if(intent==null||command==null||!binding(intent).equals(command.get("binding"))||!(intent.get("amount") instanceof Number a)||!Double.isFinite(a.doubleValue())||a.doubleValue()<=0||a.doubleValue()>9_000_000_000_000d||!(intent.get("amountPaise") instanceof Number minor)||minor.doubleValue()<=0||minor.doubleValue()!=paise(a.doubleValue())||!"INR".equals(intent.get("currency"))||!List.of("PHONEPE","RAZORPAY").contains(intent.getString("gateway")))throw new Rejected("PAYMENT_INTENT_MIGRATION_REVIEW_REQUIRED");
        String gatewayOrder=intent.getString("gatewayOrderId");
        Object original=object(command.get("createObservation")).get("orderId"),completed=command.get("completedGatewayOrderId");
        boolean linked="ORDER_CREATED".equals(intent.get("status"))&&"COMPLETED".equals(command.get("state"))
                &&intent.get("orderId") instanceof ObjectId&&Objects.equals(intent.get("orderId"),command.get("orderId"));
        // The completion transaction removes SDK material but retains its already-verified order
        // identity. Never derive replay authority from a request or an unlinked/legacy command.
        if(completed!=null&&(!linked||!Objects.equals(gatewayOrder,completed)))throw new Rejected("PAYMENT_INTENT_CHANGED_REVIEW_REQUIRED");
        if(gatewayOrder!=null&&!gatewayOrder.isEmpty()&&!Objects.equals(gatewayOrder,original)
                &&!(original==null&&linked&&Objects.equals(gatewayOrder,completed)))throw new Rejected("PAYMENT_INTENT_CHANGED_REVIEW_REQUIRED");
    }
    public static boolean pending(Document intent){return List.of("INITIATED","PAYMENT_PENDING").contains(intent.getString("status"))&&intent.get("orderId")==null;}
    public static boolean expired(Document intent,Date now){return intent.get("expiresAt") instanceof Date expiry&&expiry.before(now);}
    public static Document intent(Map<String,Object> summary,Map<String,Object> input,Actor actor,Date now,ObjectId id,String merchant){double amount=amount(summary);String gateway=gateway(input);
        return new Document("_id",id).append("userId",actor.id()).append("cartId",EcommerceValues.id(summary.get("cartId"))).append("merchantOrderId",merchant).append("gateway",gateway).append("status","INITIATED").append("amount",numeric(amount)).append("amountPaise",paise(amount)).append("currency","INR").append("pricingPlatform",platform(first(input.get("platform"),input.get("appPlatform"),input.get("deviceType")))).append("cartHash",cartHash(summary)).append("couponCode",first(summary.get("couponCode"))).append("couponId",EcommerceValues.id(summary.get("couponId"))).append("couponUsageReserved",summary.get("couponId")!=null).append("shipping",new Document(EcommerceCodPlan.shipping(input))).append("expiresAt",new Date(now.getTime()+1_200_000)).append("createdAt",now).append("updatedAt",now).append("__v",0);}
    public static Document request(Document intent,Document user){Map<String,Object> shipping=object(intent.get("shipping")),details=object(user.get("details"));Document payload=new Document("gateway",intent.getString("gateway").toLowerCase(Locale.ROOT)).append("merchantOrderId",intent.get("merchantOrderId")).append("paidAmount",intent.get("amount")).append("amountPaise",intent.get("amountPaise")).append("userId",string(intent.get("userId")));
        if("PHONEPE".equals(intent.get("gateway")))payload.append("mobileNumber",first(shipping.get("phone"),details.get("phone"),user.get("phone"))).append("email",first(details.get("email"),user.get("email"))).append("shortName",first(shipping.get("fullName"),user.get("name"),"Vedic Meet User")).append("udf5","ecommerce").append("expireAfter",1200);else payload.append("currency","INR");return payload;}
    public static Map<String,Object> publicCreate(Document intent,Map<String,Object> gateway){Map<String,Object> out=map("paymentIntentId",string(intent.get("_id")),"merchantOrderId",intent.get("merchantOrderId"),"amount",intent.get("amount"),"amountPaise",intent.get("amountPaise"),"currency","INR","gateway",intent.get("gateway"),"orderId",gateway.get("orderId"));
        if("PHONEPE".equals(intent.get("gateway"))){for(String key:List.of("merchantId","environment","token","state"))out.put(key,first(gateway.get(key)));out.put("expireAt",gateway.get("expireAt")!=null?gateway.get("expireAt"):intent.get("expiresAt"));}
        else{out.put("key",first(gateway.get("key")));out.put("receipt",first(gateway.get("receipt")));out.put("expireAt",intent.get("expiresAt"));}out.replaceAll((key,value)->value instanceof Date date?new java.time.format.DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(date.toInstant()):value);return out;}
    public static Object deep(Object value){if(value instanceof Document d){Document copy=new Document();d.forEach((k,v)->copy.put(k,deep(v)));return copy;}if(value instanceof Map<?,?> m){Document copy=new Document();m.forEach((k,v)->copy.put(String.valueOf(k),deep(v)));return copy;}if(value instanceof List<?> list)return list.stream().map(EcommerceOnlinePlan::deep).toList();if(value instanceof Date date)return new Date(date.getTime());return value;}
    public static Document copy(Document d){return (Document)deep(d);}
    public static String cartHash(Map<String,Object> summary){List<Map<String,Object>> rows=new ArrayList<>();for(Object raw:list(summary.get("items"))){var item=object(raw);rows.add(map("productId",string(first(item.get("productId"))),"quantity",number(first(item.get("quantity"),0)),"addons",addons(item.get("addons")),"lineTotal",number(first(item.get("lineTotal"),0)),"linePayable",number(first(item.get("linePayable"),0))));}
        String json=jsJson(map("items",rows,"couponCode",first(summary.get("couponCode")),"total",number(first(summary.get("total"),0)),"discountAmount",number(first(summary.get("discountAmount"),0))));
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    static String jsJson(Object value){if(value==null)return "null";if(value instanceof Number n)return jsNumber(n.doubleValue());if(value instanceof Boolean b)return b.toString();if(value instanceof List<?> list)return "["+String.join(",",list.stream().map(EcommerceOnlinePlan::jsJson).toList())+"]";if(value instanceof Map<?,?> map){List<String> fields=new ArrayList<>();map.forEach((k,v)->fields.add(quote(String.valueOf(k))+":"+jsJson(v)));return "{"+String.join(",",fields)+"}";}return quote(string(value));}
    static String jsNumber(double value){if(!Double.isFinite(value))return "null";if(value==0)return "0";BigDecimal decimal=new BigDecimal(DoubleToDecimal.toString(value)).stripTrailingZeros();if(decimal.precision()==2){BigDecimal one=new BigDecimal(value).round(new java.math.MathContext(1,java.math.RoundingMode.HALF_EVEN)).stripTrailingZeros();if(Double.parseDouble(one.toString())==value)decimal=one;}double abs=Math.abs(value);if(abs>=1e-6&&abs<1e21)return decimal.toPlainString();String digits=decimal.unscaledValue().abs().toString();int exponent=digits.length()-decimal.scale()-1;return (value<0?"-":"")+digits.charAt(0)+(digits.length()>1?"."+digits.substring(1):"")+"e"+(exponent>=0?"+":"")+exponent;}
    private static String quote(String text){StringBuilder out=new StringBuilder("\"");for(int i=0;i<text.length();i++){char c=text.charAt(i);switch(c){case '"'->out.append("\\\"");case '\\'->out.append("\\\\");case '\b'->out.append("\\b");case '\f'->out.append("\\f");case '\n'->out.append("\\n");case '\r'->out.append("\\r");case '\t'->out.append("\\t");default->{boolean lone=Character.isSurrogate(c)&&!(Character.isHighSurrogate(c)&&i+1<text.length()&&Character.isLowSurrogate(text.charAt(i+1)))&&!(Character.isLowSurrogate(c)&&i>0&&Character.isHighSurrogate(text.charAt(i-1)));if(c<32||lone)out.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else out.append(c);}}}return out.append('"').toString();}
}
