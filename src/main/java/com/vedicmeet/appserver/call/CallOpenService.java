package com.vedicmeet.appserver.call;

import com.vedicmeet.appserver.telephony.ExotelConsultationDialService;
import org.bson.Document;
import java.util.Map;

/** Entry commits the parent and ready recovery work together. It never deletes runtime state. */
public class CallOpenService {
    private final CallOpeningPreparationStore preparations;
    private final ExotelConsultationDialService pstn;
    private final String audioCourier;
    public CallOpenService(CallOpeningPreparationStore preparations,ExotelConsultationDialService pstn,String audioCourier) {
        this.preparations=preparations;this.pstn=pstn;this.audioCourier=audioCourier;
    }
    public Map<String,String> openCall(String callBy,String user,String consultant,String room,String mode) {
        return openCall(callBy,user,consultant,room,mode,false);
    }
    public Map<String,String> openCall(String callBy,String user,String consultant,String room,String mode,boolean needLatency) {
        boolean carrier="audio".equals(mode)&&"exotel".equals(audioCourier);
        if(carrier){if(pstn==null)throw new IllegalStateException("EXOTEL_CONSULTATION_NOT_WIRED");pstn.requireEnabled();}
        Document plan=preparations.prepareReady(new CallOpeningPreparationStore.Request(room,user,consultant,callBy,mode,carrier?"exotel":"app",needLatency));
        // Internal correlation only; providers are delivered by the gated outbox, not claimed here.
        return Map.of("roomId",plan.getString("roomId"),"userId",plan.getString("userId"),"consultantId",plan.getString("consultantId"),
                "owner","java","attemptId",plan.getString("attemptId"),"status","initiated");
    }
}
