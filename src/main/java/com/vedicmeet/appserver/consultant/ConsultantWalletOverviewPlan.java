package com.vedicmeet.appserver.consultant;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** Pure actual-Node wallet query/result transforms; no DB access or balance mutation. */
public final class ConsultantWalletOverviewPlan {
    static final String SOURCE_HASH="bd22527abfa8e746404de95e87ba3023c22366a1ce1fa41df22fbafbe3763b1b";
    private static final String TEMPLATES=loadTemplates();
    private static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    private static final Map<String,Integer> MONTHS=Map.ofEntries(Map.entry("jan",1),Map.entry("feb",2),
            Map.entry("mar",3),Map.entry("apr",4),Map.entry("may",5),Map.entry("jun",6),Map.entry("jul",7),
            Map.entry("aug",8),Map.entry("sep",9),Map.entry("sept",9),Map.entry("oct",10),Map.entry("nov",11),Map.entry("dec",12));
    private ConsultantWalletOverviewPlan(){}
    public record Window(Object filterBy,Object userType,Date start,Date end,Date weekStart){}
    public static Window window(Map<String,Object> query,Instant instant){
        Object raw=query.get("filterBy"),filter=truthy(raw)?raw:"today";
        LocalDate today=instant.atZone(IST).toLocalDate(),start=today,end=today.plusDays(1);
        if("yesterday".equals(filter)){start=today.minusDays(1);end=today;}
        else if("week".equals(filter)){start=today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));end=start.plusDays(7);}
        else if(filter instanceof String name&&MONTHS.containsKey(name)){
            int month=MONTHS.get(name),year=today.getYear()-(month>today.getMonthValue()?1:0);
            start=LocalDate.of(year,month,1);end=start.plusMonths(1);
        }
        return new Window(filter,query.containsKey("userType")?query.get("userType"):"cons",
                Date.from(start.atStartOfDay(IST).toInstant()),Date.from(end.atStartOfDay(IST).toInstant()),
                Date.from(instant.minusSeconds(7L*86400)));
    }
    public static List<Document> pipeline(int index,ObjectId actor,Window window){
        Object raw=((List<?>)Document.parse(TEMPLATES).get("pipelines")).get(index);
        @SuppressWarnings("unchecked") List<Document> resolved=(List<Document>)resolve(raw,actor,window);
        return resolved;
    }
    private static Object resolve(Object value,ObjectId actor,Window w){
        if(value instanceof Map<?,?> map){
            if(map.size()==1&&map.containsKey("$wallet"))return switch(String.valueOf(map.get("$wallet"))){
                case "actor"->actor;case "userType"->w.userType();case "start"->new Date(w.start().getTime());
                case "end"->new Date(w.end().getTime());case "weekStart"->new Date(w.weekStart().getTime());
                default->throw new IllegalStateException("WALLET_QUERY_TEMPLATE_INVALID");};
            Document result=new Document();map.forEach((key,item)->result.put(String.valueOf(key),resolve(item,actor,w)));return result;
        }
        if(value instanceof List<?> list)return list.stream().map(item->resolve(item,actor,w)).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        return value;
    }
    public static double net(List<Document> rows){
        if(rows.isEmpty())return 0;Document row=rows.get(0);
        return fieldNumber(row,"totalCredits")-fieldNumber(row,"totalDebits");
    }
    private static double fieldNumber(Document row,String field){return row.containsKey(field)?number(row.get(field)):Double.NaN;}
    public static Map<String,Object> result(Window window,List<Document> lifetime,List<Document> weekly,
            List<Document> earning,List<Document> available,Integer ranking,Document master){
        Map<?,?> payment=master!=null&&master.get("payment") instanceof Map<?,?> values?values:Map.of();
        Object pg=payment.get("PG"),tds=payment.get("TDS");
        double balance=net(available);
        String gateway=fixed(balance*number(truthy(pg)?pg:2.5)/100d);
        double subtotal=balance-number(gateway);
        String tax=fixed(subtotal*number(truthy(tds)?tds:10)/100d);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("availableBalance",jsonNumber(balance));out.put("payableBalance",jsonNumber(subtotal-number(tax)));
        out.put("subtotal",jsonNumber(subtotal));out.put("lifeTimeEarning",jsonNumber(net(lifetime)));
        out.put("weeklyEarning",jsonNumber(net(weekly)));out.put("myEarning",jsonNumber(net(earning)));
        out.put("myRanking",ranking);out.put("paymentGatewayCharge",gateway);out.put("tdsCharge",tax);
        out.put("gstCharge",0);out.put("filterBy",window.filterBy());return out;
    }
    private static Object jsonNumber(double value){return Double.isFinite(value)?(value==0?0d:value):null;}
    static boolean truthy(Object value){return ConsultantHistoryInput.truthy(value);}
    // ECMAScript WhiteSpace + LineTerminator, not Java's narrower ASCII \\s or broader strip().
    private static final String ECMA_WS="[\\x{0009}-\\x{000D}\\x{0020}\\x{00A0}\\x{1680}\\x{2000}-\\x{200A}\\x{2028}\\x{2029}\\x{202F}\\x{205F}\\x{3000}\\x{FEFF}]";
    static String trimEcmaWhitespace(String value){return value.replaceAll("^"+ECMA_WS+"+|"+ECMA_WS+"+$","");}
    static double number(Object value){
        if(value==null)return 0;if(value instanceof Number n)return n.doubleValue();if(value instanceof Boolean b)return b?1:0;
        if(value instanceof List<?> list)return number(ConsultantHistoryInput.string(list));
        if(value instanceof Map<?,?>)return Double.NaN;
        String text=trimEcmaWhitespace(String.valueOf(value));
        if(text.isEmpty())return 0;
        try{
            if(text.matches("(?i)0x[0-9a-f]+"))return new BigInteger(text.substring(2),16).doubleValue();
            if(text.matches("(?i)0b[01]+"))return new BigInteger(text.substring(2),2).doubleValue();
            if(text.matches("(?i)0o[0-7]+"))return new BigInteger(text.substring(2),8).doubleValue();
            if(!text.matches("[+-]?(?:(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?|Infinity)"))return Double.NaN;
            return Double.parseDouble(text);
        }catch(NumberFormatException invalid){return Double.NaN;}
    }
    static String fixed(double value){
        if(!Double.isFinite(value))return Double.isNaN(value)?"NaN":value>0?"Infinity":"-Infinity";
        if(Math.abs(value)>=1e21)return Double.toString(value).replace("E","e+").replace("e+-","e-").replace(".0e","e");
        BigDecimal rounded=new BigDecimal(value).setScale(2,RoundingMode.HALF_UP);
        return (value<0&&rounded.signum()==0?"-":"")+rounded.toPlainString();
    }
    private static String loadTemplates(){
        try(var in=ConsultantWalletOverviewPlan.class.getResourceAsStream("/consultant-wallet-overview-pipelines-735a12d.json")){
            if(in==null)throw new IllegalStateException("WALLET_QUERY_TEMPLATE_MISSING");
            String text=new String(in.readAllBytes(),StandardCharsets.UTF_8);Document parsed=Document.parse(text);
            if(!SOURCE_HASH.equals(parsed.getString("methodSha256"))||((List<?>)parsed.get("pipelines")).size()!=6)
                throw new IllegalStateException("WALLET_QUERY_TEMPLATE_PROVENANCE_INVALID");return text;
        }catch(IOException invalid){throw new IllegalStateException("WALLET_QUERY_TEMPLATE_UNREADABLE",invalid);}
    }
}
