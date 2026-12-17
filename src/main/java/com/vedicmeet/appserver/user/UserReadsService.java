package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Faithful port of the clean user-app read methods on the Node UserService
 * (utils/classes/user.js), exposed by modules/user/index.js:
 *   GET /user/guide_me            -> guideMe
 *   GET /user/strings_per_service -> stringsPerService
 *   GET /user/membership          -> getMembershipDetails (preceded by checkUserHaveMembership)
 *   GET /user/coupon              -> coupponPromocodeList
 *
 * All four are read-only (find/findOne/countDocuments/aggregate). Collection names come from
 * AppConstants.Collections; media URLs use AppConstants.mediaUrl (Node AWS_CREDS.MEDIA_URL).
 * The standard {success, code, message, result} envelope and the HTTP-500-on-catch behaviour
 * are reproduced in UserReadsController, matching the Node route wrappers exactly.
 */
@Service
public class UserReadsService {

    private final MongoTemplate mongo;
    private final AppConstants constants;

    public UserReadsService(MongoTemplate mongo, AppConstants constants) {
        this.mongo = mongo;
        this.constants = constants;
    }

    // ------------------------------------------------------------------ guide_me

    /**
     * Port of UserService.guideMe(_input, userObj). _input (req.body) is ignored by Node.
     * Reads today's query waitlist row + the quick_query seed master, then returns
     * { isTodayConsultationTaken, ...questionData }.
     */
    public Map<String, Object> guideMe(Document userObj) {
        // Node: new Date().toISOString().slice(0,10) -> UTC calendar date YYYY-MM-DD.
        String dayKey = LocalDate.now(ZoneOffset.UTC).toString();
        List<String> userProblems = userProblems(userObj);

        // FAITHFUL(node-quirk): waitlist is keyed by the string form of the user id (user_id, not userId).
        String userId = userObj.getObjectId("_id").toHexString();
        Document existing = mongo.getCollection(Collections.WAITLISTS)
                .find(new Document("user_id", userId)
                        .append("session_info.dayKey", dayKey)
                        .append("used_for", "query"))
                .first();

        Document seedData = mongo.getCollection(Collections.SEED_MASTERS)
                .find(new Document("for", "quick_query")).first();
        Document data = (Document) seedData.get("data"); // Node: _seedData.data.* (throws if seed missing)

        Map<String, Object> questionData = getRandomQuestionSet(
                userProblems, guideMeProblems(data), data.get("dailyQueryList"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("isTodayConsultationTaken", existing != null);
        result.putAll(questionData);
        return result;
    }

    // --------------------------------------------------------- strings_per_service

    /**
     * Port of UserService.stringsPerService(_input, userObj). Branches on `service`:
     *   "guide_me"    -> same random question set as guideMe
     *   "quick_query" -> the raw _seedData.data.quick_query payload
     * FAITHFUL(node-quirk): any other value falls through and Node returns `undefined`
     * (the route then omits `result`); here that surfaces as a null result.
     */
    public Object stringsPerService(String service, Document userObj) {
        if ("guide_me".equals(service)) {
            List<String> userProblems = userProblems(userObj);
            Document seedData = mongo.getCollection(Collections.SEED_MASTERS)
                    .find(new Document("for", "quick_query")).first();
            Document data = (Document) seedData.get("data");
            return getRandomQuestionSet(userProblems, guideMeProblems(data), data.get("dailyQueryList"));
        } else if ("quick_query".equals(service)) {
            Document seedData = mongo.getCollection(Collections.SEED_MASTERS)
                    .find(new Document("for", "quick_query")).first();
            Document data = (Document) seedData.get("data");
            return data.get("quick_query");
        }
        return null;
    }

    /**
     * Port of UserService.getRandomQuestionSet(userProblems, allProblems, dailyQueryList).
     * Picks a random problem key available to the user (falling back to "relationship"), then a
     * random question from that problem's problemList. Randomness mirrors the Node implementation.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getRandomQuestionSet(List<String> userProblems, List<Document> allProblems,
                                                    Object dailyQueryList) {
        List<String> availableProblems = new ArrayList<>();
        for (String problem : userProblems) {
            boolean present = allProblems != null && allProblems.stream()
                    .anyMatch(item -> problem != null && problem.equals(item.getString("key")));
            if (present) availableProblems.add(problem);
        }

        // Node: availableProblems[floor(random*len)] || "relationship" (undefined -> "relationship").
        String selectedProblemKey = "relationship";
        if (!availableProblems.isEmpty()) {
            String picked = availableProblems.get((int) Math.floor(Math.random() * availableProblems.size()));
            if (picked != null && !picked.isEmpty()) selectedProblemKey = picked;
        }

        Document selectedProblem = null;
        if (allProblems != null) {
            for (Document item : allProblems) {
                if (selectedProblemKey.equals(item.getString("key"))) {
                    selectedProblem = item;
                    break;
                }
            }
        }

        List<Object> problemList = selectedProblem == null ? null
                : (List<Object>) selectedProblem.get("problemList");
        if (selectedProblem == null || problemList == null || problemList.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("mainQuestion", "");
            empty.put("subQuestions", new ArrayList<>());
            return empty;
        }

        Object shuffledQuestions = problemList.get((int) Math.floor(Math.random() * problemList.size()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mainQuestion", shuffledQuestions);
        out.put("subQuestions", dailyQueryList);
        return out;
    }

    // ----------------------------------------------------------------- membership

    /**
     * Port of the checkUserHaveMembership middleware (utils/middle-wares.js). Read-only: finds the
     * active membership wallet transaction for today (UTC midnight window) and stamps membership
     * fields onto the user document in place. Node clones req.user to JSON first (so ids become
     * strings); here we mutate the loaded Document directly, which is equivalent once the native
     * driver resolves the same id types.
     */
    public Document enrichMembership(Document user) {
        Date today = utcMidnightToday();
        Document query = new Document("userId", user.getObjectId("_id"))
                .append("transactionFor", "membership")
                .append("startDate", new Document("$lte", today))
                .append("endDate", new Document("$gte", today));
        Document membership = mongo.getCollection(Collections.WALLET_TRANSACTIONS)
                .find(query).sort(new Document("createdAt", -1)).first();

        if (membership != null) {
            boolean planTypeTruthy = isTruthy(membership.get("planType"));
            user.put("isMembership", true);
            user.put("planType", planTypeTruthy ? membership.get("planType") : "");
            // FAITHFUL(node-quirk): walletTransactionId is keyed on planType truthiness, not on _id.
            user.put("walletTransactionId", planTypeTruthy ? membership.get("_id") : null);
            user.put("discountPercentage",
                    isTruthy(membership.get("discountPercentage")) ? membership.get("discountPercentage") : null);
            user.put("consultantId",
                    isTruthy(membership.get("consultantId")) ? membership.get("consultantId") : null);
        } else {
            user.put("isMembership", false);
        }
        return user;
    }

    /**
     * Port of UserService.getMembershipDetails(user, query). Expects `user` to already carry the
     * membership fields set by enrichMembership (Node runs checkUserHaveMembership first).
     */
    public Map<String, Object> getMembershipDetails(Document user, String checkFor) {
        Map<String, Object> myMembershipPlan = new LinkedHashMap<>();
        myMembershipPlan.put("isMembership", false);
        myMembershipPlan.put("isFirstFree", false);

        List<Document> membershipPlans = new ArrayList<>();
        mongo.getCollection(Collections.MEMBERSHIP_DISCOUNTS)
                .find(new Document("type", "membership")).into(membershipPlans);

        if (isTruthy(user.get("isMembership"))) {
            Document walletTransaction = mongo.getCollection(Collections.WALLET_TRANSACTIONS)
                    .find(new Document("_id", user.get("walletTransactionId"))).first();
            String remainigDays = calculateDaysBetween(
                    walletTransaction == null ? null : walletTransaction.get("startDate"),
                    walletTransaction == null ? null : walletTransaction.get("endDate"));

            Document userActiveMembership = null;
            for (Document obj : membershipPlans) {
                if (eq(obj.get("planType"), user.get("planType"))) {
                    userActiveMembership = obj;
                    break;
                }
            }

            Object consultantId = user.get("consultantId");
            if (isTruthy(consultantId)) {
                ObjectId oid = consultantId instanceof ObjectId
                        ? (ObjectId) consultantId : new ObjectId(consultantId.toString());
                List<Document> consData = new ArrayList<>();
                mongo.getCollection(Collections.CONSULTANTS).aggregate(List.of(
                        new Document("$match", new Document("_id", oid)),
                        new Document("$project", new Document("name", 1).append("email", 1)
                                .append("profileImage", new Document("$cond", List.of(
                                        new Document("$eq", List.of("$image", "")),
                                        "",
                                        new Document("$concat", List.of(constants.mediaUrl, "$image"))))))
                )).into(consData);
                if (!consData.isEmpty()) {
                    myMembershipPlan.put("consultantDetails", consData.get(0));
                }
            }

            // FAITHFUL(node-quirk): activePlan is set to the (possibly undefined) match; when absent
            // Node's JSON.stringify drops the key, so we only insert it when a plan was found.
            if (userActiveMembership != null) {
                myMembershipPlan.put("activePlan", userActiveMembership);
            }
            myMembershipPlan.put("remainigDays", remainigDays);
            Object membershipDuration = userActiveMembership == null ? null
                    : userActiveMembership.get("membershipDuration");
            myMembershipPlan.put("totalDays",
                    (userActiveMembership != null && isTruthy(membershipDuration))
                            ? toNumber(membershipDuration) * 30 : 30);
            myMembershipPlan.put("isMembership", user.get("isMembership"));
            myMembershipPlan.put("planEndDate",
                    walletTransaction != null ? walletTransaction.get("endDate") : null);
        }

        if ("vastu".equals(checkFor)) {
            long counts = mongo.getCollection(Collections.USER_VASTU_COMPASS_RECORDS)
                    .countDocuments(new Document("userId", user.getObjectId("_id")));
            myMembershipPlan.put("vastuCount", counts);

            Date thirtyDaysAgo = Date.from(Instant.now().minus(30, ChronoUnit.DAYS));
            Document validVastuTransaction = mongo.getCollection(Collections.WALLET_TRANSACTIONS)
                    .find(new Document("userId", user.getObjectId("_id"))
                            .append("transactionFor", "vastu")
                            .append("createdAt", new Document("$gte", thirtyDaysAgo)))
                    .first();
            myMembershipPlan.put("isVastuValidation", validVastuTransaction != null);
            if (counts < 3) {
                myMembershipPlan.put("isFirstFree", true);
            }
        } else if ("meditation".equals(checkFor)) {
            long counts = mongo.getCollection(Collections.MEDIA_RECENTS)
                    .countDocuments(new Document("meditationMediaId", new Document("$exists", true))
                            .append("userId", user.getObjectId("_id")));
            myMembershipPlan.put("isMeditationValidation", false);
            myMembershipPlan.put("meditationCount", counts);
            if (counts < 3) {
                myMembershipPlan.put("isFirstFree", true);
            }
        }

        return myMembershipPlan;
    }

    /**
     * Port of UserService.calculateDaysBetween(startDate, endDate).
     * FAITHFUL(node-quirk): the startDate argument is ignored; `start` is always today at UTC
     * midnight. Returns the day count as a string (Node toFixed(0)).
     */
    public String calculateDaysBetween(Object startDate, Object endDate) {
        long start = utcMidnightToday().getTime();
        long end = ((Date) endDate).getTime();
        double differenceInDays = (double) (end - start) / (1000L * 60 * 60 * 24);
        return String.valueOf(Math.round(differenceInDays));
    }

    // -------------------------------------------------------------------- coupon

    /**
     * Port of UserService.coupponPromocodeList(input, user). Paginated $facet aggregation over the
     * coupons collection; offerIsActive marks whether the caller is in the coupon's consultantId list.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> coupponPromocodeList(int page, int limit, String couponType, Document user) {
        Document params = new Document("couponType", couponType).append("status", true);
        int skipIndex = (page - 1) * limit;

        List<Document> couponList = new ArrayList<>();
        mongo.getCollection(Collections.COUPONS).aggregate(List.of(
                new Document("$match", params),
                new Document("$project", new Document("couponType", 1)
                        .append("title", 1)
                        .append("couponImage", new Document("$cond", List.of(
                                new Document("$eq", List.of("$image", "")),
                                "",
                                new Document("$concat", List.of(constants.mediaUrl, "$image")))))
                        .append("couponDiscount", 1)
                        .append("couponStartDate", 1)
                        .append("couponEndDate", 1)
                        .append("couponCode", 1)
                        .append("userType", 1)
                        .append("offerIsActive", new Document("$cond", new Document("if",
                                new Document("$in", List.of(user.get("_id"), "$consultantId")))
                                .append("then", true).append("else", false)))),
                new Document("$facet", new Document("list", List.of(
                        new Document("$sort", new Document("createdAt", -1)),
                        new Document("$skip", skipIndex),
                        new Document("$limit", limit)))
                        .append("count", List.of(new Document("$count", "total"))))
        )).into(couponList);

        Document facet = couponList.get(0);
        List<Document> list = facet.get("list") == null ? new ArrayList<>()
                : (List<Document>) facet.get("list");
        List<Document> count = facet.get("count") == null ? new ArrayList<>()
                : (List<Document>) facet.get("count");
        Object total = 0;
        if (!count.isEmpty()) {
            total = count.get(0).get("total");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        result.put("price", isTruthy(user.get("price")) ? user.get("price") : 0);
        result.put("adminCommission", 50);
        return result;
    }

    // -------------------------------------------------------------------- helpers

    private List<String> userProblems(Document userObj) {
        // Node: userObj?.details.problems (throws when details is absent).
        Document details = (Document) userObj.get("details");
        List<String> problems = details.getList("problems", String.class);
        return (problems != null && !problems.isEmpty()) ? problems : List.of("relationship");
    }

    @SuppressWarnings("unchecked")
    private List<Document> guideMeProblems(Document seedDataPayload) {
        Object guideMe = seedDataPayload.get("guide_me");
        return guideMe == null ? null : (List<Document>) guideMe;
    }

    private Date utcMidnightToday() {
        return Date.from(LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    // FAITHFUL(node-quirk): JavaScript truthiness (null/""/0/false/NaN are falsy).
    private boolean isTruthy(Object v) {
        if (v == null) return false;
        if (v instanceof String s) return !s.isEmpty();
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.doubleValue() != 0.0 && !Double.isNaN(n.doubleValue());
        return true;
    }

    private boolean eq(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    private long toNumber(Object v) {
        if (v instanceof Number n) return n.longValue();
        return Long.parseLong(v.toString());
    }
}
