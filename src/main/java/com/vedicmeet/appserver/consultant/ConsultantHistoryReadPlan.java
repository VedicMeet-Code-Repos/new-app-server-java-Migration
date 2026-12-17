package com.vedicmeet.appserver.consultant;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.*;
import java.util.regex.Pattern;

/** Pure transforms for the pinned mobile history reads. Never writes balances/ledger/payouts. */
public final class ConsultantHistoryReadPlan {
    static final String METHOD_HASH="63f053c56b7af018fd856fb982b57ffc7be2a93879f264d28e91ff461601e152";
    static final String PAYOUT_HASH="2c50987a1e2d0acb3e5deffdf12bab5d645a0c560957297979242de5a5a64429";
    static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    private ConsultantHistoryReadPlan(){}

    static Date sevenMonthsAgo(Instant now){return Date.from(YearMonth.from(now.atZone(IST)).minusMonths(6).atDay(1).atStartOfDay(IST).toInstant());}
    static Map<String,Object> history(List<Document> rows,Map<String,Object> query,Document master,Instant now,ZoneId runtimeZone){
        Map<?,?> payment=master!=null&&master.get("payment") instanceof Map<?,?> map?map:Map.of();
        Object pg=payment.get("PG"),tds=payment.get("TDS");
        double pgRate=number(truthy(pg)?pg:2.5),tdsRate=number(truthy(tds)?tds:10);
        YearMonth current=YearMonth.from(now.atZone(IST));List<Map<String,Object>> monthly=new ArrayList<>();
        for(int i=0;i<7;i++){
            YearMonth month=current.minusMonths(i);
            var bucket=classify(rows,month.atDay(1),month.plusMonths(1).atDay(1),now,runtimeZone);
            monthly.add(summary(month.toString(),month.getMonth().getDisplayName(TextStyle.SHORT,Locale.US)+" "+month.getYear(),bucket,pgRate,tdsRate));
        }
        List<Map<String,Object>> daily=null;Object rawMonth=query.get("month");
        if(truthy(rawMonth)){
            if(!(rawMonth instanceof String month))throw new IllegalArgumentException("month.split is not a function or its return value is not iterable");
            YearMonth selected=selectedMonth(month);Map<LocalDate,ConsultantWalletReadService.LedgerBuckets> days=new TreeMap<>(Comparator.reverseOrder());
            if(selected!=null)for(Document row:rows){
                Instant timestamp=instant(row.get("createdAt"),row.containsKey("createdAt"),now,runtimeZone,true);
                if(timestamp==null)continue;LocalDate day=timestamp.atZone(IST).toLocalDate();
                if(!YearMonth.from(day).equals(selected))continue;
                add(row,days.computeIfAbsent(day,ignored->new ConsultantWalletReadService.LedgerBuckets()));
            }
            daily=new ArrayList<>();for(var entry:days.entrySet())daily.add(summary(entry.getKey().toString(),null,entry.getValue(),pgRate,tdsRate));
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("monthlyData",monthly);result.put("dayWiseData",daily);return result;
    }
    static ConsultantWalletReadService.LedgerBuckets classify(List<Document> rows,LocalDate start,LocalDate end,Instant now,ZoneId runtimeZone){
        var result=new ConsultantWalletReadService.LedgerBuckets();Instant from=start.atStartOfDay(IST).toInstant(),to=end.atStartOfDay(IST).toInstant();
        for(Document row:rows){Instant value=instant(row.get("createdAt"),row.containsKey("createdAt"),now,runtimeZone,true);
            if(value!=null&&!value.isBefore(from)&&value.isBefore(to))add(row,result);}
        return result;
    }
    static void add(Document row,ConsultantWalletReadService.LedgerBuckets result){
        double amount=number(row.get("coins"));if(amount==0||Double.isNaN(amount))amount=0;
        Object type=row.get("transactionType"),kind=row.get("transactionFor");
        if(type instanceof Number number&&number.doubleValue()==0){
            if("wallet_refund".equals(kind)){result.walletRefund+=amount;return;}
            Object selected=truthy(kind)?kind:"";
            if(!(selected instanceof String text))throw new IllegalArgumentException("(t.transactionFor || \"\").toLowerCase is not a function");
            String txFor=text.toLowerCase(Locale.ROOT);Map<?,?> meta=row.get("meta") instanceof Map<?,?> map?map:Map.of();
            Object modeValue=meta.get("mode");String mode=string(truthy(modeValue)?modeValue:"").toLowerCase(Locale.ROOT);
            if("session_book".equals(txFor))result.fixedEarning+=amount;
            else if("live".equals(txFor))result.callEarning+=amount;
            else if("consult".equals(txFor)&&"chat".equals(mode))result.chatEarning+=amount;
            else if("consult".equals(txFor)&&Set.of("video","audio","call","voice").contains(mode))result.callEarning+=amount;
            else return;
            Object order=meta.get("orderId");if(truthy(order))result.orderIds.add(string(order));
        }else if(type instanceof Number number&&number.doubleValue()==1&&!"payout".equals(kind))result.walletDeduct+=amount;
    }
    private static Map<String,Object> summary(String key,String label,ConsultantWalletReadService.LedgerBuckets b,double pgRate,double tdsRate){
        double total=b.chatEarning+b.callEarning+b.fixedEarning,net=Math.max(0,total-b.walletDeduct+b.walletRefund);
        double pg=rounded(net*pgRate/100d),afterPg=net-pg,tds=rounded(afterPg*tdsRate/100d);
        Map<String,Object> result=new LinkedHashMap<>();result.put(label==null?"date":"month",key);if(label!=null)result.put("monthLabel",label);
        result.put("ordersCount",b.orderIds.size());result.put("chatEarning",json(rounded(b.chatEarning)));result.put("callEarning",json(rounded(b.callEarning)));
        result.put("fixedEarning",json(rounded(b.fixedEarning)));result.put("walletDeduct",json(rounded(b.walletDeduct)));result.put("walletRefund",json(rounded(b.walletRefund)));
        result.put("totalEarning",json(rounded(total)));result.put("pgCharge",json(pg));result.put("tdsCharge",json(tds));result.put("finalPayable",json(rounded(afterPg-tds)));return result;
    }
    static Map<String,Object> payouts(List<Document> rows,Instant now,ZoneId runtimeZone){
        Instant cutoff=YearMonth.from(now.atZone(runtimeZone)).minusMonths(5).atDay(1).atStartOfDay(runtimeZone).toInstant();
        record Dated(Document row,Instant when){}
        List<Dated> dated=new ArrayList<>();for(Document row:rows){
            Map<?,?> period=row.get("settlementPeriod") instanceof Map<?,?> map?map:Map.of();
            Object value=row.get("payOutDate");if(!truthy(value))value=period.get("endDate");if(!truthy(value))value=period.get("startDate");
            Instant timestamp=truthy(value)?instant(value,true,now,runtimeZone,false):null;
            if(timestamp!=null&&!timestamp.isBefore(cutoff)){Document copy=new Document(row);copy.remove("__sortableDate");dated.add(new Dated(copy,timestamp));}
        }
        dated.sort(Comparator.comparing(Dated::when).reversed());return Map.of("list",dated.stream().map(Dated::row).toList());
    }
    private static YearMonth selectedMonth(String text){
        String[] parts=text.split("-",-1);if(parts.length<2)return null;
        Integer year=parseInt(parts[0]),month=parseInt(parts[1]);if(year==null||month==null||month<1||month>12)return null;
        try{return YearMonth.of(year,month);}catch(DateTimeException invalid){return null;}
    }
    private static Integer parseInt(String raw){
        var match=Pattern.compile("^([+-]?)(?:0[xX]([0-9a-fA-F]+)|([0-9]+))").matcher(ConsultantWalletOverviewPlan.trimEcmaWhitespace(raw));
        if(!match.find())return null;try{BigInteger value=match.group(2)!=null?new BigInteger(match.group(2),16):new BigInteger(match.group(3));
            if("-".equals(match.group(1)))value=value.negate();return value.intValueExact();}catch(ArithmeticException invalid){return null;}
    }
    /** Moment(createdAt) and new Date(payoutDate) intentionally have different date-only rules. */
    static Instant instant(Object value,boolean present,Instant now,ZoneId runtimeZone,boolean moment){
        if(!present)return moment?now:null;if(value==null)return null;
        if(value instanceof Date date)return date.toInstant();if(value instanceof Instant instant)return instant;
        if(value instanceof Number number){double n=number.doubleValue();return Double.isFinite(n)&&Math.abs(n)<=8.64e15?Instant.ofEpochMilli((long)n):null;}
        if(value instanceof Boolean bool)return moment?null:Instant.ofEpochMilli(bool?1:0);
        if(!(value instanceof String text))return null;
        String raw=text.trim();if(raw.isEmpty())return null;
        try{return Instant.parse(raw);}catch(DateTimeParseException ignored){}
        try{return OffsetDateTime.parse(raw).toInstant();}catch(DateTimeParseException ignored){}
        try{return LocalDateTime.parse(raw).atZone(runtimeZone).toInstant();}catch(DateTimeParseException ignored){}
        var iso=Pattern.compile("^([0-9]{4})-([0-9]{2})(?:-([0-9]{2}))?$").matcher(raw);
        if(iso.matches())try{
            int year=Integer.parseInt(iso.group(1)),month=Integer.parseInt(iso.group(2)),day=iso.group(3)==null?1:Integer.parseInt(iso.group(3));
            if(month<1||month>12||day<1||day>31)return null;LocalDate date=LocalDate.of(year,month,1).plusDays(day-1L);
            if(moment&&date.getMonthValue()!=month)return null;return date.atStartOfDay(moment?runtimeZone:ZoneOffset.UTC).toInstant();
        }catch(DateTimeException invalid){return null;}
        try{return ZonedDateTime.parse(raw,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();}catch(DateTimeParseException invalid){return null;}
    }
    private static double rounded(double value){return Double.parseDouble(ConsultantWalletOverviewPlan.fixed(value));}
    private static Object json(double value){return Double.isFinite(value)?(value==0?0d:value):null;}
    private static double number(Object value){return ConsultantWalletOverviewPlan.number(value);}
    private static boolean truthy(Object value){return ConsultantWalletOverviewPlan.truthy(value);}
    static String string(Object value){
        if(value==null)return "null";if(value instanceof ObjectId id)return id.toHexString();if(value instanceof Map<?,?>)return "[object Object]";
        if(value instanceof List<?> list)return String.join(",",list.stream().map(item->item==null?"":string(item)).toList());
        if(value instanceof Number number){double n=number.doubleValue();if(n==0)return "0";if(!Double.isFinite(n))return n!=n?"NaN":n>0?"Infinity":"-Infinity";
            BigDecimal decimal=BigDecimal.valueOf(n).stripTrailingZeros();if(Math.abs(n)>=1e-6&&Math.abs(n)<1e21)return decimal.toPlainString();
            return decimal.toString().replace("E+","e+").replace("E-","e-").replace("E","e+");}
        return String.valueOf(value);
    }
}
