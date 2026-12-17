package com.vedicmeet.appserver.offer;
import java.util.Map;
import java.util.Set;

/** Node Joi removeSchema object-field compatibility; optional IDs really are optional. */
final class OfferRemovalInput {
    private static final Set<String> ALLOWED=Set.of("userId","offerRuleId","variantId","device_info","device_id");
    private OfferRemovalInput(){}
    static String error(Map<String,Object> body){
        if(body==null||!body.containsKey("userId"))return "\"userId\" is required";
        for(String field:new String[]{"userId","offerRuleId","variantId"}){
            if(!body.containsKey(field))continue;
            if(!(body.get(field) instanceof String text))return "\""+field+"\" must be a string";
            if(text.isEmpty())return "\""+field+"\" is not allowed to be empty";
        }
        for(String field:body.keySet())if(!ALLOWED.contains(field))return "\""+field+"\" is not allowed";
        return null;
    }
}
