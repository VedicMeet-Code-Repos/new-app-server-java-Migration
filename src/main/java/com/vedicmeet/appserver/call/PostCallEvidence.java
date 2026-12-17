package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.bson.types.ObjectId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;

/** Internal settlement snapshot identity, not an authentication signature or mobile DTO. */
public final class PostCallEvidence {
    static final String POLICY="NODE_735a12d_POST_CALL_V1";
    private PostCallEvidence(){}
    public static class ReviewRequired extends RuntimeException {
        public ReviewRequired(String code){super(code);}
    }
    public static Document canonical(Document input){
        if(input==null)throw new ReviewRequired("POST_CALL_PAYLOAD_MISSING");
        if(input.get("policyVersion")!=null&&!POLICY.equals(input.get("policyVersion")))throw new ReviewRequired("POST_CALL_POLICY_REVIEW_REQUIRED");
        Document timing=doc(input.get("sessionTiming")),amounts=doc(input.get("amounts"));
        String kind=required(input,"receiptKind"),receipt=required(input,"receiptId");
        String prefix=switch(kind){case "COMPLETION"->"CALL_COMPLETION:";case "TERMINAL"->"CALL_TERMINAL:";default->throw new ReviewRequired("POST_CALL_RECEIPT_KIND_INVALID");};
        if(!receipt.matches(prefix+"[a-f0-9]{64}"))throw new ReviewRequired("POST_CALL_RECEIPT_INVALID");
        Date end=date(timing.get("endTime"));if(end==null)throw new ReviewRequired("POST_CALL_END_REQUIRED");
        double seconds=number(input.get("callDurationSeconds")),deducted=number(input.get("actualUserDeduction"));
        if(seconds<0||deducted<0)throw new ReviewRequired("POST_CALL_NEGATIVE_DURATION_OR_DEBIT");
        return new Document("policyVersion",POLICY).append("userId",required(input,"userId")).append("consultantId",required(input,"consultantId"))
                .append("waitlistId",required(input,"waitlistId")).append("attemptId",required(input,"attemptId"))
                .append("receiptKind",kind).append("receiptId",receipt).append("threadId",optional(input.get("threadId")))
                .append("callEndedBy",optional(input.get("callEndedBy"))).append("usedFor",required(input,"usedFor"))
                .append("bookType",optional(input.get("bookType"))).append("sessionType",required(input,"sessionType"))
                .append("couponType",optional(input.get("couponType"))).append("callDurationSeconds",seconds).append("actualUserDeduction",deducted)
                .append("sessionTiming",new Document("startTime",date(timing.get("startTime"))).append("endTime",end))
                .append("amounts",new Document("base",number(amounts.get("base"))).append("consultant",number(amounts.get("consultant")))
                        .append("platform",number(amounts.get("platform"))).append("user",number(amounts.get("user"))));
    }
    public static String id(Document payload){try{return "CALL_POST:"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical(payload).toJson().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    public static Document payload(CallIntegrationOutboxService.ClaimedJob job){
        if(job==null||!"CALL_POST_PROCESSING".equals(job.type()))throw new ReviewRequired("POST_CALL_JOB_TYPE_INVALID");
        Document snapshot=canonical(job.payload());String expected=id(snapshot);
        if(!expected.equals(job.id())||!expected.equals(job.payload().get("postCallId")))throw new ReviewRequired("POST_CALL_IDENTITY_REVIEW_REQUIRED");
        snapshot.put("postCallId",expected);return snapshot;
    }
    static Document claimFilter(CallIntegrationOutboxService.ClaimedJob job){
        String token=job.raw()==null?null:job.raw().getString("claimToken");
        if(token==null||token.isBlank())throw new IllegalStateException("POST_CALL_CLAIM_TOKEN_REQUIRED");
        return new Document("_id",job.id()).append("type","CALL_POST_PROCESSING").append("owner","java").append("status","RUNNING").append("claimToken",token);
    }
    static Document parentFilter(Document p){String receiptField="COMPLETION".equals(p.get("receiptKind"))?"session_info.completionId":"session_info.terminalSettlementIntentId";
        return new Document("_id",objectId(p.get("waitlistId"))).append("user_id",p.get("userId")).append("consultant_id",p.get("consultantId"))
                .append("status","completed").append("session_info.callOwner","java").append("session_info.callAttemptId",p.get("attemptId"))
                .append(receiptField,p.get("receiptId")).append("session_info.postCallId",p.get("postCallId"))
                .append("timeLap.endTime",doc(p.get("sessionTiming")).get("endTime")).append("onCompletion.callDurationInSeconds",p.get("callDurationSeconds"));}
    static Document doc(Object value){return value instanceof Document d?d:new Document();}
    static Object objectId(Object value){return value instanceof ObjectId?value:value!=null&&ObjectId.isValid(String.valueOf(value))?new ObjectId(String.valueOf(value)):value;}
    private static String required(Document source,String key){String value=optional(source.get(key));if(value==null||value.isBlank()||value.length()>128||!value.matches("[A-Za-z0-9:_-]+"))throw new ReviewRequired("POST_CALL_FIELD_INVALID_"+key);return value;}
    private static String optional(Object value){if(value==null)return null;if(!(value instanceof String text)||text.length()>256)throw new ReviewRequired("POST_CALL_STRING_INVALID");return text;}
    private static Date date(Object value){if(value==null)return null;if(!(value instanceof Date at))throw new ReviewRequired("POST_CALL_DATE_INVALID");return new Date(at.getTime());}
    static double number(Object value){if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue()))throw new ReviewRequired("POST_CALL_NUMBER_INVALID");return n.doubleValue()==0?0:n.doubleValue();}
}
