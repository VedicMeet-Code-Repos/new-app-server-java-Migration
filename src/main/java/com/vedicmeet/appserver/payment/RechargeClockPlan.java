package com.vedicmeet.appserver.payment;

import org.bson.Document;

/** Server-only clock authority. Never bound from an HTTP request or reconstructed from retry time. */
public record RechargeClockPlan(String roomId, String userId, String consultantId, String attemptId,
        String rejoinId, String generation, long revision, long sequence, long baseSequence,
        String groupId, long anchorMillis, long totalMillis, long dueMillis) {
    public static final long MAX_SAFE = 9_007_199_254_740_991L;
    public RechargeClockPlan {
        for (String value : new String[]{roomId,userId,consultantId,attemptId,generation,groupId}) {
            if(value==null || !value.matches("[A-Za-z0-9:_-]{1,128}")) throw review("BINDING_INVALID");
        }
        if(rejoinId!=null && !rejoinId.matches("SESSION_REJOIN:[a-f0-9]{64}")) throw review("REJOIN_INVALID");
        if(revision<1 || revision>MAX_SAFE || sequence<1 || sequence>MAX_SAFE || baseSequence<0
                || sequence<=baseSequence || totalMillis<1 || totalMillis>MAX_SAFE || anchorMillis<1 || anchorMillis>MAX_SAFE
                || dueMillis<1 || dueMillis>MAX_SAFE || anchorMillis>MAX_SAFE-totalMillis
                || anchorMillis+totalMillis!=dueMillis) throw review("PLAN_INVALID");
    }
    public static RechargeClockPlan from(Document timer) {
        if(!(timer.get("dueAt") instanceof java.util.Date))throw review("DEADLINE_INVALID");
        Document p=doc(timer.get("recharge"));
        return new RechargeClockPlan(text(timer,"roomId"),text(timer,"userId"),text(timer,"consultantId"),
                text(timer,"attemptId"),text(timer,"rejoinId"),text(timer,"generation"),integer(timer.get("revision")),
                integer(timer.get("rechargeSequence")),integer(p.get("baseSequence")),text(p,"groupId"),
                integer(p.get("anchorMillis")),integer(p.get("totalMillis")),timer.getDate("dueAt").getTime());
    }
    /** Node 87622a7: added call time is floored to whole seconds (see {@link #wholeSeconds}). */
    public static double wholeSeconds(double coins,double price) {
        return Math.floor(coins*60.0/price);
    }
    public static double seconds(double coins,double price) {
        double seconds=wholeSeconds(coins,price);
        if(!Double.isFinite(coins)||coins<=0||!Double.isFinite(price)||price<=0||!Double.isFinite(seconds)
                || seconds<=0 || Math.round(seconds*1000)<1 || seconds*1000>MAX_SAFE) throw review("DURATION_INVALID");
        return seconds;
    }
    public static long millis(double seconds) {
        long value=Math.round(seconds*1000);
        if(!Double.isFinite(seconds)||seconds<=0||value<1||value>MAX_SAFE) throw review("DURATION_INVALID");
        return value;
    }
    public static long integer(Object value) {
        if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()!=n.longValue()
                || n.longValue()<0||n.longValue()>MAX_SAFE) throw review("INTEGER_INVALID");
        return n.longValue();
    }
    static Document doc(Object value){return value instanceof Document d?d:new Document();}
    static String text(Document d,String key){return d.get(key) instanceof String s?s:null;}
    public static IllegalStateException review(String code){return new IllegalStateException("RECHARGE_"+code);}
    @Override public String toString(){return "RechargeClockPlan[redacted]";}
}
