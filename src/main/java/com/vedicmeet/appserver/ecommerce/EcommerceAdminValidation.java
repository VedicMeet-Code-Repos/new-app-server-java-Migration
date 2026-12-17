package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.springframework.stereotype.Component;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Only pinned admin Joi constructs; checks raw input without replacing the handler's body. */
@Component
public class EcommerceAdminValidation {
    private static final JsonNode SCHEMAS=load();private final CryptoService crypto;
    public EcommerceAdminValidation(CryptoService crypto){this.crypto=crypto;}
    private static JsonNode load(){try(var in=EcommerceAdminValidation.class.getResourceAsStream("/ecommerce-admin-joi-735a12d.json")){return new ObjectMapper().readTree(in).path("schemas");}catch(Exception bad){throw new ExceptionInInitializerError(bad);}}
    public static class Invalid extends IllegalArgumentException{Invalid(String message){super(message);}}
    public static class Envelope extends IllegalArgumentException{Envelope(){super("Internal server error during validation");}}
    public void validate(String kind,Map<String,Object> raw){Map<String,Object> input=raw;if(truthy(raw.get("reqData"))){try{input=crypto.decryptToMap(string(raw.get("reqData")));if(input==null)throw new IllegalArgumentException();}catch(RuntimeException invalid){throw new Envelope();}}JsonNode schema=SCHEMAS.get(kind);var it=schema.path("keys").fields();while(it.hasNext()){var e=it.next();String key=e.getKey();JsonNode field=e.getValue();if(!input.containsKey(key)){if("required".equals(field.path("flags").path("presence").asText()))fail(q(key)+" is required");}else check(key,input.get(key),field);}if(!schema.path("flags").path("unknown").asBoolean())for(String key:input.keySet())if(!schema.path("keys").has(key))fail(q(key)+" is not allowed");}
    static void check(String key,Object value,JsonNode f){String type=f.path("type").asText();for(JsonNode allowed:f.path("allow"))if(Objects.equals(allowed.isNull()?null:allowed.isBoolean()?allowed.asBoolean():allowed.asText(),value))return;if(f.path("flags").path("only").asBoolean()){List<String> values=new ArrayList<>();f.path("allow").forEach(v->values.add(v.asText()));fail(q(key)+(values.size()==1?" must be ["+values.get(0)+"]":" must be one of ["+String.join(", ",values)+"]"));}if("any".equals(type))return;if("string".equals(type)){if(!(value instanceof String))fail(q(key)+" must be a string");if("".equals(value))fail(q(key)+" is not allowed to be empty");return;}if("boolean".equals(type)){if(!(value instanceof Boolean)&&!"true".equalsIgnoreCase(string(value))&&!"false".equalsIgnoreCase(string(value)))fail(q(key)+" must be a boolean");return;}if("alternatives".equals(type)){if(!(value instanceof String||value instanceof List<?>||value instanceof Map<?,?>))fail(q(key)+" must be one of [string, array, object]");}}
    static String q(String v){return "\""+v+"\"";}static void fail(String m){throw new Invalid(m);}
}
