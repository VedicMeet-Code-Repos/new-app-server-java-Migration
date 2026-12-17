package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.crypto.CryptoService;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import java.math.BigInteger;
import java.util.*;

/** Source listSchema validates merged/decrypted input; handlers still paginate ORIGINAL query. */
@Component
public class ConsultantHistoryInput {
    public record Page(int page,int limit,int skip){}
    public static final int MAX_LIMIT=1000;
    private final CryptoService crypto;
    public ConsultantHistoryInput(CryptoService crypto){this.crypto=crypto;}
    public void validateRequestHistory(Object body,Map<String,Object> query){
        Map<String,Object> merged=new LinkedHashMap<>();if(body instanceof Map<?,?> m)m.forEach((k,v)->merged.put(String.valueOf(k),v));else if(body instanceof List<?> list){for(int i=0;i<list.size();i++)merged.put(""+i,list.get(i));}merged.putAll(query);
        Object input=merged;
        if(truthy(merged.get("reqData"))){try{if(!(merged.get("reqData") instanceof String text))throw new IllegalArgumentException();input=crypto.dataDecryption(text);}catch(RuntimeException invalid){throw new Invalid(500,true,"Internal server error during validation");}}
        if(!(input instanceof Map<?,?> values))throw new Invalid(400,false,"\"value\" must be of type object");
        for(String key:List.of("page","limit"))if(values.containsKey(key)){
            Object value=values.get(key);if(!(value instanceof String text))throw new Invalid(400,false,"\""+key+"\" must be a string");
            if(text.isEmpty())throw new Invalid(400,false,"\""+key+"\" is not allowed to be empty");
        }
        for(Object key:values.keySet())if(!List.of("page","limit").contains(key))throw new Invalid(400,false,"\""+key+"\" is not allowed");
    }
    public static Map<String,Object> query(MultiValueMap<String,String> raw){
        Map<String,Object> out=new LinkedHashMap<>();if(raw==null)return out;
        raw.forEach((key,values)->{int bracket=key.indexOf('[');String field=bracket<0?key:key.substring(0,bracket);Object value=values.size()==1?values.get(0):new ArrayList<>(values);
            if(bracket>=0)value=key.endsWith("[]")?new ArrayList<>(values):new LinkedHashMap<>(Collections.singletonMap("nested",value));out.put(field,value);});return out;
    }
    public static Page page(Map<String,Object> query,boolean followUp){
        long page=parseInt(query.get("page"),1,followUp),limit=parseInt(query.get("limit"),followUp?10:20,followUp);
        if(followUp){page=Math.max(1,page);limit=Math.max(1,limit);}
        if(page<1||page>Integer.MAX_VALUE||limit<1||limit>MAX_LIMIT)throw new Rejected("Invalid history pagination");
        long skip=(page-1)*limit;if(skip>Integer.MAX_VALUE)throw new Rejected("Invalid history pagination");
        return new Page((int)page,(int)limit,(int)skip);
    }
    private static long parseInt(Object value,int fallback,boolean autoRadix){
        String s=string(value).strip().replaceFirst("^[\\s\\u00a0\\ufeff]+","");int sign=1,i=0;if(s.startsWith("-")||s.startsWith("+")){sign=s.charAt(0)=='-'?-1:1;i++;}
        int radix=10;if(autoRadix&&s.regionMatches(true,i,"0x",0,2)){radix=16;i+=2;}int start=i;
        while(i<s.length()&&Character.digit(s.charAt(i),radix)>=0&&s.charAt(i)<128)i++;
        if(i==start)return fallback;
        try{BigInteger n=new BigInteger(s.substring(start,i),radix).multiply(BigInteger.valueOf(sign));if(n.signum()==0)return fallback;
            if(n.compareTo(BigInteger.valueOf(Integer.MAX_VALUE))>0||n.compareTo(BigInteger.valueOf(Integer.MIN_VALUE))<0)throw new Rejected("Invalid history pagination");return n.longValue();}
        catch(NumberFormatException invalid){throw new Rejected("Invalid history pagination");}
    }
    static boolean truthy(Object v){return v!=null&&!Boolean.FALSE.equals(v)&&!(v instanceof String s&&s.isEmpty())&&!(v instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));}
    static String string(Object v){if(v==null)return "";if(v instanceof List<?> list)return String.join(",",list.stream().map(ConsultantHistoryInput::string).toList());if(v instanceof Map<?,?>)return "[object Object]";return String.valueOf(v);}
    public static final class Invalid extends RuntimeException {public final int status;public final boolean error;Invalid(int status,boolean error,String message){super(message);this.status=status;this.error=error;}}
    public static final class Rejected extends IllegalArgumentException {public Rejected(String message){super(message);}}
}
