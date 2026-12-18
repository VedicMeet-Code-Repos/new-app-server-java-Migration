package com.vedicmeet.appserver.admin;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.consultant.WalletPayoutVisibility;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Admin consultant-payout module. Port of utils/classes/payout-service.js (routed by
 * rest-apis/modules/admin/payout.js). Native workbook and transactional bookkeeping delegates
 * replace the former file stubs. Execution stays default-off pending financial/provider review.
 */
@Service
public class AdminPayoutService {

    private static final Pattern LEADING_INT = Pattern.compile("^[+-]?\\d+");

    private final MongoTemplate mongo;
    @SuppressWarnings("unused")
    private final AdminMongoSupport support;
    private final AppConstants constants;
    private final boolean payoutExecutionEnabled;
    private final AdminPayoutWorkbookService workbooks;
    private final AdminPayoutSettlementService settlements;

    @Autowired
    public AdminPayoutService(MongoTemplate mongo, AdminMongoSupport support, AppConstants constants,
                              @Value("${vedicmeet.payout.execution-enabled:false}") boolean payoutExecutionEnabled,
                              AdminPayoutWorkbookService workbooks, AdminPayoutSettlementService settlements) {
        this.mongo=mongo;this.support=support;this.constants=constants;this.payoutExecutionEnabled=payoutExecutionEnabled;
        this.workbooks=workbooks;this.settlements=settlements;
    }

    public AdminPayoutService(MongoTemplate mongo, AdminMongoSupport support, AppConstants constants,
                              boolean payoutExecutionEnabled) {
        this(mongo,support,constants,payoutExecutionEnabled,new AdminPayoutWorkbookService(mongo,"UTC"),null);
    }

    /** Source downloadExel: actual XLSX bytes, not an empty CSV or JSON success seam. */
    public AdminPayoutWorkbookService.Export export(Map<String, String> query) {
        return workbooks.build(query,false);
    }

    /** Source period-filtered workbook, retaining its inclusive-end query and display timezone. */
    public AdminPayoutWorkbookService.Export exportWithPeriod(Map<String, String> query) {
        return workbooks.build(query,true);
    }

    /**
     * MONEY / HUMAN-REVIEW REQUIRED — payout.js:45-63 -> PayoutService.uploadExcelWithSettlement(req.body, req.files)
     * parses an uploaded settlement spreadsheet and writes payout + wallet records (moves money). Double-gated:
     * (1) {@code @MigrationWrite} on the controller (MIGRATION_WRITES_ENABLED=false blocks the route before this
     * runs) and (2) {@code vedicmeet.payout.execution-enabled} (PAYOUT_EXECUTION_ENABLED=false) below.
     * Startup additionally requires explicit Java ownership, media and recorded review approval.
     * This records already-processed bank transfers; it does not send money to a bank provider.
     */
    public Map<String, Object> uploadWithSettlement(Map<String, Object> body) {
        return uploadWithSettlement(body,null);
    }
    public Map<String, Object> uploadWithSettlement(Map<String, Object> body, MultipartFile file) {
        if (!payoutExecutionEnabled) {
            throw new IllegalStateException("Payout settlement execution is disabled pending human review");
        }
        if(settlements==null)throw new IllegalStateException("Payout settlement service is not configured");
        return settlements.upload(file);
    }

    public Map<String, Object> list(Map<String, String> query) {
        Map<String, String> input = query == null ? Map.of() : query;
        int page = jsInt(input.get("page"), 1);
        int limit = jsInt(input.get("limit"), 1000);
        int skipIndex = (page - 1) * limit;
        String search = input.getOrDefault("search", "");

        Document params = new Document("status", true).append("isDeleted", false);
        if (search != null && !search.isEmpty()) {
            // FAITHFUL(node-quirk): payout-service.js:316-320 sets BOTH name and userName to the same unescaped regex.
            params.append("name", new Document("$regex", ".*" + search + ".*").append("$options", "i"));
            params.append("userName", new Document("$regex", ".*" + search + ".*").append("$options", "i"));
        }

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$match", params));
        pipeline.add(Document.parse("{ $lookup: { from: 'wallet_transactions', let: { consultantId: '$_id' }, pipeline: [ { $match: { $expr: { $eq: [ '$$consultantId', '$consultantId' ] }, userType: 'cons', isConsTransfer: false } }, { $group: { _id: null, totalCredits: { $sum: { $cond: [ { $eq: [ '$transactionType', 0 ] }, { $toDouble: '$coins' }, 0 ] } }, totalDebits: { $sum: { $cond: [ { $eq: [ '$transactionType', 1 ] }, { $toDouble: '$coins' }, 0 ] } } } } ], as: 'consWallet' } }"));
        pipeline.add(Document.parse("{ $lookup: { from: 'banks', let: { consultantId: '$_id' }, pipeline: [ { $match: { $expr: { $and: [ { $eq: [ '$$consultantId', '$consultantId' ] }, { $eq: [ '$documentType', 'PANCARD' ] } ] } } } ], as: 'consPancard' } }"));
        pipeline.add(Document.parse("{ $lookup: { from: 'banks', let: { consultantId: '$_id' }, pipeline: [ { $match: { $expr: { $and: [ { $eq: [ '$$consultantId', '$consultantId' ] }, { $eq: [ '$documentType', 'BANK' ] } ] } } } ], as: 'consBank' } }"));
        pipeline.add(Document.parse("{ $unwind: '$consWallet' }"));
        pipeline.add(Document.parse("{ $unwind: { path: '$consPancard', preserveNullAndEmptyArrays: true } }"));
        pipeline.add(Document.parse("{ $unwind: { path: '$consBank', preserveNullAndEmptyArrays: true } }"));
        pipeline.add(Document.parse("{ $addFields: { name: '$accountName', email: '$details.email', mobile: '$details.phone', countryCode: '$details.phonePrefix', createdAt: '$created_at' } }"));
        pipeline.add(Document.parse("{ $project: { _id: 1, name: 1, email: 1, createdAt: 1, consWallet: 1, countryCode: 1, wallet: 1, mobile: 1, panNumber: '$consPancard.panNumber', accountNumber: '$consBank.accountNumber', bankName: '$consBank.bankName', ifsc: '$consBank.ifsc', bankHolderName: '$consBank.bankHolderName' } }"));
        pipeline.add(new Document("$facet", new Document("list", List.of(
                new Document("$sort", new Document("createdAt", -1)),
                new Document("$skip", skipIndex),
                new Document("$limit", limit)))
                .append("count", List.of(new Document("$count", "total")))));

        List<Document> aggregated = mongo.getCollection(Collections.CONSULTANTS).aggregate(pipeline).into(new ArrayList<>());

        // FAITHFUL: payout-service.js:509 destructures the single $facet document ([{ list = [], count = [] }]).
        List<Document> rows = new ArrayList<>();
        List<Document> count = new ArrayList<>();
        if (!aggregated.isEmpty()) {
            Document facet = aggregated.get(0);
            List<Document> facetList = facet.getList("list", Document.class);
            List<Document> facetCount = facet.getList("count", Document.class);
            if (facetList != null) rows = facetList;
            if (facetCount != null) count = facetCount;
        }
        int total = 0;
        if (!count.isEmpty()) {
            total = ((Number) count.get(0).get("total")).intValue();
        }

        List<Document> finalList = new ArrayList<>();
        for (Document data : rows) {
            Document wallet = (Document) data.get("consWallet");
            double totalCredits = number(wallet == null ? null : wallet.get("totalCredits"));
            double totalDebits = number(wallet == null ? null : wallet.get("totalDebits"));
            double availableBalance = totalCredits - totalDebits;
            data.put("coins", getThePayableAmount(availableBalance));
            finalList.add(data);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("finalList", finalList);
        result.put("total", total);
        return result;
    }

    /**
     * FAITHFUL: payout-service.js:24-47 getThePayableAmount. Reads master.payment.PG/TDS (defaults 2.5/10 when
     * falsy) and applies PG then TDS, re-rounding each intermediate to 2 decimals (JS toFixed) before subtracting.
     * PayoutMath rounds the exact binary double, including float boundaries and negative zero.
     */
    private String getThePayableAmount(double availableBalance) {
        Document master = mongo.getCollection(Collections.MASTERS).find(new Document()).first();
        Document payment = master == null ? null : (Document) master.get("payment");
        return PayoutMath.payable(availableBalance,payment);
    }

    public Map<String, Object> walletPayoutVisibility() {
        return WalletPayoutVisibility.get(mongo);
    }

    public Map<String, Object> setWalletPayoutVisibility(Map<String, Object> input) {
        return WalletPayoutVisibility.set(mongo, input);
    }

    public Map<String, Object> specificMonth(Map<String, String> query) {
        return listForSpecificMonth(query);
    }

    Map<String, Object> listForSpecificMonth(Map<String, String> query) {
        Map<String, String> input = query == null ? Map.of() : query;
        String search = input.getOrDefault("search", "");
        String month = input.get("month");
        String year = input.get("year");

        Document match = new Document("month", month).append("year", year);
        if (search != null && !search.isEmpty()) {
            // FAITHFUL(node-quirk): payout-service.js:540-542 adds an unescaped name regex to the $match.
            match.append("name", new Document("$regex", ".*" + search + ".*").append("$options", "i"));
        }

        List<Document> consultants = mongo.getCollection(Collections.CONSULTANT_PAYOUT_MONTH_ENDS)
                .aggregate(List.of(new Document("$match", match))).into(new ArrayList<>());

        Document prevPayoutTrack = mongo.getCollection(Collections.CONSULTANT_PAYOUT_TRACKS)
                .find(new Document("month", month).append("year", year)).first();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("finalList", consultants);
        result.put("total", consultants.size());
        // Node 554e0d9: which payout period the consultant wallet currently shows, and whether it is this one
        Map<String, Object> visibility = new LinkedHashMap<>(WalletPayoutVisibility.get(mongo));
        String thisPeriod = ((month == null ? "" : month) + " " + (year == null ? "" : year))
                .replaceAll("\\s+", " ").trim().toLowerCase(java.util.Locale.ROOT);
        Object shown = visibility.get("period");
        visibility.put("isThisMonthVisible", Boolean.TRUE.equals(visibility.get("showOnWallet"))
                && shown != null && !String.valueOf(shown).isEmpty()
                && String.valueOf(shown).toLowerCase(java.util.Locale.ROOT).equals(thisPeriod));
        result.put("walletPayoutVisibility", visibility);
        if (prevPayoutTrack == null) {
            result.put("prevPayoutTrack", null);
        } else {
            // FAITHFUL(node-quirk): payout-service.js:558 spreads track.toJSON() then overrides
            // payoutSheet = MEDIA_URL + track.payoutSheet (yields "<MEDIA_URL>undefined" when the field is absent).
            Object sheet = prevPayoutTrack.get("payoutSheet");
            String payoutSheet = constants.mediaUrl + (sheet == null ? "undefined" : String.valueOf(sheet));
            Document track = new Document(prevPayoutTrack);
            track.put("payoutSheet", payoutSheet);
            result.put("prevPayoutTrack", track);
        }
        return result;
    }

    private static int jsInt(String value, int def) {
        if (value == null) return def;
        Matcher m = LEADING_INT.matcher(value.trim());
        if (!m.find()) throw new IllegalArgumentException("NaN");
        return Integer.parseInt(m.group());
    }

    private static double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        if (value == null) return 0.0;
        try { return Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException e) { return Double.NaN; }
    }

}
