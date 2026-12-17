package com.vedicmeet.appserver.call;

import com.corundumstudio.socketio.SocketIONamespace;
import com.vedicmeet.appserver.realtime.JoinAckTasks;
import com.vedicmeet.appserver.realtime.JoinCallAckService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import java.util.Map;

/** Async outbox consumer; completion belongs to the actual bounded ACK cycle, not queue admission. */
@Service
public class CallJoinDeliveryService {
    private static final Logger log=LoggerFactory.getLogger(CallJoinDeliveryService.class);
    private final CallJoinDeliveryStore store;private final JoinCallAckService ack;private final CallIntegrationOutboxService outbox;private final JoinAckTasks tasks;
    private final boolean ownershipApproved;
    @Autowired public CallJoinDeliveryService(CallJoinDeliveryStore store,JoinCallAckService ack,CallIntegrationOutboxService outbox,JoinAckTasks tasks,
            @Value("${vedicmeet.socket.join-ack-ownership-approved:false}") boolean ownershipApproved){this.store=store;this.ack=ack;this.outbox=outbox;this.tasks=tasks;this.ownershipApproved=ownershipApproved;}
    public CallJoinDeliveryService(CallJoinDeliveryStore store,JoinCallAckService ack,CallIntegrationOutboxService outbox,JoinAckTasks tasks){this(store,ack,outbox,tasks,false);}
    public boolean ownershipApproved(){return ownershipApproved;}
    private void requireOwnership(){if(!ownershipApproved)throw new IllegalStateException("JOIN_ACK_SOCKET_OWNERSHIP_NOT_APPROVED");}
    public void enqueue(String target,Map<String,Object> payload){requireOwnership();store.enqueue(target,payload);}
    public void enqueueRecovery(CallIntegrationOutboxService.ClaimedJob job,String target,Map<String,Object> payload){requireOwnership();store.enqueueRecovery(job,target,payload);}
    public void attach(SocketIONamespace namespace){ack.attach(namespace);}
    public void detach(){ack.detach();}
    public void request(String json){if(ownershipApproved)ack.request(json);}
    public void reply(String json){if(ownershipApproved)ack.reply(json);}
    public void start(CallIntegrationOutboxService.ClaimedJob job){
        requireOwnership();
        var delivery=store.claim(job);outbox.requireClaim(job);
        ack.begin(delivery).whenComplete((result,failure)->{
            try{tasks.work(()->{
                try{
                    if(failure!=null||result==null)throw new IllegalStateException("JOIN_ACK_OUTCOME_UNKNOWN");
                    if(!java.util.Set.of("ACKED","SUPERSEDED","TIMEOUT","NON_OK","NO_CLIENT_ACK").contains(result.status()))
                        throw new IllegalStateException("JOIN_ACK_CYCLE_INTERRUPTED");
                    store.finish(job,delivery,result.wire());
                    if(!"ACKED".equals(result.status())&&!"SUPERSEDED".equals(result.status()))
                        log.warn("join delivery finished without client acknowledgement status={} attempts={}",result.status(),result.attempts());
                }catch(RuntimeException problem){outbox.retryOrFail(job,new IllegalStateException("JOIN_ACK_CHECKPOINT_FAILED"),problem instanceof CallJoinDeliveryStore.ReviewRequired?1:Integer.MAX_VALUE);}
            });}catch(RuntimeException unavailable){
                // Leave RUNNING for token-fenced stale recovery; never mark a lost callback complete.
                log.warn("join delivery checkpoint scheduling unavailable");
            }
        });
    }
}
