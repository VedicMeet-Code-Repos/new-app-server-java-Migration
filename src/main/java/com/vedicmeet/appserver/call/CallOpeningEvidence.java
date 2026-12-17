package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.util.Date;
import java.util.Objects;

/** Private plan and public-minimal parent anchor must agree before any opening effect. */
public final class CallOpeningEvidence {
    private CallOpeningEvidence() {}
    public static Document binding(Document plan) {
        Document result=new Document();
        for(String field:new String[]{"id","policy","roomId","userId","consultantId","attemptId"})result.put(field,plan.get(field));
        return result;
    }
    public static String digest(Document plan) { return CallOpeningPayloads.fingerprint("opening","receipt",plan.toJson()); }
    public static Document anchor(Document plan) {
        return new Document("id",plan.get("id")).append("policy",plan.get("policy")).append("attemptId",plan.get("attemptId"))
                .append("planDigest",digest(plan));
    }
    public static Document snapshot(Document row) {
        Document info=doc(row.get("session_info"));
        return new Document("threadId",row.get("threadId")).append("used_for",row.get("used_for")).append("requested_time",row.get("requested_time"))
                .append("price",info.get("price")).append("coupon",row.get("coupon"))
                .append("storedMode",info.get("mode")).append("requestedMode",info.get("requestedMode"))
                .append("callModeCourier",info.get("callModeCourier"));
    }
    public static Document privatePlan(Document work) {
        if(work==null || !(work.get("plan") instanceof Document plan))throw review("CALL_OPEN_PRIVATE_PLAN_MISSING");
        if(!(plan.get("needLatency") instanceof Boolean latency))throw review("CALL_OPEN_PLAN_INVALID");
        var request=new CallOpeningPreparationStore.Request(text(plan.get("roomId")),text(plan.get("userId")),
                text(plan.get("consultantId")),text(plan.get("callBy")),text(plan.get("mode")),text(plan.get("courier")),latency);
        String attempt=text(plan.get("attemptId"));
        if(attempt==null||!attempt.matches("[A-Za-z0-9-]{1,128}"))throw review("CALL_OPEN_PLAN_INVALID");
        String id=CallOpeningPreparationStore.TYPE+":"+request.roomId()+":"+attempt;
        if(!id.equals(plan.get("id")) || !CallOpeningPreparationStore.POLICY.equals(plan.get("policy"))
                || !id.equals(work.get("_id")) || !CallOpeningPreparationStore.TYPE.equals(work.get("type")) || !"java".equals(work.get("owner"))
                || !binding(plan).append("planDigest",digest(plan)).equals(work.get("payload"))
                || !(plan.get("preparedAt") instanceof Date at) || at.getTime()<=0
                || !(plan.get("parentSnapshot") instanceof Document quote)
                || !quote.containsKey("storedMode") || !quote.containsKey("requestedMode") || !quote.containsKey("callModeCourier")
                || !(plan.get("userPayload") instanceof Document) || !(plan.get("consultantPayload") instanceof Document)
                || !(plan.get("userAudience") instanceof Document) || !(plan.get("consultantAudience") instanceof Document))
            throw review("CALL_OPEN_PRIVATE_PLAN_INVALID");
        return new Document(plan);
    }
    public static Document verify(Document row,Document work) {
        Document plan=privatePlan(work);
        if(row==null)throw review("CALL_OPEN_PARENT_MISSING");
        Document info=doc(row.get("session_info")),anchor=doc(info.get("opening"));
        if(!plan.get("id").equals(anchor.get("id")) || !plan.get("policy").equals(anchor.get("policy"))
                || !plan.get("attemptId").equals(anchor.get("attemptId")) || !digest(plan).equals(anchor.get("planDigest"))
                || !plan.get("roomId").equals(String.valueOf(row.get("_id"))) || !plan.get("userId").equals(row.get("user_id"))
                || !plan.get("consultantId").equals(row.get("consultant_id")) || !"java".equals(info.get("callOwner"))
                || !plan.get("attemptId").equals(info.get("callAttemptId")))
            throw review("CALL_OPEN_ORIGINAL_RECEIPT_INVALID");
        CallOpeningModes.require(new CallOpeningPreparationStore.Request(text(plan.get("roomId")),text(plan.get("userId")),
                text(plan.get("consultantId")),text(plan.get("callBy")),text(plan.get("mode")),text(plan.get("courier")),
                Boolean.TRUE.equals(plan.get("needLatency"))),row);
        CallOpeningModes.requireUnchanged(row,plan.get("parentSnapshot",Document.class));
        return plan;
    }
    public static boolean superseded(Document row,Document plan) {
        if(row==null || !"initiated".equals(row.get("status")))return true;
        Document info=doc(row.get("session_info"));
        return !"java".equals(info.get("callOwner")) || !Objects.equals(plan.get("attemptId"),info.get("callAttemptId"))
                || !Objects.equals(plan.get("userId"),row.get("user_id")) || !Objects.equals(plan.get("consultantId"),row.get("consultant_id"))
                || info.containsKey("scheduledRejoin") || Boolean.TRUE.equals(info.get("terminalEffectsPending"))
                || Boolean.TRUE.equals(info.get("completionEffectsPending"));
    }
    static Document doc(Object value){return value instanceof Document d?d:new Document();}
    static String text(Object value){return value instanceof String s?s:null;}
    static CallOpeningPreparationStore.ReviewRequired review(String code){return new CallOpeningPreparationStore.ReviewRequired(code);}
}
