package com.vedicmeet.appserver.offer;

import java.math.BigDecimal;
import java.util.*;

/** Joi17.13.3 eligibleSchema compatibility; optional context is validated even when the engine ignores it. */
final class OfferEligibilityInput {
    private static final Set<String> FIELDS=Set.of("userId","mode","consultantId","consultationCount","consultantStatus","device_info","device_id");
    private OfferEligibilityInput(){}
    static String error(Map<String,Object> input){
        Map<String,Object> body=input==null?Map.of():input;
        if(!body.containsKey("userId"))return "\"userId\" is required";
        String error=stringError(body.get("userId"),"userId");if(error!=null)return error;
        if(body.containsKey("mode")&&!oneOf(body.get("mode"),"CHAT","CALL"))return "\"mode\" must be one of [CHAT, CALL]";
        if(body.containsKey("consultantId")){error=stringError(body.get("consultantId"),"consultantId");if(error!=null)return error;}
        if(body.containsKey("consultationCount")){error=countError(body.get("consultationCount"));if(error!=null)return error;}
        if(body.containsKey("consultantStatus")&&!oneOf(body.get("consultantStatus"),"ONLINE","OFFLINE"))return "\"consultantStatus\" must be one of [ONLINE, OFFLINE]";
        for(String name:body.keySet())if(!FIELDS.contains(name))return "\""+name+"\" is not allowed";
        return null;
    }
    private static String stringError(Object raw,String name){
        if(!(raw instanceof String value))return "\""+name+"\" must be a string";
        return value.isEmpty()?"\""+name+"\" is not allowed to be empty":null;
    }
    private static boolean oneOf(Object raw,String a,String b){return a.equals(raw)||b.equals(raw);}
    private static String countError(Object raw){
        String label="\"consultationCount\"";double value;
        if(raw instanceof Number number)value=number.doubleValue();
        else if(raw instanceof String string){
            String text=OfferSegmentPolicy.trimNumeric(string);
            if(!text.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?"))return label+" must be a number";
            try{value=Double.parseDouble(text);}catch(NumberFormatException invalid){return label+" must be a number";}
            if(!Double.isFinite(value))return label+" must be a safe number";
            if(text.matches(".*[eE].*")){
                String original=significant(text),actual=value==0?"":BigDecimal.valueOf(value).stripTrailingZeros().unscaledValue().abs().toString();
                if(!original.equals(actual))return label+" must be a safe number";
            }else if(value==0||Math.abs(value)>=1e-6&&Math.abs(value)<1e21){
                String actual=value==0?"0":BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
                if(!actual.equals(normalizeDecimal(text)))return label+" must be a safe number";
            }
        }else return label+" must be a number";
        if(Double.isInfinite(value))return label+" cannot be infinity";
        if(Double.isNaN(value))return label+" must be a number";
        if(Math.abs(value)>9007199254740991d)return label+" must be a safe number";
        if(value!=Math.rint(value))return label+" must be an integer";
        if(value<0)return label+" must be greater than or equal to 0";return null;
    }
    private static String significant(String value){return value.replaceFirst("[eE][+-]?[0-9]+$","")
            .replaceFirst("\\.","").replaceFirst("0+$","").replaceFirst("^[+-]?0*","");}
    private static String normalizeDecimal(String value){
        String text=value.replaceFirst("^\\+","").replaceFirst("\\.0*$","");
        if(text.startsWith("-."))text="-0."+text.substring(2);else if(text.startsWith("."))text="0"+text;
        text=text.replaceFirst("^(-?)0+([0-9])","$1$2");
        if(text.contains(".")&&text.endsWith("0"))text=text.replaceFirst("0+$","");
        return "-0".equals(text)?"0":text;
    }
}
