package com.vedicmeet.appserver.offer;

import java.util.Map;
import java.util.Set;

/** Source Joi17.13.3 appliedCouponSchema. No trimming/ObjectId validation before the service. */
final class OfferActiveInput {
    private static final Set<String> FIELDS=Set.of("userId","device_info","device_id");
    private OfferActiveInput(){}
    static String error(Map<String,Object> input){
        if(input==null||!input.containsKey("userId"))return "\"userId\" is required";
        if(!(input.get("userId") instanceof String id))return "\"userId\" must be a string";
        if(id.isEmpty())return "\"userId\" is not allowed to be empty";
        for(String key:input.keySet())if(!FIELDS.contains(key))return "\""+key+"\" is not allowed";
        return null;
    }
}
