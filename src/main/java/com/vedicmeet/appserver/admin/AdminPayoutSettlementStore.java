package com.vedicmeet.appserver.admin;

import com.mongodb.client.model.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** All bookkeeping commits together. No provider/S3 requests, external cash transfer or parallel writes. */
@Repository
public class AdminPayoutSettlementStore {
    private final MongoTemplate mongo;
    public AdminPayoutSettlementStore(MongoTemplate mongo){this.mongo=mongo;}
    @Transactional(transactionManager="mongoTransactionManager")
    public Map<String,Object> settle(PayoutWorkbookParser.SheetData sheet,String mediaKey,Instant now,ZoneId zone){
        int skipped=0;Date[] range=PayoutSettlementDocuments.period(sheet.period(),zone);
        String month=now.atZone(zone).format(DateTimeFormatter.ofPattern("MMMM",Locale.ENGLISH));
        String year=String.valueOf(now.atZone(ZoneOffset.UTC).getYear());
        for(Map<String,Object> row:sheet.rows()){
            Object rawId=row.get("UserId");if(!PayoutMath.truthy(rawId)||"-".equals(rawId))continue;
            ObjectId id=new ObjectId(rawId.toString());
            String identity=range[0]!=null&&range[1]!=null?range[0].getTime()+":"+range[1].getTime():year+":"+month+":"+sheet.period();
            String key=hash(id.toHexString()+":"+identity);
            Document claim=mongo.getCollection(Collections.JAVA_PAYOUT_CLAIMS).findOneAndUpdate(new Document("_id",key),
                    new Document("$inc",new Document("attempts",1)).append("$setOnInsert",new Document("owner","java").append("consultantId",id).append("period",sheet.period()).append("createdAt",Date.from(now))),
                    new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER));
            if(claim==null)throw new IllegalStateException("Unable to claim payout");
            if("SETTLED".equals(claim.getString("state"))){skipped++;continue;}
            // Old source payout schema drops period, and old ledgers often have null payoutDate.
            // Check meta.period as well as the source overlap rule before touching any balance.
            List<Document> duplicateRules=new ArrayList<>();
            Document samePeriod=new Document("meta.period",sheet.period());
            if(range[0]==null||range[1]==null)samePeriod.append("meta.payoutYear",year).append("meta.payoutMonth",row.get("PayoutMonth"));
            duplicateRules.add(samePeriod);
            if(PayoutMath.truthy(row.get("TransactionId"))&&!"-".equals(row.get("TransactionId")))duplicateRules.add(new Document("meta.transactionId",row.get("TransactionId")));
            if(range[0]!=null&&range[1]!=null){
                duplicateRules.add(new Document("payoutDate.startDate",new Document("$gte",range[0]).append("$lte",range[1])));
                duplicateRules.add(new Document("payoutDate.endDate",new Document("$gte",range[0]).append("$lte",range[1])));
                duplicateRules.add(new Document("payoutDate.startDate",new Document("$lte",range[1]))
                        .append("payoutDate.endDate",new Document("$gte",range[0])));
            }
            Document priorLedger=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("consultantId",id)
                    .append("transactionFor","payout").append("isPayout",true).append("$or",duplicateRules)).first();
            if(priorLedger!=null){finishClaim(key,"SETTLED",claim.get("payoutId"),now);skipped++;continue;}
            Document consultant=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first();
            if(consultant==null)throw new IllegalArgumentException("Consultant does not exist");
            Object wallet=consultant.get("wallet");
            PayoutSettlementDocuments.Mapped mapped=PayoutSettlementDocuments.map(row,wallet,sheet.period(),year,now,zone);
            Object payoutId=claim.get("payoutId");
            if(payoutId!=null&&mapped.ledger()==null){skipped++;continue;}
            if(payoutId==null&&range[0]!=null&&range[1]!=null){
                Document old=mongo.getCollection(Collections.CONSULTANT_PAYOUTS).find(new Document("consultantId",id).append("status",true)
                        .append("settlementPeriod.startDate",range[0]).append("settlementPeriod.endDate",range[1])).first();
                if(old!=null)payoutId=old.get("_id");
            }
            if(mapped.ledger()!=null){
                double amount=((Number)mapped.ledger().get("coins")).doubleValue();
                Document converted=new Document("$convert",new Document("input","$wallet").append("to","double").append("onError",0).append("onNull",0));
                Document guard=new Document("_id",id).append("wallet",wallet).append("$expr",new Document("$gte",List.of(converted,amount)));
                Document after=mongo.getCollection(Collections.CONSULTANTS).findOneAndUpdate(guard,
                        new Document("$set",new Document("wallet",mapped.walletAfter())),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));
                if(after==null)throw new IllegalStateException("Payout wallet changed; retry the settlement");
                Document ledger=mapped.ledger();ledger.put("_id",new ObjectId());ledger.put("__v",0);ledger.put("updatedAt",Date.from(now));
                mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(ledger);
            }
            if(payoutId==null){Document payout=mapped.payout();payoutId=new ObjectId();payout.put("_id",payoutId);payout.put("__v",0);mongo.getCollection(Collections.CONSULTANT_PAYOUTS).insertOne(payout);}
            else {
                var updated=mongo.getCollection(Collections.CONSULTANT_PAYOUTS).updateOne(new Document("_id",payoutId),new Document("$set",mapped.payout()));
                if(updated.getMatchedCount()!=1)throw new IllegalStateException("Payout record changed; retry the settlement");
            }
            finishClaim(key,mapped.ledger()==null?"RECORDED":"SETTLED",payoutId,now);
        }
        mongo.getCollection(Collections.CONSULTANT_PAYOUT_TRACKS).updateOne(new Document("month",month).append("year",year).append("period",sheet.period()),
                new Document("$set",new Document("isSettlementComplete",true).append("payoutSheet",mediaKey).append("settlementDate",Date.from(now))
                        .append("settlementPeriod",new Document("startDate",range[0]).append("endDate",range[1])).append("updatedAt",Date.from(now)))
                        .append("$setOnInsert",new Document("createdAt",Date.from(now)).append("__v",0)),new UpdateOptions().upsert(true));
        // Node clears its bulk arrays before counting them. Preserve the published response, not use it as a financial metric.
        return Map.of("message","Payout settlement completed successfully","totalProcessed",sheet.totalProcessed(),"totalSettled",0,"skippedRecords",skipped);
    }
    private void finishClaim(String key,String state,Object payoutId,Instant now){
        Document set=new Document("state",state).append("updatedAt",Date.from(now));if(payoutId!=null)set.put("payoutId",payoutId);
        mongo.getCollection(Collections.JAVA_PAYOUT_CLAIMS).updateOne(new Document("_id",key),new Document("$set",set));
    }
    private String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
}
