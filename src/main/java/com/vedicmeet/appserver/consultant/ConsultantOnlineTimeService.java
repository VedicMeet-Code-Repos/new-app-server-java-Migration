package com.vedicmeet.appserver.consultant;

import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.Date;
import java.util.Map;

@Service
public class ConsultantOnlineTimeService {
    private static final Logger log=LoggerFactory.getLogger(ConsultantOnlineTimeService.class);
    private final ConsultantOnlineTimeStore store;
    private final boolean enabled,writes,approved,reconcileEnabled;private final String owner;
    @Autowired
    public ConsultantOnlineTimeService(ConsultantOnlineTimeStore store,
            @Value("${vedicmeet.consultant-session.online-time-enabled:false}")boolean enabled,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,
            @Value("${vedicmeet.consultant-session.online-time-review-approved:false}")boolean approved,
            @Value("${vedicmeet.socket.online-time-reconcile-enabled:false}")boolean reconcileEnabled,
            @Value("${vedicmeet.ownership.consultant-availability:}")String owner){this.store=store;this.enabled=enabled;this.writes=writes;this.approved=approved;this.reconcileEnabled=reconcileEnabled;this.owner=owner;}
    public ConsultantOnlineTimeService(ConsultantOnlineTimeStore store,boolean enabled,boolean writes,
                                       boolean approved,String owner){
        this(store,enabled,writes,approved,false,owner);
    }
    @PostConstruct public void validateActivation(){if(enabled&&!ready())throw new IllegalStateException("ONLINE_TIME_OWNERSHIP_REVIEW_REQUIRED");}
    public Map<String,Object> dashboard(Document actor,Object range){
        if(!ready())throw new Disabled();if(actor==null||!(actor.get("_id") instanceof ObjectId id))throw new IllegalArgumentException("Invalid consultant");
        return store.dashboard(id,ConsultantOnlineTimeDashboard.range(range),new Date());
    }
    public void handleAvailabilityToggle(String consultantId,String statusKey,boolean newValue,Document sessionsStatus){
        if(!reconcileEnabled||!ready()||statusKey==null||!java.util.Set.of("isChatLive","isVoiceLive","isVideoLive").contains(statusKey))return;
        if(!ObjectId.isValid(consultantId))return;
        try{store.reconcileAvailability(new ObjectId(consultantId),sessionsStatus,new Date());}
        catch(RuntimeException failure){
            log.warn("Online-time availability reconciliation failed consultantId={}",consultantId);
            // Do not swallow a joined Mongo transaction failure or expose driver details to the client.
            throw new TrackingFailure(failure);
        }
    }
    public int flushOpenSessions(){
        if(!reconcileEnabled||!ready())return 0;
        return store.flushOpenSessions(new Date());
    }
    public void requireStatisticsFlushReady(){if(!reconcileEnabled||!ready())throw new Disabled();}
    public int flushForStatistics(){requireStatisticsFlushReady();return store.flushOpenSessions(new Date());}
    private boolean ready(){return enabled&&writes&&approved&&"java".equals(owner);}
    public static final class TrackingFailure extends IllegalStateException{
        public TrackingFailure(RuntimeException cause){super("Internal server error",cause);}
    }
    public static final class Disabled extends IllegalStateException{public Disabled(){super("Java online-time tracking is disabled");}}
}
