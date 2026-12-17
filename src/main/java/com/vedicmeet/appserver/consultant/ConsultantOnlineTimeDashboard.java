package com.vedicmeet.appserver.consultant;

import org.bson.Document;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Pure cached-Node dashboard calculations. ANY is the stored union, not CHAT+CALL+VIDEO. */
public final class ConsultantOnlineTimeDashboard {
    public static final ZoneId IST=ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter ISO=new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    static final List<String> TYPES=List.of("CHAT","CALL","VIDEO","BOTH","ANY","APP","BUSY_CHAT","BUSY_CALL","BUSY_VIDEO");
    static final List<String> MINUTES=List.of("chatOnlineMinutes","callOnlineMinutes","videoOnlineMinutes","bothOnlineMinutes","anyOnlineMinutes","appUsageMinutes","chatBusyMinutes","callBusyMinutes","videoBusyMinutes");
    static final List<String> COUNTS=List.of("chatSessionCount","callSessionCount","videoSessionCount","bothSessionCount","anySessionCount","appSessionCount","chatBusyCount","callBusyCount","videoBusyCount");
    private static final List<String> KEYS=List.of("chat","call","video","both","any","app","chatBusy","callBusy","videoBusy");
    private ConsultantOnlineTimeDashboard(){}
    public record Bounds(Date start,Date end,int days,String label){}
    public static String range(Object raw){String value=ConsultantHistoryInput.string(raw);return List.of("today","7d","30d","1m").contains(value)?value:"today";}
    public static Bounds bounds(String range,Date now){
        LocalDate end=now.toInstant().atZone(IST).toLocalDate();LocalDate start=switch(range){case "7d"->end.minusDays(6);case "30d"->end.minusDays(29);case "1m"->end.minusMonths(1);default->end;};
        String label=switch(range){case "7d"->"Last 7 days";case "30d"->"Last 30 days";case "1m"->"Last month to today";default->"Today";};
        return new Bounds(Date.from(start.atStartOfDay(IST).toInstant()),new Date(now.getTime()),Math.toIntExact(ChronoUnit.DAYS.between(start,end)+1),label);
    }
    public static Map<String,Object> build(String range,Date now,List<Document> sessions,List<Document> progress){
        Bounds b=bounds(range,now);Map<String,Double> totals=new LinkedHashMap<>();MINUTES.forEach(k->totals.put(k,0d));
        Map<String,Integer> counts=new LinkedHashMap<>();KEYS.forEach(k->counts.put(k,0));
        Map<String,int[]> hits=new LinkedHashMap<>();for(String key:List.of("any","chat","call","app"))hits.put(key,new int[24]);
        Map<String,Object> live=new LinkedHashMap<>();for(String key:KEYS.subList(0,6))live.put(key,false);for(String key:KEYS.subList(0,6))live.put(key+"ElapsedMinutes",0);
        List<Map<String,Object>> timeline=new ArrayList<>();
        for(Document s:sessions){Date start=date(s.get("startTime"));if(start==null)continue;Date closed=date(s.get("endTime"));Date end=closed==null?now:closed;
            double minutes=overlap(start,end,b.start,b.end);boolean opened=closed==null,inside=!start.before(b.start)&&!start.after(b.end);int type=TYPES.indexOf(String.valueOf(s.get("type")));
            if(type<0)continue;String key=KEYS.get(type),field=MINUTES.get(type);totals.put(field,totals.get(field)+minutes);
            if(inside){counts.put(key,counts.get(key)+1);if(hits.containsKey(key))hits.get(key)[start.toInstant().atZone(IST).getHour()]++;}
            if(type<6&&opened){live.put(key,true);live.put(key+"ElapsedMinutes",number(minutes(now.getTime()-start.getTime())));}
            if(timeline.size()<40){Map<String,Object> item=new LinkedHashMap<>();item.put("type",TYPES.get(type));item.put("startTime",iso(start));item.put("endTime",closed==null?null:iso(closed));item.put("isOpen",opened);item.put("durationMinutes",number(round(minutes)));item.put("durationLabel",format(minutes));timeline.add(item);}
        }
        totals.replaceAll((k,v)->round(v));double chatOnly=round(Math.max(0,totals.get("chatOnlineMinutes")-totals.get("bothOnlineMinutes"))),callOnly=round(Math.max(0,totals.get("callOnlineMinutes")-totals.get("bothOnlineMinutes")));
        double busy=round(totals.get("chatBusyMinutes")+totals.get("callBusyMinutes")+totals.get("videoBusyMinutes"));
        Map<String,Double> averages=new LinkedHashMap<>();for(int i=0;i<8;i++)averages.put(KEYS.get(i)+"SessionMinutes",counts.get(KEYS.get(i))>0?round(totals.get(MINUTES.get(i))/counts.get(KEYS.get(i))):0);
        averages.put("dailyAnyMinutes",round(totals.get("anyOnlineMinutes")/b.days));averages.put("dailyChatMinutes",round(totals.get("chatOnlineMinutes")/b.days));averages.put("dailyCallMinutes",round(totals.get("callOnlineMinutes")/b.days));averages.put("dailyAppMinutes",round(totals.get("appUsageMinutes")/b.days));averages.put("dailyBusyMinutes",round(busy/b.days));
        Map<String,Double> busyNow=new LinkedHashMap<>(Map.of("chat",0d,"call",0d,"video",0d));for(String key:List.of("chat","call","video"))live.put(key+"BusyNow",false);
        for(Document row:progress){Document info=doc(row.get("session_info"));String mode=ConsultantHistoryInput.truthy(info.get("mode"))?ConsultantHistoryInput.string(info.get("mode")).toLowerCase(Locale.ROOT):"chat";
            String key=mode.equals("video")?"video":List.of("audio","call","voice").contains(mode)?"call":"chat";Date at=date(doc(row.get("timeLap")).get("startTime"));if(at==null)at=now;
            live.put(key+"BusyNow",true);busyNow.put(key,busyNow.get(key)+minutes(now.getTime()-at.getTime()));}
        for(var e:busyNow.entrySet())live.put(e.getKey()+"BusyElapsedMinutes",number(round(e.getValue())));
        Map<String,Object> usual=new LinkedHashMap<>();hits.forEach((k,v)->usual.put(k,hours(v)));
        Map<String,String> formatted=new LinkedHashMap<>();String[] labels={"chatOnline","callOnline","videoOnline","bothOnline","anyOnline","appUsage","chatBusy","callBusy","videoBusy"};for(int i=0;i<labels.length;i++)formatted.put(labels[i],format(totals.get(MINUTES.get(i))));
        formatted.put("chatOnly",format(chatOnly));formatted.put("callOnly",format(callOnly));formatted.put("totalBusy",format(busy));
        for(String key:List.of("Any","Chat","Call","Both","App"))formatted.put("avg"+key+"Session",format(averages.get(key.substring(0,1).toLowerCase(Locale.ROOT)+key.substring(1)+"SessionMinutes")));
        for(String key:List.of("Any","Chat","Call","App"))formatted.put("avgDaily"+key,format(averages.get("daily"+key+"Minutes")));
        totals.put("chatOnlyMinutes",chatOnly);totals.put("callOnlyMinutes",callOnly);totals.put("totalBusyMinutes",busy);
        Map<String,Object> out=new LinkedHashMap<>();out.put("range",range);out.put("rangeLabel",b.label);out.put("days",b.days);out.put("generatedAt",iso(now));out.put("live",live);out.put("totals",numbers(totals));out.put("counts",counts);out.put("averages",numbers(averages));out.put("usualOnlineHours",usual);out.put("goalMinutes",480);out.put("dailyBreakdown",daily(sessions,b,now));out.put("formatted",formatted);out.put("timeline",timeline);return out;
    }
    static Map<String,Object> hours(int[] hits){int peak=0,peakCount=0,total=0,weighted=0;List<Map<String,Object>> buckets=new ArrayList<>();for(int hour=0;hour<24;hour++){int count=hits[hour];if(count>peakCount){peak=hour;peakCount=count;}weighted+=hour*count;total+=count;if(count>0)buckets.add(Map.of("hour",hour,"label",hourLabel(hour),"count",count));}
        Integer average=total>0?(int)Math.round((double)weighted/total):null;Map<String,Object> out=new LinkedHashMap<>();out.put("peakHour",peak);out.put("peakHourLabel",peakCount>0?hourLabel(peak):null);out.put("averageHour",average);out.put("averageHourLabel",average==null?null:hourLabel(average));out.put("sampleCount",total);out.put("buckets",buckets);return out;}
    private static List<Map<String,Object>> daily(List<Document> sessions,Bounds b,Date now){List<Map<String,Object>> rows=new ArrayList<>();LocalDate first=b.start.toInstant().atZone(IST).toLocalDate(),last=b.end.toInstant().atZone(IST).toLocalDate();
        for(LocalDate day=first;!day.isAfter(last);day=day.plusDays(1)){Date start=Date.from(day.atStartOfDay(IST).toInstant()),end=new Date(Math.min(b.end.getTime(),day.plusDays(1).atStartOfDay(IST).toInstant().toEpochMilli()-1));double[] t=new double[5];
            for(Document s:sessions){Date at=date(s.get("startTime"));if(at==null)continue;Date until=date(s.get("endTime"));int type=TYPES.indexOf(String.valueOf(s.get("type")));if(type>=0&&type<5)t[type]+=overlap(at,until==null?now:until,start,end);}
            for(int i=0;i<t.length;i++)t[i]=round(t[i]);Map<String,Object> row=new LinkedHashMap<>();row.put("date",day.toString());String[] fields={"chatMinutes","callMinutes","videoMinutes","bothMinutes","totalMinutes"};for(int i=0;i<fields.length;i++)row.put(fields[i],number(t[i]));row.put("goalMinutes",480);row.put("goalCompleted",t[4]>=480);row.put("formatted",Map.of("chat",format(t[0]),"call",format(t[1]),"video",format(t[2]),"both",format(t[3]),"total",format(t[4])));rows.add(row);}
        Collections.reverse(rows);return rows;}
    static Map<String,Double> acrossDays(Date from,Date to){if(!to.after(from))return Map.of();LocalDate first=from.toInstant().atZone(IST).toLocalDate(),last=to.toInstant().atZone(IST).toLocalDate();if(ChronoUnit.DAYS.between(first,last)>3660)throw new IllegalStateException("ONLINE_TIME_UNFLUSHED_HISTORY_REVIEW");Map<String,Double> out=new LinkedHashMap<>();for(LocalDate day=first;!day.isAfter(last);day=day.plusDays(1)){double value=overlap(from,to,Date.from(day.atStartOfDay(IST).toInstant()),Date.from(day.plusDays(1).atStartOfDay(IST).toInstant().minusMillis(1)));if(value>0)out.put(day.toString(),value);}return out;}
    static double overlap(Date start,Date end,Date from,Date to){return minutes(Math.min(end.getTime(),to.getTime())-Math.max(start.getTime(),from.getTime()));}
    static double minutes(long ms){return ms>0?round(ms/60000d):0;}
    static double round(double n){return Math.round(n*100d)/100d;}
    static Number number(double n){if(n==Math.rint(n)&&n>=Integer.MIN_VALUE&&n<=Integer.MAX_VALUE)return (int)n;return n;}
    private static Map<String,Object> numbers(Map<String,Double> map){Map<String,Object> out=new LinkedHashMap<>();map.forEach((k,v)->out.put(k,number(v)));return out;}
    static String format(double n){long total=Math.max(0,Math.round(n)),hours=total/60,mins=total%60;return hours>0?hours+"h "+mins+"m":mins+"m";}
    private static String hourLabel(int hour){return (hour%12==0?12:hour%12)+":00 "+(hour>=12?"PM":"AM");}
    private static String iso(Date date){return ISO.format(date.toInstant());}
    static Date date(Object v){if(!ConsultantHistoryInput.truthy(v))return null;if(v instanceof Date d)return d;if(v instanceof Number n)return new Date(n.longValue());try{return Date.from(Instant.parse(v.toString()));}catch(RuntimeException bad){throw new IllegalStateException("ONLINE_TIME_STORED_DATE_INVALID");}}
    static Document doc(Object v){if(v instanceof Document d)return d;if(v instanceof Map<?,?> m){Document d=new Document();m.forEach((k,x)->d.put(String.valueOf(k),x));return d;}return new Document();}
}
