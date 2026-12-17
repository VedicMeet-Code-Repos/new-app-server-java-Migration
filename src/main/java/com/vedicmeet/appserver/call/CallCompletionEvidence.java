package com.vedicmeet.appserver.call;

import org.bson.Document;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;
import java.util.Objects;

/** Internal snapshot, not a mobile DTO. Never infer another attempt after a lost claim. */
public record CallCompletionEvidence(String roomId,String userId,String consultantId,String attemptId,
                                     Date startedAt,Date endedAt,String rejoinId) {
    public CallCompletionEvidence{
        for(String value:new String[]{roomId,userId,consultantId,attemptId})if(value==null||!value.matches("[A-Za-z0-9:_-]{1,128}"))throw new IllegalArgumentException("INVALID_COMPLETION_BINDING");
        if(endedAt==null||rejoinId!=null&&!rejoinId.matches("SESSION_REJOIN:[a-f0-9]{64}"))throw new IllegalArgumentException("INVALID_COMPLETION_EVIDENCE");
        startedAt=copy(startedAt);endedAt=copy(endedAt);
    }
    @Override public Date startedAt(){return copy(startedAt);}
    @Override public Date endedAt(){return copy(endedAt);}
    @Override public String toString(){return "CallCompletionEvidence[redacted]";}
    public String id(){try{return "CALL_COMPLETION:"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((roomId+"\n"+userId+"\n"+consultantId+"\n"+attemptId).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    public double durationSeconds(){return startedAt==null?0:Math.max(0,Math.floor((endedAt.getTime()-startedAt.getTime())/1000.0));}
    public Document binding(){return new Document("completionId",id()).append("roomId",roomId).append("userId",userId).append("consultantId",consultantId).append("attemptId",attemptId);}
    public boolean matches(Document row){if(row==null)return false;Document info=doc(row.get("session_info"));
        return Objects.equals(roomId,text(row.get("_id")))&&Objects.equals(userId,text(row.get("user_id")))&&Objects.equals(consultantId,text(row.get("consultant_id")))
                &&"java".equals(info.get("callOwner"))&&Objects.equals(attemptId,info.get("callAttemptId"))&&Objects.equals(startedAt,doc(row.get("timeLap")).get("startTime"))
                &&Objects.equals(rejoinId,doc(info.get("scheduledRejoin")).get("id"));}
    public static CallCompletionEvidence from(Document row,Date at){Document info=doc(row==null?null:row.get("session_info"));if(row==null||!"java".equals(info.get("callOwner")))throw new IllegalArgumentException("COMPLETION_OWNER_REQUIRED");
        return new CallCompletionEvidence(text(row.get("_id")),text(row.get("user_id")),text(row.get("consultant_id")),text(info.get("callAttemptId")),doc(row.get("timeLap")).getDate("startTime"),at,doc(info.get("scheduledRejoin")).getString("id"));}
    private static Date copy(Date at){return at==null?null:new Date(at.getTime());}
    static Document doc(Object value){return value instanceof Document d?d:new Document();}
    private static String text(Object value){return value==null?null:String.valueOf(value);}
}
