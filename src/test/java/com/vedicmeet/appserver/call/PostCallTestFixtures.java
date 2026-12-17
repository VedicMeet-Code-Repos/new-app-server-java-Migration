package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.util.ArrayList;
import java.util.Date;

final class PostCallTestFixtures {
    static Document payload(){return payload("COMPLETION");}
    static Document payload(String kind){
        Document p=new Document("userId","U").append("consultantId","C").append("waitlistId","R").append("attemptId","A")
                .append("receiptKind",kind).append("receiptId",("TERMINAL".equals(kind)?"CALL_TERMINAL:":"CALL_COMPLETION:")+"a".repeat(64))
                .append("threadId","THREAD").append("callEndedBy","user").append("usedFor","private_call").append("sessionType","NORMAL")
                .append("bookType",null).append("couponType",null).append("callDurationSeconds",179.0).append("actualUserDeduction",20.0)
                .append("sessionTiming",new Document("startTime",new Date(1_800_000_000_000L)).append("endTime",new Date(1_800_000_179_000L)))
                .append("amounts",new Document("base",20.0).append("consultant",12.0).append("platform",8.0).append("user",0.0));
        p=PostCallEvidence.canonical(p);p.put("postCallId",PostCallEvidence.id(p));return p;
    }
    static CallIntegrationOutboxService.ClaimedJob job(Document p){
        var steps=new ArrayList<String>();Document raw=new Document("_id",p.get("postCallId")).append("type","CALL_POST_PROCESSING").append("status","RUNNING")
                .append("owner","java").append("claimToken","T").append("payload",Document.parse(p.toJson())).append("completedSteps",steps).append("work",new Document());
        return new CallIntegrationOutboxService.ClaimedJob(p.getString("postCallId"),"CALL_POST_PROCESSING",p,1,steps,raw);
    }
    static Document waitlist(Document p){return new Document("_id",p.get("waitlistId")).append("user_id",p.get("userId")).append("consultant_id",p.get("consultantId")).append("status","completed")
            .append("timeLap",Document.parse(p.get("sessionTiming",Document.class).toJson())).append("onCompletion",new Document("callDurationInSeconds",p.get("callDurationSeconds")))
            .append("session_info",new Document("callOwner","java").append("callAttemptId",p.get("attemptId")).append("postCallId",p.get("postCallId")).append("postCallPending",true)
                    .append("COMPLETION".equals(p.get("receiptKind"))?"completionId":"terminalSettlementIntentId",p.get("receiptId")));}
}
