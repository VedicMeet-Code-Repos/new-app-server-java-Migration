package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.MediaUploadService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.util.*;

@Service
public class AdminPayoutSettlementService {
    private static final Logger log=LoggerFactory.getLogger(AdminPayoutSettlementService.class);
    private final PayoutWorkbookParser parser;private final MediaUploadService media;private final AdminPayoutSettlementStore store;
    private final MongoTemplate mongo;private final boolean enabled;private final Clock clock;private final ZoneId zone;
    @Autowired
    public AdminPayoutSettlementService(PayoutWorkbookParser parser,MediaUploadService media,AdminPayoutSettlementStore store,MongoTemplate mongo,
            @Value("${vedicmeet.payout.execution-enabled:false}")boolean enabled,@Value("${vedicmeet.node-server-time-zone:UTC}")String zone){
        this(parser,media,store,mongo,enabled,Clock.systemUTC(),ZoneId.of(zone));
    }
    AdminPayoutSettlementService(PayoutWorkbookParser parser,MediaUploadService media,AdminPayoutSettlementStore store,MongoTemplate mongo,boolean enabled,Clock clock,ZoneId zone){
        this.parser=parser;this.media=media;this.store=store;this.mongo=mongo;this.enabled=enabled;this.clock=clock;this.zone=zone;
    }
    public Map<String,Object> upload(MultipartFile file){
        if(!enabled)throw new IllegalStateException("Payout settlement execution is disabled pending human review");
        if(file==null||file.isEmpty())throw new IllegalArgumentException("No payout file uploaded.");
        if(file.getSize()>10485760)throw new IllegalArgumentException("Payout workbook exceeds byte limit");
        byte[] bytes;try{bytes=file.getBytes();}catch(java.io.IOException invalid){throw new IllegalArgumentException("Unable to read payout workbook",invalid);}
        PayoutWorkbookParser.SheetData data=parser.parse(bytes,zone);
        // Parse the original bytes, never download from a user-controlled/public media URL.
        String name=file.getOriginalFilename()==null?"":file.getOriginalFilename();
        int dot=name.lastIndexOf('.');String extension=dot<0?"":name.substring(dot);
        String key=media.upload(bytes,"payout",extension,file.getContentType());
        try{return store.settle(data,key,clock.instant(),zone);}
        catch(RuntimeException failed){
            try{mongo.getCollection(Collections.JAVA_MEDIA_RECONCILIATION).insertOne(new Document("_id",new ObjectId()).append("newKeys",List.of(key))
                    .append("action","ADMIN_PAYOUT_SETTLEMENT").append("status","REVIEW_REQUIRED").append("createdAt",Date.from(clock.instant())));}
            catch(RuntimeException reviewFailed){log.warn("Payout media reconciliation requires review ({})",reviewFailed.getClass().getSimpleName());}
            throw failed;
        }
    }
}
