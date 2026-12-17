package com.vedicmeet.appserver.call;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Current Node utils/functions/session-accessibilities.js; shared by join and waitlist reads. */
public final class SessionAccessibilities {
    private SessionAccessibilities() {}
    public static List<String> resolve(Map<String,?> entry) {
        Map<?,?> info=map(entry==null?null:entry.get("session_info")),coupon=map(entry==null?null:entry.get("coupon"));
        String mode=normalize(info.get("mode"));
        if(entry!=null && "session".equals(entry.get("used_for")) || "video".equals(mode))return List.of("chat","audio","video");
        if(fixedChatOnly(coupon,mode))return List.of("chat");
        Object id=truthy(coupon.get("_id"))?coupon.get("_id"):coupon.get("couponId");
        String legacyId=id==null?null:id.toString();
        if("audio".equals(mode) || "67d195c835f0c73d7a488f7d".equals(legacyId) || "680218a0e65f3c49bcc45cc2".equals(legacyId)
                || includes(modes(coupon),"CALL") || "chat".equals(mode))return List.of("chat","audio");
        return List.of("chat");
    }
    public static boolean fixedChatOnly(Map<?,?> coupon,String sessionMode) {
        if(coupon==null || coupon.isEmpty())return false;
        Object pricing=truthy(coupon.get("pricingType"))?coupon.get("pricingType"):coupon.get("type");
        if(!"FIXED".equals(pricing))return false;
        Object modes=modes(coupon);String book=normalize(truthy(coupon.get("bookMode"))?coupon.get("bookMode"):sessionMode);
        if("CHAT".equals(coupon.get("variantMode")) && !includes(modes,"CALL"))return true;
        if(modes instanceof List<?> list && list.size()==1 && "CHAT".equals(list.get(0)))return true;
        int length=modes instanceof List<?> list?list.size():modes instanceof String s?s.length():-1;
        return "chat".equals(book) && length>0 && !includes(modes,"CALL");
    }
    private static Object modes(Map<?,?> coupon){Object value=coupon.get("applicableModes");return truthy(value)?value:List.of();}
    private static boolean includes(Object modes,String value){
        if(modes instanceof List<?> list)return list.contains(value);
        if(modes instanceof String text)return text.contains(value);
        throw new IllegalStateException("INVALID_SESSION_APPLICABLE_MODES");
    }
    private static String normalize(Object mode){String value=string(truthy(mode)?mode:"").toLowerCase(Locale.ROOT);
        return "call".equals(value)||"audio".equals(value)?"audio":"video".equals(value)?"video":"chat";}
    private static String string(Object value){
        if(value==null)return "";
        if(value instanceof List<?> list)return list.stream().map(SessionAccessibilities::string).collect(java.util.stream.Collectors.joining(","));
        if(value instanceof Map)return "[object Object]";return String.valueOf(value);
    }
    private static boolean truthy(Object value){return value!=null && !Boolean.FALSE.equals(value)
            && (!(value instanceof String s)||!s.isEmpty()) && (!(value instanceof Number n)||n.doubleValue()!=0 && !Double.isNaN(n.doubleValue()));}
    private static Map<?,?> map(Object value){return value instanceof Map<?,?> m?m:Map.of();}
}
