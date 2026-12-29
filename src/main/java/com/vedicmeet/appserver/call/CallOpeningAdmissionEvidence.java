package com.vedicmeet.appserver.call;

import org.bson.types.ObjectId;
import java.util.Date;

/** Original committed admission, not a client DTO or a fresh retry timestamp. */
public record CallOpeningAdmissionEvidence(String operationId,String admissionId,String roomId,String userId,
        String consultantId,String attemptId,String planDigest,Date startedAt,String callBy) {
    public CallOpeningAdmissionEvidence {
        if(roomId==null||userId==null||consultantId==null||!ObjectId.isValid(roomId)||!ObjectId.isValid(userId)||!ObjectId.isValid(consultantId)
                ||attemptId==null||!attemptId.matches("[A-Za-z0-9-]{1,128}")
                ||!((CallOpeningPreparationStore.TYPE+":"+roomId+":"+attemptId).equals(operationId))
                ||admissionId==null||!admissionId.matches("OPEN_ADMISSION:[A-Za-z0-9-]{1,128}")
                ||planDigest==null||!planDigest.matches("[a-f0-9]{64}")||startedAt==null||startedAt.getTime()<=0
                ||callBy==null||!java.util.List.of("user","cons","system").contains(callBy))
            throw CallOpeningEvidence.review("CALL_OPEN_ADMISSION_EVIDENCE_INVALID");
        startedAt=new Date(startedAt.getTime());
    }
    @Override public Date startedAt(){return new Date(startedAt.getTime());}
    public String token(){return CallOpeningPayloads.fingerprint("opening","runtime",operationId+"\n"+admissionId+"\n"+planDigest+"\n"+startedAt.getTime());}
    @Override public String toString(){return "CallOpeningAdmissionEvidence[redacted]";}
}
