package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pinned notification Joi constructs only. Validates, but never replaces the raw handler input. */
@Component
public class NotificationRequestValidation {
    private static final JsonNode SCHEMAS;
    static {
        try(var input=NotificationRequestValidation.class.getResourceAsStream("/notification-joi-schema.json")) {
            if(input==null)throw new IllegalStateException("Notification schema resource missing");
            SCHEMAS=new ObjectMapper().readTree(input).path("schemas");
        } catch(Exception error) {throw new ExceptionInInitializerError(error);}
    }
    private final CryptoService crypto;
    public NotificationRequestValidation(CryptoService crypto) {this.crypto=crypto;}

    public Failure check(String schema,Map<String,?> body,Map<String,?> query) {
        try {
            Map<String,Object> merged=new LinkedHashMap<>();
            if(body!=null)merged.putAll(body);if(query!=null)merged.putAll(query);
            Object input=merged,encrypted=merged.get("reqData");
            if(truthy(encrypted))input=encrypted instanceof String s ? crypto.dataDecryption(s) : "";
            JsonNode fields=SCHEMAS.path(schema).path("keys");
            if(fields.isMissingNode())throw new IllegalStateException("Unsupported notification schema");
            if(!(input instanceof Map<?,?> values))return invalid("\"value\" must be of type object");
            var entries=fields.fields();
            while(entries.hasNext()) {
                var field=entries.next();String key=field.getKey(),quoted="\""+key+"\"";JsonNode rule=field.getValue();
                if(!values.containsKey(key)) {
                    if("required".equals(rule.path("flags").path("presence").asText()))return invalid(quoted+" is required");
                    continue;
                }
                Object value=values.get(key);
                if(rule.path("flags").path("only").asBoolean()) {
                    List<String> allowed=new ArrayList<>();rule.path("allow").forEach(v->allowed.add(v.asText()));
                    if(!(value instanceof String text) || !allowed.contains(text))return invalid(quoted+" must be one of ["+String.join(", ",allowed)+"]");
                }
                if(!"string".equals(rule.path("type").asText()))throw new IllegalStateException("Unsupported notification rule");
                if(!(value instanceof String text))return invalid(quoted+" must be a string");
                if(text.isEmpty())return invalid(quoted+" is not allowed to be empty");
            }
            for(Object key:values.keySet())if(!fields.has(String.valueOf(key)))return invalid("\""+key+"\" is not allowed");
            return null;
        } catch(Exception failure) {
            return new Failure(500,response(500,true,"Internal server error during validation"));
        }
    }

    private Failure invalid(String message) {return new Failure(400,response(400,false,message));}
    private static Map<String,Object> response(int code,boolean error,String message) {
        Map<String,Object> result=new LinkedHashMap<>();result.put("code",code);result.put("success",false);
        result.put("error",error);result.put("message",message);result.put("result",List.of());return result;
    }
    private boolean truthy(Object value) {
        if(value==null || Boolean.FALSE.equals(value))return false;
        if(value instanceof String text)return !text.isEmpty();
        return !(value instanceof Number n) || (n.doubleValue()!=0 && !Double.isNaN(n.doubleValue()));
    }
    public record Failure(int status,Map<String,Object> body) { }
}
