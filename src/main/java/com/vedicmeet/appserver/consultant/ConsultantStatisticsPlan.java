package com.vedicmeet.appserver.consultant;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Pinned Node statistics: pipeline data is generated from source, never from caller text. */
public final class ConsultantStatisticsPlan {
    private ConsultantStatisticsPlan() {}
    public enum Period { DAILY, WEEKLY }
    private static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    private static final Document SOURCE=source();
    public record Window(Period period,Date start,Date end) {
        public Window {Objects.requireNonNull(period);start=new Date(start.getTime());end=new Date(end.getTime());}
        @Override public Date start(){return new Date(start.getTime());}
        @Override public Date end(){return new Date(end.getTime());}
    }
    public static Window window(Period period,Instant now) {
        LocalDate today=now.atZone(IST).toLocalDate();
        return new Window(period,Date.from(today.minusDays(period==Period.DAILY?1:7).atStartOfDay(IST).toInstant()),
            Date.from(today.atStartOfDay(IST).toInstant()));
    }
    public static List<Document> waitlistPipeline(Window window) {
        return pipeline(window.period()==Period.DAILY?"daily":"weeklyWaitlist",window);
    }
    public static List<Document> onlinePipeline(Window window) {
        if(window.period()!=Period.WEEKLY)throw new IllegalArgumentException("WEEKLY_STATISTICS_REQUIRED");
        return pipeline("weeklyOnline",window);
    }
    public static List<Document> operations(Period period,List<Document> rows,List<Document> online) {
        List<Document> operations=new ArrayList<>();
        if(period==Period.DAILY) {
            operations.add(reset("newCustomerCount","repeatCustomerCount","queryConversionCount"));
            for(Document row:rows) {
                ObjectId id=id(row.get("consultant_id"));if(id==null)continue;
                operations.add(update(id,new Document("newCustomerCount",orZero(row.get("New_Customer")))
                    .append("repeatCustomerCount",orZero(row.get("Repeat_Customer")))
                    .append("queryConversionCount",orZero(row.get("Query_Conversion")))));
            }
            return operations;
        }
        operations.add(reset("loyalCustomerCount","busyTimeMinutes","WeeklyChatOnline","WeeklyCallOnline"));
        Map<String,Document> merged=new LinkedHashMap<>();
        for(Document row:rows) {
            ObjectId id=id(row.get("consultant_id"));if(id==null)continue;
            merged.put(id.toHexString(),new Document("_id",id).append("loyalCustomerCount",orZero(row.get("loyalCustomerCount")))
                .append("busyTimeMinutes",orZero(row.get("totalBusyTimeMinutes"))).append("WeeklyChatOnline",0).append("WeeklyCallOnline",0));
        }
        for(Document row:online) {
            ObjectId id=id(row.get("_id"));if(id==null)continue;
            Document value=merged.computeIfAbsent(id.toHexString(),key->new Document("_id",id)
                .append("loyalCustomerCount",0).append("busyTimeMinutes",0).append("WeeklyChatOnline",0).append("WeeklyCallOnline",0));
            value.put("WeeklyChatOnline",rounded(row.get("WeeklyChatOnline")));
            value.put("WeeklyCallOnline",rounded(row.get("WeeklyCallOnline")));
        }
        for(Document row:merged.values()) {
            Document metrics=new Document(row);metrics.remove("_id");
            operations.add(update(row.getObjectId("_id"),metrics));
        }
        return operations;
    }
    public static List<String> fields(Period period) {
        return period==Period.DAILY?List.of("newCustomerCount","repeatCustomerCount","queryConversionCount")
            :List.of("loyalCustomerCount","busyTimeMinutes","WeeklyChatOnline","WeeklyCallOnline");
    }
    private static Document reset(String... fields) {
        Document values=new Document();for(String field:fields)values.put(field,0);
        return new Document("updateMany",new Document("filter",new Document()).append("update",new Document("$set",values)));
    }
    private static Document update(ObjectId id,Document metrics) {
        return new Document("updateOne",new Document("filter",new Document("_id",id)).append("update",new Document("$set",metrics)));
    }
    private static Document source() {
        try(InputStream input=ConsultantStatisticsPlan.class.getResourceAsStream("/consultant-statistics-pipelines-735a12d.json")) {
            if(input==null)throw new IllegalStateException("STATISTICS_SOURCE_PIPELINES_MISSING");
            Document source=Document.parse(new String(input.readAllBytes(),StandardCharsets.UTF_8));
            if(!"735a12d3fe1001453d4e97cc58448fa77a7cd2f1".equals(source.getString("sourceCommit")))throw new IllegalStateException("STATISTICS_SOURCE_REVIEW_REQUIRED");
            return source;
        }catch(java.io.IOException invalid){throw new IllegalStateException("STATISTICS_SOURCE_PIPELINES_UNREADABLE",invalid);}
    }
    @SuppressWarnings("unchecked")private static List<Document> pipeline(String key,Window window) {
        return (List<Document>)expand(SOURCE.get(key),window);
    }
    private static Object expand(Object value,Window window) {
        if("__WINDOW_START__".equals(value))return window.start();
        if("__WINDOW_END__".equals(value))return window.end();
        if(value instanceof Map<?,?> values){Document copy=new Document();values.forEach((k,v)->copy.put(String.valueOf(k),expand(v,window)));return copy;}
        if(value instanceof List<?> values){List<Object> copy=new ArrayList<>();values.forEach(v->copy.add(expand(v,window)));return copy;}
        return value;
    }
    private static ObjectId id(Object value) {
        if(value instanceof ObjectId id)return id;
        return value instanceof String text&&ObjectId.isValid(text)?new ObjectId(text):null;
    }
    private static Object orZero(Object value) {return truthy(value)?value:0;}
    private static boolean truthy(Object value) {
        return value!=null&&!Boolean.FALSE.equals(value)&&!(value instanceof String s&&s.isEmpty())
            &&!(value instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));
    }
    private static Number rounded(Object value) {
        double number=number(value);if(Double.isNaN(number)||number==0)number=0;
        if(!Double.isFinite(number))throw new IllegalArgumentException("NONFINITE_STATISTICS_VALUE");
        double result=Math.floor(number*100+0.5)/100;
        if(!Double.isFinite(result))throw new IllegalArgumentException("NONFINITE_STATISTICS_VALUE");
        if(result==Math.rint(result)&&result>=Integer.MIN_VALUE&&result<=Integer.MAX_VALUE)return (int)result;
        return result;
    }
    private static double number(Object value) {
        if(value==null)return 0;if(value instanceof Number n)return n.doubleValue();if(value instanceof Boolean b)return b?1:0;
        String text=string(value).replaceAll("^[\\s\\u00a0\\ufeff]+|[\\s\\u00a0\\ufeff]+$","");
        if(text.isEmpty())return 0;
        try {
            if(text.matches("0[xX][0-9a-fA-F]+"))return new java.math.BigInteger(text.substring(2),16).doubleValue();
            if(text.matches("0[bB][01]+"))return new java.math.BigInteger(text.substring(2),2).doubleValue();
            if(text.matches("0[oO][0-7]+"))return new java.math.BigInteger(text.substring(2),8).doubleValue();
            if(text.matches("[+-]?(?:(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)")||Set.of("Infinity","+Infinity","-Infinity").contains(text))return Double.parseDouble(text);
        }catch(NumberFormatException ignored){}
        return Double.NaN;
    }
    private static String string(Object value) {
        if(value==null)return "null";if(value instanceof Map<?,?>)return "[object Object]";
        if(value instanceof List<?> values)return String.join(",",values.stream().map(v->v==null?"":string(v)).toList());
        return String.valueOf(value);
    }
}
