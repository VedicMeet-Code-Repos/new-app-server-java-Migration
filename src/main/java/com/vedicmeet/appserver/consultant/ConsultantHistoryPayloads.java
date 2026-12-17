package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import static com.vedicmeet.appserver.consultant.ConsultantHistoryInput.*;

/** Pure source response transforms. No DB, crypto, media fetch, billing or provider effect. */
public final class ConsultantHistoryPayloads {
    private ConsultantHistoryPayloads(){}
    public static Map<String,Object> request(Document row,boolean bank,String media,ObjectMapper mapper){
        Map<String,Object> out=new LinkedHashMap<>();copy(row,out,"_id","requestType");Object status=castStatus(row);if(status!=Missing.VALUE)out.put("approveStatus",status);
        Object review=castString(row.get("review"));out.put("review",truthy(review)?review:"");copyDate(row,out,"createdAt");copyDate(row,out,"updatedAt");
        Object current=parse(row.get("currentData"),mapper),next=parse(row.get("newData"),mapper);
        out.put("currentData",enrich(current,bank,media));out.put("newData",enrich(next,bank,media));
        double n=status instanceof Number number?number.doubleValue():Double.NaN;
        out.put("statusLabel",n==1?"Pending":n==2?"Approved":n==3?"Rejected":"Unknown");
        boolean edit=(bank?"BANK_EDIT":"PAN_EDIT").equals(row.get("requestType"));
        out.put("title",edit?"Edit access request":bank?(truthy(current)?"Bank details update":"Bank details submitted"):(truthy(current)?"PAN card update":"PAN card submitted"));return out;
    }
    private enum Missing {VALUE}
    private static Object castStatus(Document row){if(!row.containsKey("approveStatus"))return 1;Object v=row.get("approveStatus");if(v==null||"".equals(v))return null;if(v instanceof Boolean b)return b?1:0;try{String text=v.toString().trim();double n=text.isEmpty()?0:Double.parseDouble(text);return Double.isNaN(n)?Missing.VALUE:numeric(n);}catch(RuntimeException invalid){return Missing.VALUE;}}
    private static Object castString(Object v){return v==null||v instanceof String||v instanceof Number||v instanceof Boolean?v==null?null:string(v):null;}
    private static Object parse(Object value,ObjectMapper mapper){value=castString(value);if(!truthy(value))return null;try{return mapper.readerFor(Object.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(string(value));}catch(Exception invalid){return null;}}
    private static Object enrich(Object value,boolean bank,String media){if(!truthy(value))return null;Map<String,Object> map=spread(value);String a=bank?"attachment":"panImage",b=bank?"attachmentUrl":"pancardImage";String url=resolve(media,map.get(a),map.get(b));map.put(a,url);map.put(b,url);return map;}
    private static Map<String,Object> spread(Object value){Map<String,Object> out=new LinkedHashMap<>();if(value instanceof Map<?,?> m)m.forEach((k,v)->out.put(String.valueOf(k),v));else if(value instanceof List<?> list){for(int i=0;i<list.size();i++)out.put(""+i,list.get(i));}else if(value instanceof String s){for(int i=0;i<s.length();i++)out.put(""+i,String.valueOf(s.charAt(i)));}return out;}
    static String resolve(String media,Object... candidates){for(Object value:candidates){String unwrapped=unwrap(value,0);if(unwrapped.isEmpty())continue;if(unwrapped.matches("(?is)^https?://.*"))return unwrapped;return media+unwrapped.replaceFirst("^/","");}return "";}
    private static String unwrap(Object value,int depth){if(!truthy(value)||depth>32)return "";if(value instanceof Map<?,?> map){for(String field:List.of("path","uri","url","location"))if(truthy(map.get(field)))return unwrap(map.get(field),depth+1);return "";}if(!(value instanceof String s))return "";s=s.strip();if(s.isEmpty()||s.equals("[object Object]"))return "";
        var doubled=Pattern.compile("https?://[^/]+/(https?://.+)$",Pattern.CASE_INSENSITIVE).matcher(s);if(doubled.find())return doubled.group(1);if(Pattern.compile("^/(var|tmp|private|Users|home)\\b").matcher(s).find())return "";return s;}
    public static Map<String,Object> followUp(Document c,String media){
        Document cons=first(c.get("_historyConsultant")),user=first(c.get("_historyUser")),wl=first(c.get("_historyWaitlist"));Map<String,Object> out=new LinkedHashMap<>();copy(c,out,"_id","callSid","dayKey","createdAt","updatedAt");
        reference(c,out,"consultantId",cons);reference(c,out,"userId",user);reference(c,out,"waitlistId",wl);
        String id=string(c.get("_id"));out.put("orderId",truthy(wl.get("orderId"))?wl.get("orderId"):id.isEmpty()?"FOLLOWUP":id.substring(Math.max(0,id.length()-8)).toUpperCase(Locale.ROOT));
        Object status=truthy(c.get("status"))?c.get("status"):"completed";out.put("status",status);out.put("isConsultantCompleted",status);
        double seconds=number(c.get("duration"));if(!Double.isFinite(seconds))seconds=0;
        out.put("duration",numeric(seconds));out.put("durationFormatted",seconds>0?(seconds>=60?numberText(Math.floor(seconds/60))+" min "+numberText(seconds%60)+" sec":numberText(seconds)+" sec"):"0 sec");
        out.put("totalUserUsedCallMinutes",numeric(Math.max(1,Math.floor(seconds/60+.5))));Object recording=truthy(c.get("recordingUrl"))?c.get("recordingUrl"):null;out.put("recordingUrl",recording);out.put("recordingUrls",recording==null?List.of():List.of(recording));out.put("recordings",recording==null?List.of():List.of(Map.of("url",recording)));
        Document sessions=doc(cons.get("sessionsStatus"));boolean voice=truthy(sessions.get("isVoiceLive")),chat=truthy(sessions.get("isChatLive")),video=truthy(sessions.get("isVideoLive"));
        out.put("typeOfConsult","audio");out.put("consultationType","Follow Up Call");out.put("consIsOnline",voice||chat||video);
        for(String key:List.of("consultantFinalCallChargeCoinMin","totalAmountPayToConsultant","totalAmountPayToPlateform"))out.put(key,0);
        String name=truthy(user.get("name"))?string(user.get("name")):"",phone=truthy(doc(user.get("details")).get("phone"))?string(doc(user.get("details")).get("phone")):"";String[] names=name.split(" ",-1);
        Object form=truthy(wl.get("request_form"))?wl.get("request_form"):new Document("firstName",name.isEmpty()||names[0].isEmpty()?"Customer":names[0]).append("lastName",names.length>1?String.join(" ",Arrays.copyOfRange(names,1,names.length)):"").append("phoneNumber",phone);
        out.put("request_form",com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(form));out.put("session_info",truthy(wl.get("session_info"))?com.vedicmeet.appserver.call.CallOpeningPublicProjection.clean(wl.get("session_info")):new Document("mode","call").append("price",0));
        Map<String,Object> consultant=new LinkedHashMap<>();copy(cons,consultant,"_id");consultant.put("name",firstTruthy("Consultant",cons.get("userName"),cons.get("name"),cons.get("accountName")));
        String image=truthy(cons.get("image"))?string(cons.get("image")):"";consultant.put("image",image.isEmpty()?"":image.startsWith("http")?image:media+image);consultant.put("isCallLive",voice);consultant.put("isChatLive",chat);consultant.put("isVideoLive",video);consultant.put("consIsOnline",voice||chat||video);out.put("consultantDetail",consultant);
        Map<String,Object> customer=new LinkedHashMap<>();copy(user,customer,"_id");customer.put("name",name.isEmpty()?"User":name);customer.put("phone",phone);customer.put("isDeleted",truthy(user.get("isDeleted")));out.put("userDetail",customer);return out;
    }
    private static void reference(Document raw,Map<String,Object> out,String key,Document populated){if(populated.containsKey("_id"))out.put(key,populated.get("_id"));else if(raw.containsKey(key))out.put(key,null);}
    private static void copy(Map<String,Object> from,Map<String,Object> to,String... keys){for(String k:keys)if(from.containsKey(k))to.put(k,from.get(k));}
    private static void copyDate(Document row,Map<String,Object> to,String key){if(!row.containsKey(key))return;Object v=row.get(key);if(v==null||v instanceof Date){to.put(key,v);return;}try{to.put(key,v instanceof Number n?new Date(n.longValue()):Date.from(Instant.parse(v.toString())));}catch(RuntimeException invalid){/* Mongoose omits an invalid date cast. */}}
    private static Object firstTruthy(Object fallback,Object... values){for(Object v:values)if(truthy(v))return v;return fallback;}
    private static Document doc(Object o){return o instanceof Document d?d:o instanceof Map<?,?> m?new Document(spread(m)):new Document();}
    private static Document first(Object o){return o instanceof List<?> list&&!list.isEmpty()?doc(list.get(0)):new Document();}
    private static double number(Object v){if(v==null)return 0;if(v instanceof Boolean b)return b?1:0;try{String text=string(v).trim();return text.isEmpty()?0:Double.parseDouble(text);}catch(RuntimeException invalid){return 0;}}
    private static Number numeric(double d){if(Double.isFinite(d)&&d==Math.rint(d)&&Math.abs(d)<Long.MAX_VALUE)return Long.valueOf((long)d);return d;}
    private static String numberText(double d){return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();}
}
