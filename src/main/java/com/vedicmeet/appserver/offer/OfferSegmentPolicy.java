package com.vedicmeet.appserver.offer;

import org.bson.Document;
import java.math.BigInteger;
import java.time.*;
import java.util.*;

/** Pure source-compatible segment arithmetic. Runtime-local days are not the IST display window. */
public final class OfferSegmentPolicy {
    private static final long HOUR=3600000L,DAY=24*HOUR;
    private static final String WS="[\\x{0009}-\\x{000D}\\x{0020}\\x{00A0}\\x{1680}\\x{2000}-\\x{200A}\\x{2028}\\x{2029}\\x{202F}\\x{205F}\\x{3000}\\x{FEFF}]";
    private OfferSegmentPolicy(){}
    public static List<String> segments(Document user,Document recharge,Document stats,Date now,ZoneId zone){
        List<String> out=new ArrayList<>();
        try{
            long ms=now.getTime();double wallet=number(user.getOrDefault("wallet",0));
            Object total=stats.get("totalConsultations"),today=stats.get("todayConsultations");
            double start=now.toInstant().atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli();
            if(recharge!=null){
                double time=recharge.containsKey("createdAt")?dateMillis(recharge.get("createdAt"),zone):Double.NaN;
                Object raw=recharge.get("coins");if(raw==null)raw=recharge.get("value");double amount=number(raw);
                boolean sameDay=time>=start&&time<=ms;
                if(sameDay&&zero(today)&&zero(total))out.add("RECHARGE_NO_CONSULT_SAME_DAY");
                if(zero(total))out.add("RECHARGE_NEVER_CONSULTED");
                if(ms-time>72*HOUR&&amount>0&&(wallet/amount)*100>50){out.add("RECHARGE_50PCT_REMAINING_72H");out.add("RECHARGE_50PCT_REMAINING_AFTER_72H");}
                if(sameDay&&amount>100&&zero(today))out.add("RECHARGE_100RS_NO_CONSULT_SAME_DAY");
            }
            if(wallet>200)out.add("WALLET_200_PLUS");
            if(number(total)>0)for(int days:new int[]{7,14,21,30})if(zero(stats.get("last"+days+"dConsultations")))out.add("NO_CONSULT_"+days+"D");
            if(number(stats.get("failedIn24h"))>=2)out.add("MULTIPLE_FAILED_24H");
            if(truthy(user.get("createdAt"))){
                double offline=0;
                if(user.get("logs") instanceof List<?> logs)for(Object raw:logs){
                    if(raw==null)throw new IllegalArgumentException("INVALID_OFFLINE_LOG");
                    Object timestamp=field(raw,"timestamp");
                    if("offline".equals(field(raw,"status"))&&truthy(timestamp)){
                        Object wrapped=field(timestamp,"$date");double time=dateMillis(truthy(wrapped)?wrapped:timestamp,zone);if(time>offline)offline=time;
                    }
                }
                double inactive=offline>0?(ms-offline)/DAY:0;
                if(inactive>=30)out.add("INACTIVE_30D");else if(inactive>=21)out.add("INACTIVE_21D");else if(inactive>=14)out.add("INACTIVE_14D");else if(inactive>=7)out.add("INACTIVE_7D");
                double signup=ms-dateMillis(user.get("createdAt"),zone);
                if(signup<=24*HOUR)out.add("REGISTRATION_24H");if(signup<=48*HOUR)out.add("REGISTRATION_48H");
            }
        }catch(RuntimeException ignored){/* Source returns ordered partial result after later errors. */}
        return out;
    }
    private static boolean zero(Object value){return value instanceof Number n&&n.doubleValue()==0;}
    static Object field(Object value,String name){return value instanceof Map<?,?> map?map.get(name):null;}
    static boolean truthy(Object value){
        if(value==null||Boolean.FALSE.equals(value))return false;if(value instanceof Number n)return n.doubleValue()!=0&&!Double.isNaN(n.doubleValue());
        return !(value instanceof String s)||!s.isEmpty();
    }
    static String string(Object value){
        if(value==null)return "null";if(value instanceof List<?> list){List<String> out=new ArrayList<>();list.forEach(v->out.add(v==null?"":string(v)));return String.join(",",out);}
        if(value instanceof Map<?,?>)return "[object Object]";return String.valueOf(value);
    }
    static double number(Object value){
        if(value==null)return 0;if(value instanceof Number n)return n.doubleValue();if(value instanceof Boolean b)return b?1:0;
        if(value instanceof Date d)return clipped(d.getTime());if(value instanceof Map<?,?>)return Double.NaN;
        String text=trimNumeric(string(value));if(text.isEmpty())return 0;
        try{
            if(text.matches("(?i)0x[0-9a-f]+"))return new BigInteger(text.substring(2),16).doubleValue();
            if(text.matches("(?i)0b[01]+"))return new BigInteger(text.substring(2),2).doubleValue();
            if(text.matches("(?i)0o[0-7]+"))return new BigInteger(text.substring(2),8).doubleValue();
            if(!text.matches("[+-]?(?:(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?|Infinity)"))return Double.NaN;
            return Double.parseDouble(text);
        }catch(NumberFormatException invalid){return Double.NaN;}
    }
    static String trimNumeric(String value){return value.replaceAll("^"+WS+"+|"+WS+"+$","");}
    private static double clipped(double value){return Double.isFinite(value)&&Math.abs(value)<=8640000000000000d?(long)value:Double.NaN;}
    static double dateMillis(Object value,ZoneId zone){
        if(value==null)return 0;if(value instanceof Date d)return clipped(d.getTime());if(value instanceof Number n)return clipped(n.doubleValue());if(value instanceof Boolean b)return b?1:0;
        if(value instanceof Map<?,?>)return Double.NaN;String text=string(value);
        try{return clipped(Instant.parse(text).toEpochMilli());}catch(RuntimeException ignored){}
        try{return clipped(OffsetDateTime.parse(text).toInstant().toEpochMilli());}catch(RuntimeException ignored){}
        try{return clipped(LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());}catch(RuntimeException ignored){}
        try{return clipped(LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli());}catch(RuntimeException ignored){}
        return Double.NaN;
    }
}
