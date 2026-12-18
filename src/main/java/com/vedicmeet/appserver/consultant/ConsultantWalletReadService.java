package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Consultant wallet/payout reads from consultant-service.js.
 *
 * <p>This deliberately keeps the Node money ladder (credit minus debit, then PG, then TDS)
 * and its response field names. It never mutates a wallet.</p>
 */
@Service
public class ConsultantWalletReadService {

    private final MongoTemplate mongo;
    private final Clock clock;

    @Autowired
    public ConsultantWalletReadService(MongoTemplate mongo) {
        this(mongo, Clock.systemDefaultZone());
    }

    public ConsultantWalletReadService(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    public Map<String, Object> wallet(Document actor, String filterBy, String userType) {
        Map<String,Object> query=new LinkedHashMap<>();
        if(filterBy!=null)query.put("filterBy",filterBy);
        if(userType!=null)query.put("userType",userType);
        return wallet(actor,query);
    }

    /** Original query stays separate from Node's merged/decrypted validation input. */
    public Map<String,Object> wallet(Document actor,Map<String,Object> query) {
        ObjectId consultantId=id(actor.get("_id"),"CONSULTANT_ID_REQUIRED");
        var window=ConsultantWalletOverviewPlan.window(query==null?Map.of():query,clock.instant());
        List<Document> lifetime=overviewRows(0,consultantId,window);
        List<Document> weekly=overviewRows(1,consultantId,window);
        List<Document> earning=overviewRows(2,consultantId,window);
        List<Document> available=overviewRows(3,consultantId,window);
        List<Document> ranking=overviewRows(4,consultantId,window);
        Integer position=null;
        for(int i=0;i<ranking.size();i++){
            Object rankedId=ranking.get(i).get("_id");
            if(rankedId==null)throw new IllegalStateException("Malformed consultant ranking data");
            if(consultantId.toHexString().equals(rankedId.toString())){position=i+1;break;}
        }
        if(position==null){
            List<Document> fallback=overviewRows(5,consultantId,window);
            if(fallback.isEmpty()||ConsultantWalletOverviewPlan.net(fallback)<=0)position=0;
        }
        Document master=mongo.getCollection(Collections.MASTERS).find().first();
        Map<String,Object> result=ConsultantWalletOverviewPlan.result(window,lifetime,weekly,earning,available,position,master);
        // Node 554e0d9: the payout period the admin chose to show on the consultant wallet
        result.put("walletPaymentInfo",WalletPayoutVisibility.consultantInfo(mongo,consultantId));
        return result;
    }

    private List<Document> overviewRows(int query,ObjectId actor,ConsultantWalletOverviewPlan.Window window) {
        return mongo.getCollection(Collections.WALLET_TRANSACTIONS)
                .aggregate(ConsultantWalletOverviewPlan.pipeline(query,actor,window)).into(new ArrayList<>());
    }

    /** Compatibility helper; the mapped route retains the original raw query shape. */
    public Map<String,Object> walletHistory(Document actor,String month) {
        return walletHistoryQuery(actor,month==null?Map.of():Map.of("month",month));
    }

    public Map<String,Object> walletHistoryQuery(Document actor,Map<String,Object> query) {
        ObjectId consultantId=id(actor.get("_id"),"CONSULTANT_ID_REQUIRED");
        Instant now=clock.instant();
        Document master=mongo.getCollection(Collections.MASTERS).find().first();
        List<Document> transactions=mongo.getCollection(Collections.WALLET_TRANSACTIONS)
                .find(new Document("consultantId",consultantId).append("userType","cons")
                        .append("isConsTransfer",false).append("createdAt",
                                new Document("$gte",ConsultantHistoryReadPlan.sevenMonthsAgo(now))))
                .into(new ArrayList<>());
        return ConsultantHistoryReadPlan.history(transactions,query==null?Map.of():query,master,now,clock.getZone());
    }

    public Map<String,Object> payoutHistory(Document actor) {
        Instant now=clock.instant();
        List<Document> raw=mongo.getCollection(Collections.CONSULTANT_PAYOUTS)
                .find(new Document("consultantId",actor.get("_id"))).into(new ArrayList<>());
        return ConsultantHistoryReadPlan.payouts(raw,now,clock.getZone());
    }

    static LedgerBuckets classify(List<Document> transactions,LocalDate fromInclusive,LocalDate toExclusive) {
        return ConsultantHistoryReadPlan.classify(transactions,fromInclusive,toExclusive,Instant.now(),Clock.systemDefaultZone().getZone());
    }

    static void add(Document transaction,LedgerBuckets result) {
        ConsultantHistoryReadPlan.add(transaction,result);
    }

    static Period period(String requested) {
        return period(requested, Clock.systemUTC());
    }

    static Period period(String requested, Clock clock) {
        Map<String,Object> input=new LinkedHashMap<>();
        if(requested!=null)input.put("filterBy",requested);
        var window=ConsultantWalletOverviewPlan.window(input,clock.instant());
        return new Period(String.valueOf(window.filterBy()),window.start(),window.end());
    }

    private static ObjectId id(Object value, String error) {
        if (value instanceof ObjectId id) return id;
        if (value != null && ObjectId.isValid(String.valueOf(value))) return new ObjectId(String.valueOf(value));
        throw new IllegalArgumentException(error);
    }
    record Period(String name, Date start, Date end) {}
    record Rates(double pg, double tds) {}
    static final class LedgerBuckets {
        final Set<String> orderIds = new LinkedHashSet<>();
        double chatEarning;
        double callEarning;
        double fixedEarning;
        double walletDeduct;
        double walletRefund;
    }
}
