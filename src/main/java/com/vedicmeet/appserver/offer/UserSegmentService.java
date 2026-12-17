package com.vedicmeet.appserver.offer;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;

/** Current Node735a12d segment reads: one facet, shared snapshot reuse, ordered best-effort output. */
@Service
public class UserSegmentService {
    private final MongoTemplate mongo;
    private final Clock clock;
    @Autowired
    public UserSegmentService(MongoTemplate mongo){this(mongo,Clock.systemDefaultZone());}
    public UserSegmentService(MongoTemplate mongo,Clock clock){this.mongo=mongo;this.clock=clock;}
    public List<String> getUserSegments(Object userId){return getUserSegments(userId,null,null);}
    public List<String> getUserSegments(Object userId,Document suppliedUser,Document suppliedStats){
        try{
            Date now=Date.from(clock.instant());
            Document user=suppliedUser!=null?suppliedUser:mongo.getCollection(Collections.USERS)
                    .find(new Document("_id",new ObjectId(String.valueOf(userId)))).first();
            if(user==null)return List.of();
            Document recharge=null;RuntimeException walletFailure=null;
            try{
                recharge=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("userId",user.get("_id"))
                        .append("transactionFor","topup").append("userType","user").append("transactionType",0))
                        .sort(new Document("createdAt",-1)).first();
            }catch(RuntimeException failure){walletFailure=failure;}
            // Node starts both Promise.all reads even if the wallet promise rejects.
            // Retain attempts/results without claiming parallel latency or snapshot isolation.
            Document stats=suppliedStats!=null?suppliedStats:getWaitlistConsultationStats(user,now);
            if(walletFailure!=null)throw walletFailure;
            return OfferSegmentPolicy.segments(user,recharge,stats,now,clock.getZone());
        }catch(RuntimeException ignored){return List.of();}
    }
    public Document getWaitlistConsultationStats(Document user,Date now){
        if(user==null)return OfferWaitlistStats.empty();
        Document facet=mongo.getCollection(Collections.WAITLISTS)
                .aggregate(OfferWaitlistStats.pipeline(user,now,clock.getZone())).first();
        return OfferWaitlistStats.result(facet);
    }
}
