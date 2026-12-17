package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.util.Map;

/** Current call.js PLUS business-logics.js terminal outcomes. No transport or persistence. */
public final class CallTerminalPolicy {
    public enum Kind {
        CANCEL, MISS, SESSION_CANCEL, SESSION_END;
        public boolean scheduledEnd(){return this==SESSION_CANCEL || this==SESSION_END;}
        public String completionStatus(){return this==SESSION_END?"ended":"completed";}
        public String endedBy(){return this==SESSION_END?"consultant":"cons";}
    }
    public record Plan(String outcome,String status,String actionBy,String cancelledBy,
                       boolean flagConsultant,boolean userMissedHelper,boolean nextUser,
                       boolean firstPurchaseContinuation,boolean refundScheduled,
                       boolean consultantHelperHasUser,boolean sessionSettlement) {}
    private CallTerminalPolicy() {}

    public static Plan evaluate(Kind kind,String callType,Map<String,String> call,Document row,
                                String requestedUser,String requestedConsultant) {
        String user=call.get("userId"),cons=call.get("consultantId"),phase=call.get("status");
        if(user==null || cons==null)return null;
        if(kind.scheduledEnd()){
            // Source consultant cancel/end forces an accepted scheduled call before timeout.
            // Reserve the original accepted/partial attempt instead; never manufacture a hash.
            if(!"session".equals(callType) || !"session".equals(row.get("used_for")) || !"progress".equals(row.get("status"))
                    || requestedUser!=null || !cons.equals(requestedConsultant)
                    || !java.util.Set.of("accepted","partially_accepted").contains(String.valueOf(phase)))return null;
            if(kind==Kind.SESSION_END && "exotel".equals(doc(row.get("session_info")).get("callModeCourier")))return null;
            return new Plan("SESSION_ENDED","completed",null,null,false,false,false,false,false,false,true);
        }
        if(kind==Kind.CANCEL){
            if(requestedUser==null && requestedConsultant==null)return null;
            if(!java.util.Set.of("initiated","partially_accepted","accepted").contains(String.valueOf(phase)))return null;
            if(!"waiting".equals(row.get("status")) && !"initiated".equals(row.get("status")) && !"progress".equals(row.get("status")))return null;
            if(requestedUser!=null && !requestedUser.equals(user) || requestedConsultant!=null && !requestedConsultant.equals(cons))return null;
            String by=requestedUser!=null && requestedConsultant!=null?(requestedUser.equals(call.get("callerId"))?"user":"consultant"):
                    requestedUser!=null?"user":"consultant";
            return new Plan("CANCELLED","canceled",null,by,requestedUser==null && requestedConsultant!=null,false,false,
                    "consultant".equals(by) && "first_purchase".equals(doc(row.get("coupon")).get("type")),
                    "user".equals(by) && "session".equals(row.get("used_for")),false,false);
        }
        if("initiated".equals(phase) && "initiated".equals(row.get("status")))
            return new Plan("MISSED_BOTH","canceled","both",null,true,true,false,false,false,false,false);
        if(!"partially_accepted".equals(phase))return null;
        String first=call.get("firstAcceptedBy");
        if(!user.equals(first) && !cons.equals(first))return null; // fail closed on corrupt actor evidence
        if("session".equals(callType)){
            if(!"session".equals(row.get("used_for")) || !"progress".equals(row.get("status")))return null;
            return sessionMissPlan();
        }
        if(!"initiated".equals(row.get("status")))return null;
        if(user.equals(first))return new Plan("CONSULTANT_MISSED","missed",cons,null,true,false,false,false,false,true,false);
        return new Plan("USER_MISSED","canceled",user,null,false,true,true,false,false,false,false);
    }
    static Plan sessionMissPlan(){return new Plan("SESSION_SETTLED","completed",null,null,true,false,false,false,false,true,true);}
    public static double scheduledRefund(Document row) {
        Document info=doc(row.get("session_info")),meta=doc(info.get("sessionMeta"));
        if(meta.get("sessionTimeInMinutes")==null || info.get("price")==null)throw new IllegalStateException("SCHEDULED_REFUND_DATA_MISSING");
        double minutes=number(meta.get("sessionTimeInMinutes")),price=number(info.get("price"));
        double result=minutes*price;
        if(!Double.isFinite(result) || minutes<=0 || price<0)throw new IllegalStateException("INVALID_SCHEDULED_REFUND");
        return result;
    }
    private static double number(Object value){if(value==null)return 0;try{return value instanceof Number n?n.doubleValue():Double.parseDouble(String.valueOf(value));}
        catch(RuntimeException invalid){throw new IllegalStateException("INVALID_SCHEDULED_REFUND");}}
    static Document doc(Object value){return value instanceof Document d?d:new Document();}
}
