package com.vedicmeet.appserver.support;

import com.vedicmeet.appserver.crypto.CryptoService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Only the pinned mobile/admin support refund Joi schema; never replaces handler input. */
public final class LegacySupportRefundValidation {
    private LegacySupportRefundValidation() { }
    public static Failure check(Map<String,?> body,Map<String,?> query,CryptoService crypto) {
        try {
            Map<String,Object> merged=new LinkedHashMap<>();if(body!=null)merged.putAll(body);if(query!=null)merged.putAll(query);
            Object input=merged,encrypted=merged.get("reqData");
            if(truthy(encrypted))input=encrypted instanceof String text?crypto.dataDecryption(text):"";
            if(!(input instanceof Map<?,?> values))return invalid("\"value\" must be of type object");
            if(!values.containsKey("requestFrom"))return invalid("\"requestFrom\" is required");
            Object from=values.get("requestFrom");
            if(!"admin".equals(from)&&!"consultant".equals(from))return invalid("\"requestFrom\" must be one of [admin, consultant]");
            for(String field:List.of("consultantformrequestId","refundReason")) {
                Failure bad=string(values,field,true,false);if(bad!=null)return bad;
            }
            Failure bad=string(values,"customerSupportId","admin".equals(from),!"admin".equals(from));if(bad!=null)return bad;
            Set<String> allowed=Set.of("requestFrom","consultantformrequestId","refundReason","customerSupportId");
            for(Object key:values.keySet())if(!allowed.contains(key))return invalid("\""+key+"\" is not allowed");
            return null;
        } catch(Exception failure) {return new Failure(500,response(500,true,"Internal server error during validation"));}
    }
    private static Failure string(Map<?,?> values,String key,boolean required,boolean allowEmpty) {
        if(!values.containsKey(key))return required?invalid("\""+key+"\" is required"):null;
        if(!(values.get(key) instanceof String text))return invalid("\""+key+"\" must be a string");
        return text.isEmpty()&&!allowEmpty?invalid("\""+key+"\" is not allowed to be empty"):null;
    }
    private static boolean truthy(Object v) {return v!=null&&!Boolean.FALSE.equals(v)&&!(v instanceof String s&&s.isEmpty())
            &&!(v instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));}
    private static Failure invalid(String message) {return new Failure(400,response(400,false,message));}
    private static Map<String,Object> response(int code,boolean error,String message) {
        return Map.of("code",code,"success",false,"error",error,"message",message,"result",List.of());
    }
    public record Failure(int status,Map<String,Object> body) { }
}
