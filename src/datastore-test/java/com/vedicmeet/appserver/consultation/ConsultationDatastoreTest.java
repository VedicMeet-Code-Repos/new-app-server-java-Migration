package com.vedicmeet.appserver.consultation;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.ValidationOptions;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.call.*;
import com.vedicmeet.appserver.admin.AdminConsultantProfileStore;
import com.vedicmeet.appserver.admin.AdminPayoutSettlementStore;
import com.vedicmeet.appserver.admin.PayoutWorkbookParser;
import com.vedicmeet.appserver.auth.repository.AuthRepository;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.payment.PaymentConfirmService;
import com.vedicmeet.appserver.payment.PaymentConfirmStore;
import com.vedicmeet.appserver.payment.PaymentConfirmationSnapshot;
import com.vedicmeet.appserver.payment.WalletService;
import com.vedicmeet.appserver.payment.MongoWalletStore;
import com.vedicmeet.appserver.payment.OngoingSessionExtensionService;
import com.vedicmeet.appserver.payment.RechargeCouponRewardService;
import com.vedicmeet.appserver.payment.InternalPaymentOrderReader;
import com.vedicmeet.appserver.payment.RechargeExtensionStore;
import com.vedicmeet.appserver.payment.RechargeClockPlan;
import com.vedicmeet.appserver.payment.RechargeClockRepository;
import com.vedicmeet.appserver.payment.RechargeExtensionWorker;
import com.vedicmeet.appserver.payment.PaymentReceiptStore;
import com.vedicmeet.appserver.payment.PaymentReceiptPlan;
import com.vedicmeet.appserver.payment.PaymentReceiptDelivery;
import com.vedicmeet.appserver.payment.PaymentReceiptWorker;
import com.vedicmeet.appserver.realtime.SocketEventPublisher;
import com.vedicmeet.appserver.session.*;
import com.vedicmeet.appserver.consultant.ConsultantDirectCallStore;
import com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan;
import com.vedicmeet.appserver.consultant.ConsultantStatisticsStore;
import com.vedicmeet.appserver.consultant.ConsultantStoreCouponService;
import com.vedicmeet.appserver.support.ChatServerClient;
import com.vedicmeet.appserver.support.SupportBotTicketStore;
import com.vedicmeet.appserver.support.SupportBotStore;
import com.vedicmeet.appserver.support.SupportBotReadsService;
import com.vedicmeet.appserver.support.SupportBotChecks;
import com.vedicmeet.appserver.telephony.ExotelConsultationStore;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real transactional/Redis tests. Missing Docker is a failure, not a skipped success. */
class ConsultationDatastoreTest {
    private static OwnedMongoTestInstance ownedMongo;
    private static MongoDBContainer mongoContainer;
    private static GenericContainer<?> redisContainer;
    private static MongoClient client;
    private static LettuceConnectionFactory redisFactory;
    private static StringRedisTemplate redis;
    private MongoTemplate mongo;
    private SimpleMongoClientDatabaseFactory factory;

    @BeforeAll
    static void startIsolatedDatastores() {
        if(OwnedMongoTestInstance.requested()){
            try{ownedMongo=OwnedMongoTestInstance.connect();client=ownedMongo.client();return;}
            catch(Exception failure){throw new IllegalStateException("Owned Mongo-only setup failed",failure);}
        }
        mongoContainer = new MongoDBContainer(DockerImageName.parse(System.getProperty("audit.mongo.image", "mongo:8.0")));
        redisContainer = new GenericContainer<>(DockerImageName.parse("redis:7.2-alpine")).withExposedPorts(6379);
        mongoContainer.start();
        redisContainer.start();
        client = MongoClients.create(mongoContainer.getReplicaSetUrl());
        redisFactory = new LettuceConnectionFactory(redisContainer.getHost(), redisContainer.getMappedPort(6379));
        redisFactory.afterPropertiesSet();
        redis = new StringRedisTemplate(redisFactory);
    }

    @AfterAll
    static void stopIsolatedDatastores() {
        if (client != null) client.close();
        if (redisFactory != null) redisFactory.destroy();
        if (redisContainer != null) redisContainer.stop();
        if (mongoContainer != null) mongoContainer.stop();
    }

    @BeforeEach
    void newDatabase() {
        if(ownedMongo!=null)ownedMongo.assertOwned();
        factory = new SimpleMongoClientDatabaseFactory(client, "audit_" + UUID.randomUUID().toString().replace("-", ""));
        mongo = new MongoTemplate(factory);
        // Additive Java-only coordination namespace; this database is owned synthetic audit data.
        mongo.createCollection("java_discount_write_fences");
        for (String name : List.of(Collections.USERS, Collections.CONSULTANTS, Collections.WAITLISTS,
                Collections.WALLET_TRANSACTIONS, Collections.CONSULTANT_SLOTS_BOOKS,Collections.JAVA_BOOKING_CLAIMS,Collections.USER_CONS_RELS,
                Collections.JAVA_INTEGRATION_OUTBOX, Collections.FLAG_LOGS, Collections.CONSULTANT_DAILY_CALLS,
                Collections.JAVA_DIRECT_CALL_CLAIMS, Collections.ECOMMERCE_COUPONS, Collections.JAVA_COUPON_COUNTERS,
                Collections.WALLETS, Collections.CONSULTANT_BOOSTS, Collections.REFERS,
                Collections.JAVA_CONSULTANT_PROFILE_CLAIMS, Collections.JAVA_MEDIA_RECONCILIATION,
                Collections.CONSULTANT_PAYOUTS, Collections.CONSULTANT_PAYOUT_TRACKS, Collections.JAVA_PAYOUT_CLAIMS,
                Collections.JAVA_EXOTEL_SUBMISSIONS, Collections.JAVA_CALL_TIMERS, Collections.JAVA_CALL_TERMINALS,
                Collections.ONLINE_RECORDS,Collections.CONSULTANT_ONLINE_DAILY,Collections.STATS,Collections.NOTIFICATIONS,
                Collections.FIXED_SESSION_WAITLISTS,Collections.CALL_INITIATED,Collections.TRANSACTIONS,
                Collections.CUSTOMER_SUPPORT_QUERIES,Collections.JAVA_SUPPORT_TICKET_CLAIMS,Collections.PAYMENT_WEBHOOKS,Collections.JAVA_RECHARGE_EXTENSIONS,
                Collections.JAVA_PAYMENT_RECEIPTS,Collections.JAVA_PAYMENT_RECEIPT_COUNTERS,Collections.REQUESTS)) mongo.createCollection(name);
        for(String model:List.of("category","product","banner","offer","review","cart","event"))mongo.createCollection(com.vedicmeet.appserver.ecommerce.EcommerceCatalogModels.collection(model));
        mongo.createCollection("ecommerce_orders");
        mongo.createCollection(Collections.ADMINS);
        mongo.createCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS);
        mongo.createCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES);
        for(String name:List.of(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS,
                com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS,
                com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.CLAIMS,
                com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.RECEIPTS))mongo.createCollection(name);
    }

    @AfterEach
    void dropOnlyThisTestsDatabase() {
        if (factory != null) {
            if(ownedMongo!=null)ownedMongo.assertOwned();
            String name = factory.getMongoDatabase().getName();
            assertTrue(name.startsWith("audit_"));
            factory.getMongoDatabase().drop();
        }
    }

    @Test
    void scheduledBookingOutboxFailureRollsBackWalletLedgerSlotAndWaitlist() {
        ObjectId userId = new ObjectId();
        Document user=new Document("_id",userId).append("wallet",100).append("status",true).append("isDeleted",false);ObjectId consultantId=new ObjectId();
        Document consultant=new Document("_id",consultantId).append("status",true).append("isDeleted",false).append("isAdminVerify",true).append("price",new Document("default",10).append("platformShare",60));
        mongo.getCollection(Collections.USERS).insertOne(user);mongo.getCollection(Collections.CONSULTANTS).insertOne(consultant);
        CallIntegrationOutboxService outbox = mock(CallIntegrationOutboxService.class);
        doThrow(new IllegalStateException("injected outbox failure")).when(outbox).enqueue(anyString(), anyString(), any());
        SessionBookingStore store = transactional(new MongoSessionBookingStore(mongo,
                mock(SessionBookingPricingService.class), outbox), SessionBookingStore.class);
        Document waitlist = row(userId, consultantId, "waiting");
        var charge = new SessionBookingStore.ScheduledCharge(50, 15, 20, "2026-11-12",
                new Document("from", "10:00").append("to", "10:15"));
        var authority=com.vedicmeet.appserver.session.BookingCommitAuthority.capture(store.acquire("user:"+userId,java.time.Duration.ofMinutes(2)),store.acquire("consultant:"+consultantId,java.time.Duration.ofMinutes(2)),user,consultant);
        var quote=new SessionBookingPricingService.Quote(10,10,false,null,false,50,600,null,null);
        assertEquals("injected outbox failure",assertThrows(IllegalStateException.class, () -> store.persist(waitlist, quote, charge, true, "User", "Consultant",authority)).getMessage());
        verify(outbox).enqueue(anyString(),anyString(),any());
        assertEquals(100, ((Number) mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(0, mongo.getCollection(Collections.WAITLISTS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.CONSULTANT_SLOTS_BOOKS).countDocuments());
    }

    @Test
    void settlementCommitsWalletLedgerAndOutboxOnceDespiteDuplicateRequest() {
        ObjectId userId = new ObjectId(), consultantId = new ObjectId();
        Document waitlist = seedJavaProgress(userId, consultantId);
        CallCompletionStore store = completionStore();
        Document user = mongo.getCollection(Collections.USERS).find().first();
        Document consultant = mongo.getCollection(Collections.CONSULTANTS).find().first();
        var amounts = new CallCompletionStore.Amounts(20, 8, 12, 0, 0, 0, "NORMAL", 120);
        var policy = new CallCompletionStore.CompletionPolicy(false, false, null);
        assertTrue(store.claimAndApply(waitlist.getObjectId("_id").toHexString(), userId.toHexString(),
                consultantId.toHexString(), "completed", "user", amounts, waitlist, user, consultant, policy).claimed());
        assertFalse(store.claimAndApply(waitlist.getObjectId("_id").toHexString(), userId.toHexString(),
                consultantId.toHexString(), "completed", "user", amounts, waitlist, user, consultant, policy).claimed());
        assertEquals(80, ((Number) mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(12, ((Number) mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        assertEquals(2, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(2, mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_COMPLETION_EFFECTS")));
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_POST_PROCESSING")));
    }

    @Test
    void failedLedgerWriteRollsBackCompletionAndBothWallets() {
        ObjectId userId = new ObjectId(), consultantId = new ObjectId();
        Document waitlist = seedJavaProgress(userId, consultantId);
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).drop();
        factory.getMongoDatabase().createCollection(Collections.WALLET_TRANSACTIONS,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(
                        new Document("$jsonSchema", new Document("required", List.of("injectedRequiredField"))))));
        var amounts = new CallCompletionStore.Amounts(20, 8, 12, 0, 0, 0, "NORMAL", 120);
        var failure=assertThrows(RuntimeException.class, () -> completionStore().claimAndApply(
                waitlist.getObjectId("_id").toHexString(), userId.toHexString(), consultantId.toHexString(),
                "completed", "user", amounts, waitlist,
                new Document("_id", userId).append("wallet", 100),
                new Document("_id", consultantId).append("wallet", 0),
                new CallCompletionStore.CompletionPolicy(false, false, null)));
        assertMongoValidationFailure(failure);
        assertEquals("progress", mongo.getCollection(Collections.WAITLISTS).find().first().getString("status"));
        assertEquals(100, ((Number) mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(0, ((Number) mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        assertEquals(0, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    @Test
    void carrierCompletionRecoversMissedCallWithoutRedisAndCommitsRecordingWalletLedgerAndOutboxOnce() {
        ObjectId userId = new ObjectId(), consultantId = new ObjectId();
        Document waitlist = seedJavaProgress(userId, consultantId);
        String room = waitlist.getObjectId("_id").toHexString();
        Document session = waitlist.get("session_info", Document.class).append("callOwner", "java")
                .append("callModeCourier", "exotel").append("exotelCallSid", "SID-test");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", waitlist.get("_id")),
                new Document("$set", new Document("session_info", session).append("status", "missed")));
        waitlist.put("status", "missed");
        var evidence = new CallCompletionStore.ExotelCompletion("SID-test", 120, "https://recordings.example.test/a");
        var amounts = new CallCompletionStore.Amounts(20, 8, 12, 0, 0, 0, "NORMAL", 120);
        var policy = new CallCompletionStore.CompletionPolicy(false, false, null);
        CallCompletionStore store = completionStore();
        assertTrue(store.claimExotelAndApply(room, userId.toHexString(), consultantId.toHexString(), "ended", "system",
                amounts, waitlist, new Document("wallet", 100), new Document("wallet", 0), policy, evidence).claimed());
        assertFalse(store.claimExotelAndApply(room, userId.toHexString(), consultantId.toHexString(), "ended", "system",
                amounts, waitlist, new Document("wallet", 100), new Document("wallet", 0), policy, evidence).claimed());
        Document complete = mongo.getCollection(Collections.WAITLISTS).find().first();
        assertEquals("completed", complete.getString("status"));
        assertEquals(evidence.recordingUrl(), complete.get("session_info", Document.class).getString("recordingUrl"));
        Document times = complete.get("timeLap", Document.class);
        assertEquals(120_000, times.getDate("endTime").getTime() - times.getDate("startTime").getTime());
        assertEquals(80, ((Number) mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(12, ((Number) mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        assertEquals(2, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(2, mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_COMPLETION_EFFECTS")));
    }

    @Test
    void staleProviderSidOrOwnerCannotWinTheDatabaseClaimEvenIfPreReadWasValid() {
        ObjectId userId = new ObjectId(), consultantId = new ObjectId();
        Document waitlist = seedJavaProgress(userId, consultantId);
        String room = waitlist.getObjectId("_id").toHexString();
        waitlist.get("session_info", Document.class).append("callOwner", "java").append("callModeCourier", "exotel")
                .append("exotelCallSid", "SID-test");
        var evidence = new CallCompletionStore.ExotelCompletion("SID-test", 120, null);
        var amounts = new CallCompletionStore.Amounts(20, 8, 12, 0, 0, 0, "NORMAL", 120);
        var policy = new CallCompletionStore.CompletionPolicy(false, false, null);
        for (Document live : List.of(new Document("callOwner", "node").append("callAttemptId","attempt-A").append("callModeCourier", "exotel").append("exotelCallSid", "SID-test"),
                new Document("callOwner", "java").append("callAttemptId","attempt-A").append("callModeCourier", "exotel").append("exotelCallSid", "different-SID"))) {
            mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", waitlist.get("_id")),
                    new Document("$set", new Document("session_info", live)));
            assertFalse(completionStore().claimExotelAndApply(room, userId.toHexString(), consultantId.toHexString(),
                    "ended", "system", amounts, waitlist, new Document("wallet", 100), new Document("wallet", 0), policy, evidence).claimed());
        }
        assertEquals("progress", mongo.getCollection(Collections.WAITLISTS).find().first().getString("status"));
        assertEquals(100, ((Number) mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(0, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    @Test
    void failedProviderLedgerWriteRollsBackRecordingAndSynthesizedClockAlongWithMoney() {
        ObjectId userId = new ObjectId(), consultantId = new ObjectId();
        Document waitlist = seedJavaProgress(userId, consultantId);
        waitlist.get("session_info", Document.class).append("callOwner", "java").append("callModeCourier", "exotel")
                .append("exotelCallSid", "SID-test");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", waitlist.get("_id")),
                new Document("$set", new Document("session_info", waitlist.get("session_info")).append("status", "missed")));
        waitlist.put("status", "missed");
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).drop();
        factory.getMongoDatabase().createCollection(Collections.WALLET_TRANSACTIONS,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(
                        new Document("$jsonSchema", new Document("required", List.of("injectedRequiredField"))))));
        var amounts = new CallCompletionStore.Amounts(20, 8, 12, 0, 0, 0, "NORMAL", 120);
        var failure=assertThrows(RuntimeException.class, () -> completionStore().claimExotelAndApply(
                waitlist.getObjectId("_id").toHexString(), userId.toHexString(), consultantId.toHexString(), "ended", "system",
                amounts, waitlist, new Document("wallet", 100), new Document("wallet", 0),
                new CallCompletionStore.CompletionPolicy(false, false, null),
                new CallCompletionStore.ExotelCompletion("SID-test", 120, "https://recordings.example.test/a")));
        assertMongoValidationFailure(failure);
        Document original = mongo.getCollection(Collections.WAITLISTS).find().first();
        assertEquals("missed", original.getString("status"));
        assertFalse(original.get("session_info", Document.class).containsKey("recordingUrl"));
        assertNull(original.get("timeLap"));
        assertEquals(100, ((Number) mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(0, ((Number) mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        assertEquals(0, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    @Test
    void oneHundredOpenClaimsHaveOneWinnerAndCannotResurrectCompletedOrStealNodeOwner() throws Exception {
        ObjectId userId = new ObjectId(), consultantId = new ObjectId();
        Document waitlist = row(userId, consultantId, "waiting");
        mongo.getCollection(Collections.WAITLISTS).insertOne(waitlist);
        var store = new MongoRedisCallRuntimeStore(mongo, redis, null, null, null, null, null);
        ExecutorService threads = Executors.newFixedThreadPool(12);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 100; i++) futures.add(threads.submit(() -> { go.await(); return store.claimOpenWaitlist(
                    waitlist.getObjectId("_id").toHexString(), userId.toHexString(), consultantId.toHexString(), "user"); }));
            go.countDown();
            int won = 0;
            for (var future : futures) if (future.get(20, TimeUnit.SECONDS)) won++;
            assertEquals(1, won);
            Document initiated = mongo.getCollection(Collections.WAITLISTS).find().first();
            assertEquals("java", initiated.get("session_info", Document.class).get("callOwner"));
            assertEquals(1, initiated.getList("logs", Document.class).size());
            for (var state : List.of(new Document("status", "completed"), new Document("status", "waiting").append("session_info.callOwner", "node"))) {
                mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id", waitlist.get("_id")), new Document("$set", state));
                assertFalse(store.claimOpenWaitlist(waitlist.getObjectId("_id").toHexString(), userId.toHexString(), consultantId.toHexString(), "user"));
            }
        } finally { threads.shutdownNow(); }
    }

    @Test
    void simultaneousParticipantAcceptsHaveExactlyOneFirstAndOneSecondClaim() throws Exception {
        String room = "audit:" + UUID.randomUUID();
        redis.opsForHash().putAll(room, Map.of("owner", "java", "status", "initiated", "userId", "U", "consultantId", "C"));
        AtomicCallAcceptanceRepository repository = new AtomicCallAcceptanceRepository(redis);
        ExecutorService executor = Executors.newFixedThreadPool(16);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<CallAcceptStore.ClaimType>> results = new ArrayList<>();
            for (int index = 0; index < 100; index++) {
                String actor = index % 2 == 0 ? "U" : "C";
                results.add(executor.submit(() -> {
                    start.await();
                    return repository.claim(room, actor, false, System.currentTimeMillis()).type;
                }));
            }
            start.countDown();
            List<CallAcceptStore.ClaimType> outcomes = new ArrayList<>();
            for (var result : results) outcomes.add(result.get(20, TimeUnit.SECONDS));
            assertEquals(1, outcomes.stream().filter(value -> value == CallAcceptStore.ClaimType.FIRST).count());
            assertEquals(1, outcomes.stream().filter(value -> value == CallAcceptStore.ClaimType.SECOND).count());
            assertEquals("accepted", redis.opsForHash().get(room, "status"));
        } finally {
            executor.shutdownNow();
            redis.delete(room);
        }
    }

    @Test
    void outsiderAndNodeOwnedCallsCannotBeAccepted() {
        String room = "audit:" + UUID.randomUUID();
        try {
            redis.opsForHash().putAll(room, Map.of("owner", "java", "status", "initiated", "userId", "U", "consultantId", "C"));
            var repository = new AtomicCallAcceptanceRepository(redis);
            assertEquals(CallAcceptStore.ClaimType.INVALID_STATE, repository.claim(room, "outsider", false, 1).type);
            assertEquals("initiated", redis.opsForHash().get(room, "status"));
            redis.opsForHash().put(room, "owner", "node");
            assertEquals(CallAcceptStore.ClaimType.INVALID_STATE, repository.claim(room, "U", false, 1).type);
            assertEquals("initiated", redis.opsForHash().get(room, "status"));
        } finally { redis.delete(room); }
    }

    @Test
    void parallelDirectCallReservationsCommitOneAttemptForTheSameUser() throws Exception {
        ConsultantDirectCallStore store = transactional(new ConsultantDirectCallStore(mongo), ConsultantDirectCallStore.class);
        ObjectId consultantId = new ObjectId(), userId = new ObjectId(), waitlistId = new ObjectId();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int index = 0; index < 2; index++) results.add(executor.submit(() -> {
                start.await();
                try { store.reserve(consultantId, userId, waitlistId, "2026-11-12", 5, 1, new Date()); return true; }
                catch (RuntimeException conflictingReservation) { return false; }
            }));
            start.countDown();
            int successes = 0;
            for (var result : results) if (result.get(30, TimeUnit.SECONDS)) successes++;
            assertEquals(1, successes);
            assertEquals(1, mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).countDocuments());
        } finally { executor.shutdownNow(); }
    }

    @Test
    void concurrentStoreCouponIssuanceUsesDistinctUniqueCodes() throws Exception {
        ObjectId consultantId = new ObjectId(), userId = new ObjectId(), waitlistId = new ObjectId();
        mongo.getCollection(Collections.USERS).insertOne(new Document("_id", userId));
        mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id", waitlistId)
                .append("consultant_id", consultantId.toHexString()).append("user_id", userId.toHexString()).append("threadId", "test-thread"));
        mongo.getCollection(Collections.ECOMMERCE_COUPONS).createIndex(new Document("code", 1), new com.mongodb.client.model.IndexOptions().unique(true));
        ConsultantStoreCouponService service = new ConsultantStoreCouponService(mongo, mock(ChatServerClient.class), "UTC");
        Document actor = new Document("_id", consultantId).append("accountName", "Test Consultant");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int index = 0; index < 10; index++) results.add(executor.submit(() ->
                    (String) service.generate(actor, Map.of("waitlistId", waitlistId.toHexString())).get("code")));
            java.util.Set<String> codes = new java.util.HashSet<>();
            for (var result : results) codes.add(result.get(30, TimeUnit.SECONDS));
            assertEquals(10, codes.size());
            assertEquals(10, mongo.getCollection(Collections.ECOMMERCE_COUPONS).countDocuments());
        } finally { executor.shutdownNow(); }
    }

    @Test
    void failedAdminBoostWriteRollsBackAccountWalletReferralAndFence() {
        ObjectId referrer = new ObjectId();
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id", referrer)
                .append("referId", "REFTEST").append("isDeleted", false));
        mongo.getCollection(Collections.CONSULTANT_BOOSTS).drop();
        factory.getMongoDatabase().createCollection(Collections.CONSULTANT_BOOSTS,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(
                        new Document("$jsonSchema", new Document("required", List.of("injectedRequiredField"))))));
        AdminConsultantProfileStore store = profileStore();
        com.mongodb.MongoWriteException failure = assertThrows(com.mongodb.MongoWriteException.class,
                () -> store.create(Map.of("email", "profile@example.com",
                "userName", "SyntheticProfile", "referCode", "REFTEST"), null, new Date()));
        assertEquals(121, failure.getError().getCode(), "Must reach the injected boost validation failure, not stop during preflight");
        assertEquals(1, mongo.getCollection(Collections.CONSULTANTS).countDocuments());
        assertEquals(referrer, mongo.getCollection(Collections.CONSULTANTS).find().first().getObjectId("_id"));
        assertEquals(0, mongo.getCollection(Collections.WALLETS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.REFERS).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.JAVA_CONSULTANT_PROFILE_CLAIMS).countDocuments());
    }

    @Test
    void adminProfileCreateCommitsAccountWalletAndBoostWithLegacyTypes() {
        Document created = profileStore().create(Map.of("email", "profile@example.com", "userName", "SyntheticProfile",
                "mobile", "9000000001", "price", "0"), "Vedic_Meet/general/test.png", new Date());
        assertEquals(1, mongo.getCollection(Collections.CONSULTANTS).countDocuments());
        assertEquals(1, mongo.getCollection(Collections.WALLETS).countDocuments());
        assertEquals(1, mongo.getCollection(Collections.CONSULTANT_BOOSTS).countDocuments());
        Document stored = mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id", created.get("_id"))).first();
        assertEquals("91", stored.get("details", Document.class).getString("phonePrefix"));
        assertEquals("0", stored.get("price", Document.class).get("default"));
        assertEquals(false, stored.getBoolean("isAdminVerify"));
        assertEquals(0, ((Number) stored.get("wallet")).intValue());
        assertFalse(stored.containsKey("createdAt"), "Consultant source schema has no automatic timestamps");
        Document wallet = mongo.getCollection(Collections.WALLETS).find(new Document("consultantId", created.get("_id"))).first();
        assertNotNull(wallet); assertEquals("cons", wallet.getString("userType")); assertEquals("", wallet.getString("coins"));
    }

    @Test
    void adminProfileUpdatePreservesFundsAndUneditedNestedFieldsAndRejectsDuplicates() {
        ObjectId target = new ObjectId(), other = new ObjectId();
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id", target).append("isDeleted", false)
                .append("wallet", 500).append("price", new Document("default", 20).append("platformShare", 60))
                .append("details", new Document("email", "old@example.com").append("state", "SyntheticState")));
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id", other).append("isDeleted", false)
                .append("details", new Document("email", "taken@example.com")));
        AdminConsultantProfileStore store = profileStore();
        Document changed = store.update(Map.of("consultantId", target.toHexString(), "email", "new@example.com", "price", 30), null, null);
        assertEquals(500, ((Number) changed.get("wallet")).intValue());
        assertEquals(60, changed.get("price", Document.class).get("platformShare"));
        assertEquals("SyntheticState", changed.get("details", Document.class).getString("state"));
        assertEquals("new@example.com", changed.get("details", Document.class).getString("email"));
        assertThrows(IllegalArgumentException.class, () -> store.update(Map.of("consultantId", target.toHexString(), "email", "taken@example.com"), null, null));
        Document after = mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id", target)).first();
        assertEquals("new@example.com", after.get("details", Document.class).getString("email"));
        assertEquals(500, ((Number) after.get("wallet")).intValue());
    }

    @Test
    void payoutReplayCommitsExactlyOneLedgerAndOneBalanceChange() {
        ObjectId consultantId = new ObjectId();
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id", consultantId).append("wallet", 100));
        AdminPayoutSettlementStore store = payoutStore();
        store.settle(payoutSheet(consultantId,"Paid"),"test/payout.xlsx",java.time.Instant.parse("2026-11-12T10:20:30Z"),java.time.ZoneOffset.UTC);
        assertEquals(1,store.settle(payoutSheet(consultantId,"Paid"),"test/replay.xlsx",java.time.Instant.parse("2026-11-12T10:20:30Z"),java.time.ZoneOffset.UTC).get("skippedRecords"));
        assertEquals(90,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        assertEquals(1,mongo.getCollection(Collections.CONSULTANT_PAYOUTS).countDocuments());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test
    void payoutLedgerValidationFailureRollsBackWalletClaimPayoutAndTrack() {
        ObjectId consultantId = new ObjectId();
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",consultantId).append("wallet",100));
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).drop();
        factory.getMongoDatabase().createCollection(Collections.WALLET_TRANSACTIONS,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        com.mongodb.MongoWriteException failure=assertThrows(com.mongodb.MongoWriteException.class,()->payoutStore().settle(payoutSheet(consultantId,"Paid"),"test/payout.xlsx",java.time.Instant.now(),java.time.ZoneOffset.UTC));
        assertEquals(121,failure.getError().getCode());
        assertEquals(100,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        for(String collection:List.of(Collections.CONSULTANT_PAYOUTS,Collections.WALLET_TRANSACTIONS,Collections.CONSULTANT_PAYOUT_TRACKS,Collections.JAVA_PAYOUT_CLAIMS))assertEquals(0,mongo.getCollection(collection).countDocuments());
    }

    @Test
    void payoutSnapshotCanBecomePaidWithoutCreatingAnotherPayoutRecord() {
        ObjectId consultantId=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",consultantId).append("wallet",100));
        AdminPayoutSettlementStore store=payoutStore();
        store.settle(payoutSheet(consultantId,"-"),"test/unpaid.xlsx",java.time.Instant.now(),java.time.ZoneOffset.UTC);
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        store.settle(payoutSheet(consultantId,"Paid"),"test/paid.xlsx",java.time.Instant.now(),java.time.ZoneOffset.UTC);
        assertEquals(1,mongo.getCollection(Collections.CONSULTANT_PAYOUTS).countDocuments());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(90,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
    }

    @Test
    void concurrentPayoutImportsCannotBothDebitTheSamePeriod() throws Exception {
        ObjectId consultantId=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",consultantId).append("wallet",100));
        AdminPayoutSettlementStore store=payoutStore();ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch start=new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures=new ArrayList<>();
            for(int i=0;i<2;i++)futures.add(pool.submit(()->{start.await();try{store.settle(payoutSheet(consultantId,"Paid"),"test/paid.xlsx",java.time.Instant.now(),java.time.ZoneOffset.UTC);return true;}catch(RuntimeException conflictingTransaction){return false;}}));
            start.countDown();int successes=0;for(var future:futures)if(future.get(30,TimeUnit.SECONDS))successes++;
            assertTrue(successes>=1);assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals(90,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        } finally {pool.shutdownNow();}
    }
    private PayoutWorkbookParser.SheetData payoutSheet(ObjectId consultantId,String status) {
        return new PayoutWorkbookParser.SheetData(List.of(Map.of("UserId",consultantId.toHexString(),"WithdrawAmount",10,"Status",status,"PayoutDate","12/11/2026","TransactionId","SYNTHETIC-PAYOUT-TX")),"01/11/2026 - 07/11/2026",1);
    }
    private AdminPayoutSettlementStore payoutStore(){return transactional(new AdminPayoutSettlementStore(mongo),AdminPayoutSettlementStore.class);}

    @Test
    void exotelReservationAndSidBindingPersistOnceWithoutProviderNetwork() {
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        var store=transactional(new ExotelConsultationStore(mongo,new CallIntegrationOutboxService(mongo)),ExotelConsultationStore.class);
        assertTrue(store.reserve(room,user.toHexString(),cons.toHexString(),"attempt-A").acquired());
        assertFalse(store.reserve(room,user.toHexString(),cons.toHexString(),"attempt-A").acquired());
        assertEquals(1,mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).countDocuments());
        store.submitted(room,"attempt-A","sid-test");
        var duplicate=store.reserve(room,user.toHexString(),cons.toHexString(),"attempt-A");
        assertFalse(duplicate.acquired());assertEquals("SUBMITTED",duplicate.state());assertEquals("sid-test",duplicate.sid());
        assertEquals("sid-test",mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("exotelCallSid"));
    }

    @Test
    void failedExotelReservationInsertRollsBackTheWaitlistClaim() {
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);
        mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).drop();
        factory.getMongoDatabase().createCollection(Collections.JAVA_EXOTEL_SUBMISSIONS,new CreateCollectionOptions().validationOptions(
                new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        var store=transactional(new ExotelConsultationStore(mongo,new CallIntegrationOutboxService(mongo)),ExotelConsultationStore.class);
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->store.reserve(row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"attempt-A")));
        Document session=mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class);
        assertFalse(session.containsKey("exotelSubmissionState"));assertEquals(0,mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).countDocuments());
    }

    @Test
    void exotelCallbackReceiptIsDurableDeduplicatedAndCannotAttachToAnotherSid() {
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        var store=transactional(new ExotelConsultationStore(mongo,new CallIntegrationOutboxService(mongo)),ExotelConsultationStore.class);
        store.reserve(room,user.toHexString(),cons.toHexString(),"attempt-A");store.submitted(room,"attempt-A","sid-test");
        store.enqueueCallback(room,"attempt-A","sid-test","event-1",new Document("safe",true));
        store.enqueueCallback(room,"attempt-A","sid-test","event-1",new Document("safe",true));
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertThrows(IllegalStateException.class,()->store.enqueueCallback(room,"attempt-A","stale","event-2",new Document()));
        assertThrows(IllegalStateException.class,()->store.enqueueCallback(room,"wrong-attempt","sid-test","event-3",new Document()));
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    @Test
    void exotelRejectionOutboxFailureRollsBackCancellationAndSubmissionOutcome() {
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        CallIntegrationOutboxService failing=mock(CallIntegrationOutboxService.class);
        doThrow(new IllegalStateException("injected outbox failure")).when(failing).enqueue(anyString(),anyString(),any());
        var store=transactional(new ExotelConsultationStore(mongo,failing),ExotelConsultationStore.class);
        store.reserve(room,user.toHexString(),cons.toHexString(),"attempt-A");
        assertThrows(IllegalStateException.class,()->store.submissionFailed(room,"attempt-A",false,null));
        Document current=mongo.getCollection(Collections.WAITLISTS).find().first();assertEquals("initiated",current.get("status"));
        assertEquals("SUBMITTING",current.get("session_info",Document.class).get("exotelSubmissionState"));
        assertEquals("SUBMITTING",mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).find().first().get("state"));
    }

    @Test
    void redisClockRejectsLateArmAndStopAndDoesNotDoubleApplySameExtensionRevision(){
        String key="audit:"+UUID.randomUUID()+":duration",metadata="java:timer-revision:"+key;
        var clock=new RedisTimerClockImpl(redis);
        try{
            assertTrue(clock.setPendingFenced(key,60,1));assertTrue(clock.deleteFenced(key,3));
            assertFalse(clock.setPendingFenced(key,60,2));assertFalse(Boolean.TRUE.equals(redis.hasKey(key)));
            assertTrue(clock.setPendingFenced(key,120,4));assertFalse(clock.deleteFenced(key,3));assertTrue(Boolean.TRUE.equals(redis.hasKey(key)));
            long extended=clock.extendFenced(key,30,5),replayed=clock.extendFenced(key,30,5);
            assertTrue(extended>=148 && extended<=150);assertTrue(replayed<=extended && replayed>=extended-1);
            assertEquals(-1,redis.getExpire(metadata));assertEquals("5",redis.opsForHash().get(metadata,"revision"));
        }finally{redis.delete(List.of(key,metadata));}
    }

    @Test
    void acceptanceReturnsAtomicEvidenceAndOldRollbackCannotUndoNewAttempt(){
        String room="audit:"+UUID.randomUUID();var acceptance=new AtomicCallAcceptanceRepository(redis);
        try{
            redis.opsForHash().putAll(room,Map.of("owner","java","status","initiated","userId","U","consultantId","C","attemptId","A"));
            var first=acceptance.claim(room,"U",false,1000);assertEquals(CallAcceptStore.ClaimType.FIRST,first.type);
            var second=acceptance.claim(room,"C",false,2000);assertEquals(CallAcceptStore.ClaimType.SECOND,second.type);
            assertEquals("accepted",second.callData.get("status"));assertEquals("A",second.callData.get("attemptId"));assertEquals("2000",second.callData.get("startTime"));
            redis.opsForHash().putAll(room,Map.of("attemptId","B","startTime","3000"));
            acceptance.rollbackSecondAcceptance(room,"C",second.callData);assertEquals("accepted",redis.opsForHash().get(room,"status"));
            assertFalse(acceptance.restoreProgress(room,"U","C","C","A",new Date(2000)));
        }finally{redis.delete(List.of(room,"lock:consultant-call:C"));}
    }

    @Test
    void acceptanceOutboxInsertionFailureRollsBackProgressAndItsStartCheckpoint(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).drop();
        factory.getMongoDatabase().createCollection(Collections.JAVA_INTEGRATION_OUTBOX,new CreateCollectionOptions().validationOptions(
                new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        var runtime=transactional(new MongoRedisCallRuntimeStore(mongo,redis,new AtomicCallAcceptanceRepository(redis),mock(JavaCallTimerService.class),
                mock(SocketEventPublisher.class),mock(PushNotificationService.class),null),MongoRedisCallRuntimeStore.class);
        Map<String,String> evidence=Map.of("owner","java","status","accepted","userId",user.toHexString(),"consultantId",cons.toHexString(),
                "attemptId","attempt-A","secondAcceptedBy",cons.toHexString(),"startTime",String.valueOf(System.currentTimeMillis()));
        assertThrows(RuntimeException.class,()->runtime.progressWaitlist(room,evidence,cons.toHexString()));
        Document current=mongo.getCollection(Collections.WAITLISTS).find().first();assertEquals("initiated",current.get("status"));
        assertFalse(current.get("session_info",Document.class).containsKey("acceptanceAttemptId"));
        assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    @Test
    void acceptanceCommitsExactlyOneOriginalStartAndRecoveryJob(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();Date start=new Date(System.currentTimeMillis()-10_000);
        var runtime=transactional(new MongoRedisCallRuntimeStore(mongo,redis,new AtomicCallAcceptanceRepository(redis),mock(JavaCallTimerService.class),
                mock(SocketEventPublisher.class),mock(PushNotificationService.class),null),MongoRedisCallRuntimeStore.class);
        Map<String,String> evidence=Map.of("owner","java","status","accepted","userId",user.toHexString(),"consultantId",cons.toHexString(),
                "attemptId","attempt-A","secondAcceptedBy",cons.toHexString(),"startTime",String.valueOf(start.getTime()));
        long before=System.currentTimeMillis();assertNotNull(runtime.progressWaitlist(room,evidence,cons.toHexString()));assertNull(runtime.progressWaitlist(room,evidence,cons.toHexString()));
        Document current=mongo.getCollection(Collections.WAITLISTS).find().first();assertEquals("progress",current.get("status"));
        Date billingStart=current.get("timeLap",Document.class).getDate("startTime");assertTrue(billingStart.getTime()>=before);
        assertEquals(start,current.get("session_info",Document.class).get("acceptanceClaimedAt"));assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        Document job=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find().first();assertEquals("CALL_ACCEPT_RECOVERY",job.get("type"));
        assertEquals(billingStart,job.get("payload",Document.class).get("startTime"));
        assertEquals(CallAcceptanceEvidence.POLICY,job.get("payload",Document.class).get("policy"));
        assertEquals(job.get("_id"),current.get("session_info",Document.class).get("acceptanceRecoveryId"));
        assertEquals(CallAcceptanceEvidence.POLICY,current.get("session_info",Document.class).get("acceptanceRecoveryPolicy"));
    }

    @Test void completionCleanupRetiresOnlyItsOriginalAttemptEvenAfterHashDeletion(){
        String room="audit:"+UUID.randomUUID(),cons="C"+UUID.randomUUID(),lock="lock:consultant-call:"+cons;
        String retired=CallAcceptanceEvidence.retirementKey(room,"A");Date start=new Date(1000);
        var acceptance=new AtomicCallAcceptanceRepository(redis);
        try{
            assertTrue(acceptance.restoreProgress(room,"U",cons,cons,"A",start));
            new CallCompletionRuntimeRepository(redis).clean(new CallCompletionEvidence(room,"U",cons,"A",start,new Date(2000),null));
            assertFalse(Boolean.TRUE.equals(redis.hasKey(room)));assertEquals(-1L,redis.getExpire(retired));
            assertFalse(acceptance.restoreProgress(room,"U",cons,cons,"A",start));
            assertFalse(Boolean.TRUE.equals(redis.hasKey(room)));assertFalse(Boolean.TRUE.equals(redis.hasKey(lock)));
            assertTrue(acceptance.restoreProgress(room,"U",cons,cons,"B",start));
            assertEquals("B",redis.opsForHash().get(room,"attemptId"));
        }finally{redis.delete(List.of(room,lock,retired,CallAcceptanceEvidence.retirementKey(room,"B")));}
    }

    @Test void scheduledTerminalFinalizationAndHashDeletionCannotBeUndoneByAcceptanceRepair(){
        String room="audit:"+UUID.randomUUID(),cons="C"+UUID.randomUUID(),lock="lock:consultant-call:"+cons;
        String retired=CallAcceptanceEvidence.retirementKey(room,"A");var acceptance=new AtomicCallAcceptanceRepository(redis);
        var terminal=new AtomicCallTerminalRepository(redis);
        try{
            assertTrue(acceptance.restoreProgress(room,"U",cons,cons,"A",new Date(1000)));
            assertEquals("RESERVED",terminal.reserve("I",room,"A","U",cons,CallTerminalPolicy.Kind.SESSION_END,false,false).result());
            assertFalse(acceptance.restoreProgress(room,"U",cons,cons,"A",new Date(1000)));
            assertTrue(terminal.finish("I",room,"A",cons,"completed"));
            assertTrue(terminal.deleteSettledSession("I",room,"A"));
            assertFalse(acceptance.restoreProgress(room,"U",cons,cons,"A",new Date(1000)));
            assertEquals("1",redis.opsForValue().get(retired));assertFalse(Boolean.TRUE.equals(redis.hasKey(room)));
        }finally{redis.delete(List.of(room,lock,retired));}
    }

    @Test void alreadyMissingRuntimeStillRecordsRetirementBeforeSuccessfulCleanup(){
        String room="audit:"+UUID.randomUUID(),other=room+":scheduled",cons="C"+UUID.randomUUID();
        String first=CallAcceptanceEvidence.retirementKey(room,"A"),second=CallAcceptanceEvidence.retirementKey(other,"A");
        try{
            new CallCompletionRuntimeRepository(redis).clean(new CallCompletionEvidence(room,"U",cons,"A",new Date(1),new Date(2),null));
            assertTrue(new AtomicCallTerminalRepository(redis).deleteSettledSession("I",other,"A"));
            var acceptance=new AtomicCallAcceptanceRepository(redis);
            assertFalse(acceptance.restoreProgress(room,"U",cons,cons,"A",new Date(1)));
            assertFalse(acceptance.restoreProgress(other,"U",cons,cons,"A",new Date(1)));
        }finally{redis.delete(List.of(room,other,first,second,"lock:consultant-call:"+cons));}
    }

    @Test void wrongCompletionProofCannotDeleteOrRetireAReplacementAttempt(){
        String room="audit:"+UUID.randomUUID(),cons="C"+UUID.randomUUID(),retired=CallAcceptanceEvidence.retirementKey(room,"A");
        try{
            var acceptance=new AtomicCallAcceptanceRepository(redis);
            assertTrue(acceptance.restoreProgress(room,"U",cons,cons,"B",new Date(1)));
            assertThrows(IllegalStateException.class,()->new CallCompletionRuntimeRepository(redis)
                    .clean(new CallCompletionEvidence(room,"U",cons,"A",new Date(1),new Date(2),null)));
            assertEquals("B",redis.opsForHash().get(room,"attemptId"));assertFalse(Boolean.TRUE.equals(redis.hasKey(retired)));
        }finally{redis.delete(List.of(room,retired,"lock:consultant-call:"+cons));}
    }

    @Test void cleanupAndPausedAcceptanceRepairSerializeWithoutResurrectingTheClosedHash() throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try{for(int i=0;i<10;i++){
            String room="audit:"+UUID.randomUUID(),cons="C"+UUID.randomUUID(),retired=CallAcceptanceEvidence.retirementKey(room,"A");
            var acceptance=new AtomicCallAcceptanceRepository(redis);var cleanup=new CallCompletionRuntimeRepository(redis);
            var proof=new CallCompletionEvidence(room,"U",cons,"A",new Date(1),new Date(2),null);var start=new CyclicBarrier(2);
            try{
                assertTrue(acceptance.restoreProgress(room,"U",cons,cons,"A",new Date(1)));
                Future<?> one=pool.submit(()->{try{start.await(10,TimeUnit.SECONDS);cleanup.clean(proof);}catch(Exception e){throw new CompletionException(e);}});
                Future<?> two=pool.submit(()->{try{start.await(10,TimeUnit.SECONDS);acceptance.restoreProgress(room,"U",cons,cons,"A",new Date(1));}catch(Exception e){throw new CompletionException(e);}});
                one.get(15,TimeUnit.SECONDS);two.get(15,TimeUnit.SECONDS);
                assertFalse(Boolean.TRUE.equals(redis.hasKey(room)));assertEquals("1",redis.opsForValue().get(retired));
            }finally{redis.delete(List.of(room,retired,"lock:consultant-call:"+cons));}
        }}finally{pool.shutdownNow();}
    }

    @Test
    void expiredTimerWithOldWorkerTokenCannotDebitWallet(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        row.get("session_info",Document.class).append("callOwner","java").append("callAttemptId","A");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("session_info",row.get("session_info"))));
        var timer=timer(room,user,cons,"old-token");
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(new Document("_id",timer.id()).append("owner","java").append("status","RUNNING")
                .append("generation","G").append("claimToken","new-token").append("attemptId","A").append("dueAt",new Date(System.currentTimeMillis()-1000)));
        var result=completionStore().claimTimerAndApply(room,user.toHexString(),cons.toHexString(),"completed","system",
                new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120),row,new Document("wallet",100),new Document("wallet",0),
                new CallCompletionStore.CompletionPolicy(false,false,null),timer);
        assertFalse(result.claimed());assertEquals("STALE_TIMER",result.rejection());
        assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals("progress",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test
    void timerExecutionWriteRollsBackTogetherWithMoneyWhenLedgerFails(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        row.get("session_info",Document.class).append("callOwner","java").append("callAttemptId","A");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("session_info",row.get("session_info"))));
        var timer=timer(room,user,cons,"T");mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(new Document("_id",timer.id())
                .append("owner","java").append("status","RUNNING").append("generation","G").append("claimToken","T").append("attemptId","A")
                .append("dueAt",new Date(System.currentTimeMillis()-1000)));
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).drop();factory.getMongoDatabase().createCollection(Collections.WALLET_TRANSACTIONS,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        assertThrows(RuntimeException.class,()->completionStore().claimTimerAndApply(room,user.toHexString(),cons.toHexString(),"completed","system",
                new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120),row,new Document("wallet",100),new Document("wallet",0),
                new CallCompletionStore.CompletionPolicy(false,false,null),timer));
        assertFalse(mongo.getCollection(Collections.JAVA_CALL_TIMERS).find().first().containsKey("executionVersion"));
        assertEquals("progress",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
        assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
    }

    @Test
    void staleAcknowledgementCannotCompleteRescheduledTimerOrClearItsRedisClock(){
        ObjectId user=new ObjectId(),cons=new ObjectId();String room="audit:"+UUID.randomUUID(),key=room+":duration",meta="java:timer-revision:"+key;
        var clock=new RedisTimerClockImpl(redis);var timers=new JavaCallTimerService(mongo,new TimerWriteService(clock));var old=timer(room,user,cons,"old-token");
        try{
            mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(new Document("_id",old.id()).append("owner","java").append("status","RUNNING")
                    .append("generation","new-generation").append("claimToken","new-token").append("revision",2L));
            assertTrue(clock.setPendingFenced(key,120,2));timers.markCompleted(old);timers.retryOrFail(old,new IllegalStateException("late failure"),5);
            assertEquals("RUNNING",mongo.getCollection(Collections.JAVA_CALL_TIMERS).find().first().get("status"));assertTrue(Boolean.TRUE.equals(redis.hasKey(key)));
        }finally{redis.delete(List.of(key,meta));}
    }

    private JavaCallTimerService.ClaimedTimer timer(String room,ObjectId user,ObjectId consultant,String token){
        return new JavaCallTimerService.ClaimedTimer("CALL_TIMEOUT:"+room,JavaCallTimerService.Type.CALL_TIMEOUT,room,user.toHexString(),consultant.toHexString(),
                "call",1,"G",token,"A",new Date(System.currentTimeMillis()-1000));
    }

    @Test
    void terminalIntentAndRequiredProcessingJobArePersistedTogether(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);var request=terminalRequest(row,user,cons,true);
        var store=terminalStore();assertNotNull(store.prepare(request));assertNotNull(store.prepare(request));
        assertEquals(1,mongo.getCollection(Collections.JAVA_CALL_TERMINALS).countDocuments());
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
        assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
    }

    @Test
    void failedRequiredIntentOutboxInsertRollsBackTheIntent(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);var request=terminalRequest(row,user,cons,true);
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).drop();factory.getMongoDatabase().createCollection(Collections.JAVA_INTEGRATION_OUTBOX,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        var failure=assertThrows(RuntimeException.class,()->terminalStore().prepare(request));
        assertMongoValidationFailure(failure);
        assertEquals(0,mongo.getCollection(Collections.JAVA_CALL_TERMINALS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
    }

    @Test
    void duplicateScheduledUserCancellationRefundsOneTimeWithBsonObjectIdLedger(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("session_info.price",10).append("session_info.sessionMeta",new Document("sessionTimeInMinutes",15))));
        var request=terminalRequest(row,user,cons,true);var store=terminalStore();Document intent=store.prepare(request);String intentId=intent.getString("_id");
        var redisStore=new AtomicCallTerminalRepository(redis);seedTerminalHash(room,user,cons,"initiated");
        try{
            var held=redisStore.reserve(intentId,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            assertEquals("RESERVED",held.result());assertEquals("COMMITTED",store.commit(intentId,held.call()).get("state"));
            assertEquals("COMMITTED",store.commit(intentId,held.call()).get("state"));
            assertEquals(250,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            Document ledger=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find().first();assertInstanceOf(ObjectId.class,ledger.get("_id"));
            assertEquals(150,((Number)ledger.get("coins")).doubleValue());assertEquals("refund",ledger.get("transactionFor"));
            Document current=mongo.getCollection(Collections.WAITLISTS).find().first();assertEquals("canceled",current.get("status"));
            assertEquals(true,current.get("session_info",Document.class).get("terminalEffectsPending"));
            assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_TERMINAL_EFFECTS")));
        }finally{redis.delete(room);}
    }

    @Test
    void duplicateConsultantCancellationFlagsExactlyOnce(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        var request=terminalRequest(row,user,cons,false);var store=terminalStore();Document intent=store.prepare(request);String intentId=intent.getString("_id");
        seedTerminalHash(room,user,cons,"initiated");try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intentId,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            store.commit(intentId,held.call());store.commit(intentId,held.call());
            assertEquals(1,mongo.getCollection(Collections.FLAG_LOGS).countDocuments());
            assertEquals(1,mongo.getCollection(Collections.CONSULTANTS).find().first().get("limit",Document.class).get("flags",Document.class).get("current"));
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        }finally{redis.delete(room);}
    }

    @Test
    void runtimeCancellationFacadeAndCoordinatorCommitOneScheduledRefundAcrossRetries(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("session_info.price",10).append("session_info.sessionMeta",new Document("sessionTimeInMinutes",15))));
        var store=terminalStore();var clock=new JavaCallTimerService(mongo,new TimerWriteService(new RedisTimerClockImpl(redis)));
        var entry=new CallTerminalEntryService(store,new CallTerminalCoordinator(store,new AtomicCallTerminalRepository(redis)),clock);var cancel=new CallCancelService(entry);
        seedTerminalHash(room,user,cons,"initiated");try{
            assertEquals(CallCancelService.CancelOutcome.CANCELLED,cancel.cancelCall(room,user.toHexString(),null));
            assertEquals(CallCancelService.CancelOutcome.CANCELLED,cancel.cancelCall(room,user.toHexString(),null));
            assertEquals(CallCancelService.CancelOutcome.NO_DATA,cancel.cancelPendingAttempt(room,user.toHexString(),null,"old-attempt"));
            assertEquals(250,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(Collections.JAVA_CALL_TERMINALS).countDocuments());
            assertEquals("canceled",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_TERMINAL_EFFECTS")));
        }finally{redis.delete(room);}
    }

    @Test
    void realMissedTimerWorkerReachesTheAtomicTerminalAndCannotFlagTwice(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString(),key="timer:"+room;
        Date due=new Date(System.currentTimeMillis()-1000);
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(new Document("_id","CALL_MISSED:"+room).append("type","CALL_MISSED").append("owner","java").append("roomId",room)
                .append("userId",user.toHexString()).append("consultantId",cons.toHexString()).append("attemptId","attempt-A").append("generation","generation-A")
                .append("status","PENDING").append("callType","call").append("attempts",0).append("revision",1L).append("dueAt",due));
        var timers=new JavaCallTimerService(mongo,new TimerWriteService(new RedisTimerClockImpl(redis)));var store=terminalStore();
        var entry=new CallTerminalEntryService(store,new CallTerminalCoordinator(store,new AtomicCallTerminalRepository(redis)),timers);
        var worker=new JavaCallTimerWorker(timers,new CallMissedService(entry),mock(CallCompletionService.class),mock(CallContinuationService.class));
        seedTerminalHash(room,user,cons,"partially_accepted");redis.opsForHash().put(room,"firstAcceptedBy",user.toHexString());
        try{
            worker.poll();worker.poll();assertEquals("missed",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(1,mongo.getCollection(Collections.FLAG_LOGS).countDocuments());assertEquals(1,mongo.getCollection(Collections.JAVA_CALL_TERMINALS).countDocuments());
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals("COMPLETED",mongo.getCollection(Collections.JAVA_CALL_TIMERS).find().first().get("status"));
            assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_TERMINAL_EFFECTS")));
        }finally{redis.delete(List.of(room,key,"java:timer-revision:"+key));}
    }

    @Test
    void failedPendingRecordInsertRollsBackItsWaitlistWriteFence(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.CALL_INITIATED).drop();factory.getMongoDatabase().createCollection(Collections.CALL_INITIATED,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        var runtime=transactional(new MongoRedisCallRuntimeStore(mongo,redis,null,null,null,null,null),CallOpenStore.class);
        var failure=assertThrows(RuntimeException.class,()->runtime.createCallInitated(user.toHexString(),cons.toHexString(),Map.of("sessionId",room),Map.of("sessionId",room),"attempt-A"));
        boolean validationFailed=false;for(Throwable cause=failure;cause!=null;cause=cause.getCause())
            if(cause instanceof com.mongodb.MongoException driverFailure && driverFailure.getCode()==121)validationFailed=true;
        assertTrue(validationFailed,"Must reach the injected collection validator, not pass because the ownership fence was lost");
        assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());
        Document current=mongo.getCollection(Collections.WAITLISTS).find().first();assertEquals("initiated",current.get("status"));
        assertNull(current.get("session_info",Document.class).get("initiationWriteRevision"));
    }

    @Test
    void carrierCannotIgnoreOrReverseAnAlreadyCommittedScheduledCancellationRefund(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("session_info.price",10).append("session_info.sessionMeta",new Document("sessionTimeInMinutes",15))
                .append("session_info.exotelCallSid","SID-test").append("session_info.exotelSubmissionAttempt","attempt-A")));
        var terminal=terminalStore();String intent=terminal.prepare(terminalRequest(row,user,cons,true)).getString("_id");seedTerminalHash(room,user,cons,"initiated");
        try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            terminal.commit(intent,held.call());
            // Fixture only: simulate finished transport. This does not claim delivery was tested.
            mongo.getCollection(Collections.JAVA_CALL_TERMINALS).updateOne(new Document("_id",intent),new Document("$set",new Document("effectsCompleted",true)));
            mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("session_info.terminalEffectsPending",false)));
            Document current=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
            var result=completionStore().claimExotelAndApply(room,user.toHexString(),cons.toHexString(),"ended","system",
                    new CallCompletionStore.Amounts(150,60,90,0,0,0,"SESSION",120),current,new Document("wallet",250),new Document(),
                    new CallCompletionStore.CompletionPolicy(false,false,null),new CallCompletionStore.ExotelCompletion("SID-test",120,null,"attempt-A"));
            assertFalse(result.claimed());assertEquals("REFUND_REVIEW_REQUIRED",result.rejection());
            assertEquals(250,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
            assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals("canceled",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_POST_PROCESSING")));
        }finally{redis.delete(room);}
    }

    @Test
    void staleCarrierSnapshotCannotCrossARefundCommittedAfterItsPreRead(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("session_info.price",10).append("session_info.sessionMeta",new Document("sessionTimeInMinutes",15))
                .append("session_info.exotelCallSid","SID-test").append("session_info.exotelSubmissionAttempt","attempt-A")));
        Document before=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
        var terminal=terminalStore();String intent=terminal.prepare(terminalRequest(row,user,cons,true)).getString("_id");seedTerminalHash(room,user,cons,"initiated");
        try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            terminal.commit(intent,held.call());
            var result=completionStore().claimExotelAndApply(room,user.toHexString(),cons.toHexString(),"ended","system",
                    new CallCompletionStore.Amounts(150,60,90,0,0,0,"SESSION",120),before,new Document("wallet",100),new Document(),
                    new CallCompletionStore.CompletionPolicy(false,false,null),new CallCompletionStore.ExotelCompletion("SID-test",120,null,"attempt-A"));
            assertFalse(result.claimed());assertEquals(250,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals("canceled",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_POST_PROCESSING")));
        }finally{redis.delete(room);}
    }

    @Test
    void sameAttemptCarrierHealingWithZeroPriorRefundRetainsAValidSettlementPath(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        String intent=MongoCallTerminalStore.intentId(new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,room,
                user.toHexString(),cons.toHexString(),"attempt-A",user.toHexString(),cons.toHexString(),"call",false,null,null));
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("status","missed")
                .append("session_info.firstMissedAt",new Date()).append("session_info.terminalIntentId",intent).append("session_info.terminalEffectsPending",false)
                .append("session_info.exotelCallSid","SID-test").append("session_info.exotelSubmissionAttempt","attempt-A")));
        // A prior completed, zero-refund terminal receipt, not a simulated provider delivery.
        mongo.getCollection(Collections.JAVA_CALL_TERMINALS).insertOne(new Document("_id",intent).append("owner","java").append("state","COMMITTED")
                .append("kind","MISS").append("roomId",room).append("userId",user.toHexString()).append("consultantId",cons.toHexString())
                .append("attemptId","attempt-A").append("effectsCompleted",true).append("result",new Document("status","missed").append("refund",0.0)));
        var provider=transactional(new ExotelConsultationStore(mongo,new CallIntegrationOutboxService(mongo)),ExotelConsultationStore.class);
        assertTrue(provider.healMissed(room,"attempt-A","SID-test",user.toHexString(),cons.toHexString()));
        Document healed=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
        assertEquals("attempt-A",healed.get("session_info",Document.class).get("exotelHealAttemptId"));
        assertTrue(completionStore().claimExotelAndApply(room,user.toHexString(),cons.toHexString(),"ended","system",
                new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120),healed,new Document("wallet",100),new Document(),
                new CallCompletionStore.CompletionPolicy(false,false,null),new CallCompletionStore.ExotelCompletion("SID-test",120,null,"attempt-A")).claimed());
        assertEquals("completed",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
        assertEquals(80,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(12,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
        assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test
    void refundLedgerFailureRollsBackStateIntentAndWalletWhileKeepingDurableRetryWork(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("session_info.price",10).append("session_info.sessionMeta",new Document("sessionTimeInMinutes",15))));
        var request=terminalRequest(row,user,cons,true);var store=terminalStore();String intent=store.prepare(request).getString("_id");
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).drop();factory.getMongoDatabase().createCollection(Collections.WALLET_TRANSACTIONS,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));
        seedTerminalHash(room,user,cons,"initiated");try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            assertThrows(RuntimeException.class,()->store.commit(intent,held.call()));
            assertEquals("PENDING",store.find(intent).get("state"));assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_TERMINAL_EFFECTS")));
            assertEquals("RESERVED",redis.opsForHash().get(room,"terminalState"));
        }finally{redis.delete(room);}
    }

    @Test
    void requiredTerminalDeliveryInsertFailureRollsBackRefundAndStatus(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("session_info.price",10).append("session_info.sessionMeta",new Document("sessionTimeInMinutes",15))));
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).drop();factory.getMongoDatabase().createCollection(Collections.JAVA_INTEGRATION_OUTBOX,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("type",new Document("$ne","CALL_TERMINAL_EFFECTS")))));
        var store=terminalStore();String intent=store.prepare(terminalRequest(row,user,cons,true)).getString("_id");seedTerminalHash(room,user,cons,"initiated");
        try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            assertThrows(RuntimeException.class,()->store.commit(intent,held.call()));
            assertEquals("PENDING",store.find(intent).get("state"));assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        }finally{redis.delete(room);}
    }

    @Test
    void acceptedCallCannotBeReservedAsMissedAndTerminalReservationBlocksAcceptAndRollback(){
        String room="audit:"+UUID.randomUUID();var terminal=new AtomicCallTerminalRepository(redis);var acceptance=new AtomicCallAcceptanceRepository(redis);
        try{
            redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status","accepted","startTime","2000","secondAcceptedBy","C"));
            assertEquals("INVALID",terminal.reserve("I",room,"A","U","C",CallTerminalPolicy.Kind.MISS,false,false).result());
            assertEquals("INVALID",terminal.reserve("provider",room,"A","U","C",CallTerminalPolicy.Kind.CANCEL,true,false).result());
            var held=terminal.reserve("cancel",room,"A","U","C",CallTerminalPolicy.Kind.CANCEL,false,false);assertEquals("RESERVED",held.result());
            var runtime=new MongoRedisCallRuntimeStore(mongo,redis,acceptance,mock(JavaCallTimerService.class),mock(SocketEventPublisher.class),mock(PushNotificationService.class),null);
            assertThrows(IllegalStateException.class,()->runtime.setStatus(room,"partially_accepted"));
            assertEquals(CallAcceptStore.ClaimType.INVALID_STATE,acceptance.claim(room,"U",false,3000).type);
            acceptance.rollbackSecondAcceptance(room,"C",held.call());assertEquals("accepted",redis.opsForHash().get(room,"status"));
            assertFalse(acceptance.restoreProgress(room,"U","C","C","A",new Date(2000)));
            assertTrue(terminal.finish("cancel",room,"A","C","cancelled"));assertEquals("cancelled",redis.opsForHash().get(room,"status"));
        }finally{redis.delete(List.of(room,"lock:consultant-call:C"));}
    }

    @Test
    void terminalReplayCannotUndoCarrierHealingOrClearReplacementLease(){
        String room="audit:"+UUID.randomUUID(),lock="lock:consultant-call:C";var terminal=new AtomicCallTerminalRepository(redis);
        try{
            redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status","initiated"));
            assertEquals("RESERVED",terminal.reserve("I",room,"A","U","C",CallTerminalPolicy.Kind.MISS,false,false).result());
            assertTrue(terminal.finish("I",room,"A","C","missed"));
            redis.opsForHash().put(room,"status","partially_accepted");redis.opsForValue().set(lock,room);
            assertFalse(terminal.finish("I",room,"A","C","missed"));assertEquals("partially_accepted",redis.opsForHash().get(room,"status"));assertEquals(room,redis.opsForValue().get(lock));
            redis.opsForHash().put(room,"attemptId","B");terminal.release("I",room,"A","cancelled");
            assertEquals("partially_accepted",redis.opsForHash().get(room,"status"));assertEquals("B",redis.opsForHash().get(room,"attemptId"));
        }finally{redis.delete(List.of(room,lock));}
    }

    private MongoCallTerminalStore terminalStore(){
        var outbox=new CallIntegrationOutboxService(mongo);
        var completion=new CallCompletionService(completionStore(),new CallTimeoutSettlementService());
        return transactional(new MongoCallTerminalStore(mongo,outbox,new CallTerminalAvailabilityStore(mongo),new CallTerminalNotificationStore(mongo,outbox),completion),MongoCallTerminalStore.class);
    }
    private Document seedScheduledProgress(ObjectId user,ObjectId cons){
        Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        Document info=row.get("session_info",Document.class).append("price",10).append("basePrice",20).append("mode","chat")
                .append("sessionMeta",new Document("sessionTimeInMinutes",15)).append("exotelCallSid","SID-test");
        Document time=new Document("startTime",new Date(System.currentTimeMillis()-120_000));
        row.append("used_for","session").append("status","progress").append("timeLap",time);
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for","session")
                .append("status","progress").append("session_info",info).append("timeLap",time)));
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",cons),new Document("$set",new Document("price",new Document("default",20).append("platformShare",60))
                .append("sessionsStatus",new Document("isChatLive",true))));
        mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).insertOne(new Document("_id",new ObjectId()).append("waitlist_id",row.get("_id")).append("status","accepted"));
        seedTerminalHash(room,user,cons,"partially_accepted");redis.opsForHash().put(room,"firstAcceptedBy",user.toHexString());return row;
    }
    private MongoCallTerminalStore.Request scheduledTerminalRequest(Document row,ObjectId user,ObjectId cons){return new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,
            row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"attempt-A",user.toHexString(),cons.toHexString(),"session",false,null,null);}
    private Map<String,String> scheduledReservation(String intent,Document row,ObjectId user,ObjectId cons){return new AtomicCallTerminalRepository(redis).reserve(intent,
            row.getObjectId("_id").toHexString(),"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.MISS,false,false).call();}
    private void seedRejoinDuration(Document row,ObjectId user,ObjectId cons){
        String room=row.getObjectId("_id").toHexString();redis.opsForHash().put(room,"status","accepted");redis.opsForHash().put(room,"startTime","original-start");
        redis.opsForValue().set(room+":duration","pending",java.time.Duration.ofSeconds(120));redis.opsForHash().putAll("java:timer-revision:"+room+":duration",Map.of("revision","1","action","ARM"));
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(new Document("_id","CALL_TIMEOUT:"+room).append("owner","java").append("attemptId","attempt-A")
                .append("type","CALL_TIMEOUT").append("roomId",room).append("userId",user.toHexString()).append("consultantId",cons.toHexString()).append("callType","call")
                .append("revision",1L).append("generation","duration-original").append("status","PENDING").append("dueAt",new Date(System.currentTimeMillis()+120_000)));
    }
    @Test
    void realScheduledRejoinReplaysExtendOnceAndWatchdogRepairsAcceptanceWithoutResettingStart(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();seedRejoinDuration(row,user,cons);
        var outbox=new CallIntegrationOutboxService(mongo);var store=transactional(new ScheduledSessionRejoinStore(mongo,outbox),ScheduledSessionRejoinStore.class);
        try{
            Document prepared=store.prepare(row,cons.toHexString());assertNotNull(store.prepare(row,cons.toHexString()));String operation=prepared.get("session_info",Document.class).get("scheduledRejoin",Document.class).getString("id");
            assertEquals(1,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
            var job=outbox.claimNextDue();assertEquals(operation,job.id());var runtime=new ScheduledSessionRejoinRedis(redis);var first=runtime.begin(prepared);var again=runtime.begin(prepared);
            assertEquals(first.durationDueAt(),again.durationDueAt());assertEquals(first.missedDueAt(),again.missedDueAt());assertEquals("ARMING",first.state());
            assertEquals(CallAcceptStore.ClaimType.INVALID_STATE,new AtomicCallAcceptanceRepository(redis).claim(room,cons.toHexString(),true,System.currentTimeMillis()).type);
            assertEquals("BUSY",new AtomicCallTerminalRepository(redis).reserve("terminal",room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.SESSION_CANCEL,false,false).result());
            store.ready(job,first);prepared=store.observe(job);assertEquals("READY",runtime.publish(prepared).state());long ttl=redis.getExpire(room+":duration",java.util.concurrent.TimeUnit.SECONDS);assertTrue(ttl>=175&&ttl<=180);
            var accepted=new AtomicCallAcceptanceRepository(redis).claim(room,cons.toHexString(),true,System.currentTimeMillis());assertEquals(CallAcceptStore.ClaimType.RECONNECTED,accepted.type);
            assertEquals("original-start",redis.opsForHash().get(room,"startTime"));assertFalse(Boolean.TRUE.equals(redis.hasKey("timer:"+room)));
            var service=new ScheduledSessionRejoinService(store,runtime,outbox,mock(PushNotificationService.class));assertTrue(service.process(job));
            Document current=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
            assertEquals(row.get("timeLap",Document.class).get("startTime"),current.get("timeLap",Document.class).get("startTime"));assertEquals("progress",current.get("status"));
            assertEquals("ACCEPTED",current.get("session_info",Document.class).get("scheduledRejoin",Document.class).get("state"));
            assertEquals(true,mongo.getCollection(Collections.CALL_INITIATED).find().first().get("isAcceptedByConsultant"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals("CANCELLED",mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(new Document("_id","CALL_MISSED:"+room)).first().get("status"));
        }finally{redis.delete(List.of(room,room+":duration","timer:"+room,"java:timer-revision:"+room+":duration","java:timer-revision:timer:"+room));}
    }
    @Test
    void requiredRejoinOutboxFailureRollsBackFlagPendingRecordAndTimerReservations(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();seedRejoinDuration(row,user,cons);
        try{
            factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne","CALL_SESSION_REJOIN"))));
            var store=transactional(new ScheduledSessionRejoinStore(mongo,new CallIntegrationOutboxService(mongo)),ScheduledSessionRejoinStore.class);
            assertThrows(RuntimeException.class,()->store.prepare(row,cons.toHexString()));Document current=mongo.getCollection(Collections.WAITLISTS).find().first();
            assertFalse(current.get("session_info",Document.class).containsKey("scheduledRejoin"));assertFalse(Boolean.TRUE.equals(current.get("session_info",Document.class).get("sessionMeta",Document.class).get("isConsultantCancelled")));
            assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());Document duration=mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(new Document("_id","CALL_TIMEOUT:"+room)).first();
            assertEquals(1L,duration.get("revision"));assertEquals("PENDING",duration.get("status"));assertEquals("accepted",redis.opsForHash().get(room,"status"));
        }finally{redis.delete(List.of(room,room+":duration","java:timer-revision:"+room+":duration"));}
    }
    @Test
    void scheduledConsultantEndEntrySettlesOnceKeepsStartAndDoesNotApplyAMissedPenalty(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        row.get("session_info",Document.class).put("callModeCourier","app");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("session_info.callModeCourier","app")));
        try{
            var store=terminalStore();var timers=new JavaCallTimerService(mongo,new TimerWriteService(new RedisTimerClockImpl(redis)));
            var entry=new CallTerminalEntryService(store,new CallTerminalCoordinator(store,new AtomicCallTerminalRepository(redis)),timers);
            var receipt=entry.endScheduled(row,cons.toHexString(),false);assertEquals(CallTerminalEntryService.State.COMMITTED,receipt.state());assertEquals("SESSION_ENDED",receipt.outcome());
            assertEquals(CallTerminalEntryService.State.IGNORED,entry.endScheduled(row,cons.toHexString(),false).state());
            assertEquals(CallTerminalEntryService.State.IGNORED,entry.endScheduled(row,cons.toHexString(),true).state());
            Document current=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
            assertEquals("completed",current.get("status"));assertEquals(row.get("timeLap",Document.class).get("startTime"),current.get("timeLap",Document.class).get("startTime"));
            assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            double seconds=((Number)current.get("onCompletion",Document.class).get("callDurationInSeconds")).doubleValue();
            assertEquals(100+Math.round(((900-seconds)/60)*10*100)/100.0,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue(),0.00001);
            var logs=current.getList("logs",Document.class);assertTrue(logs.stream().anyMatch(l->"ended".equals(l.get("callStatus"))&&"consultant".equals(l.get("callEndedBy"))));
            store.finishEffects(receipt.intentId());String next=receipt.intentId()+":SESSION_NEXT";
            mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",next),new Document("$set",new Document("status","RUNNING").append("claimToken","lease")));
            var job=new CallIntegrationOutboxService.ClaimedJob(next,"CALL_TERMINAL_SESSION_NEXT",new Document("intentId",receipt.intentId()),1,List.of(),new Document("claimToken","lease"));
            store.finishScheduledEffects(receipt.intentId(),job);store.finishScheduledEffects(receipt.intentId(),job);
            assertEquals(0,mongo.getCollection(Collections.FLAG_LOGS).countDocuments());assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals(false,mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("terminalEffectsPending"));
        }finally{redis.delete(room);}
    }
    @Test
    void scheduledConsultantCancelAndEndSerializeAgainstEachOtherWithoutChangingTheBillingStart(){
        String room="audit:"+UUID.randomUUID();var terminal=new AtomicCallTerminalRepository(redis);
        redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status","partially_accepted","startTime","original"));
        try{
            assertEquals("RESERVED",terminal.reserve("cancel",room,"A","U","C",CallTerminalPolicy.Kind.SESSION_CANCEL,false,false).result());
            assertEquals("BUSY",terminal.reserve("end",room,"A","U","C",CallTerminalPolicy.Kind.SESSION_END,false,false).result());
            assertEquals("original",redis.opsForHash().get(room,"startTime"));assertEquals("partially_accepted",redis.opsForHash().get(room,"status"));
            assertEquals("INVALID",terminal.reserve("stale",room,"B","U","C",CallTerminalPolicy.Kind.SESSION_END,false,false).result());
            assertTrue(terminal.finish("cancel",room,"A","C","completed"));assertEquals("INVALID",terminal.reserve("end",room,"A","U","C",CallTerminalPolicy.Kind.SESSION_END,false,false).result());
        }finally{redis.delete(room);}
    }
    @Test
    void requiredScheduledEndDeliveryFailureRollsBackStatusWalletsAndBothLedgers(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        try{
            var store=terminalStore();var timers=new JavaCallTimerService(mongo,new TimerWriteService(new RedisTimerClockImpl(redis)));
            var entry=new CallTerminalEntryService(store,new CallTerminalCoordinator(store,new AtomicCallTerminalRepository(redis)),timers);
            factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne","CALL_TERMINAL_EFFECTS"))));
            assertThrows(RuntimeException.class,()->entry.endScheduled(row,cons.toHexString(),true));
            assertEquals("progress",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
            assertEquals("PENDING",mongo.getCollection(Collections.JAVA_CALL_TERMINALS).find().first().get("state"));assertEquals("RESERVED",redis.opsForHash().get(room,"terminalState"));
        }finally{redis.delete(room);}
    }
    @Test
    void scheduledMissSettlesPrepaidSessionOnceAndOnlyFlagsAfterDurableContinuationStage(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        try{
            var store=terminalStore();String intent=store.prepare(scheduledTerminalRequest(row,user,cons)).getString("_id");var held=scheduledReservation(intent,row,user,cons);
            store.commit(intent,held);store.commit(intent,held);
            Document current=mongo.getCollection(Collections.WAITLISTS).find().first(),done=current.get("onCompletion",Document.class);
            double seconds=((Number)done.get("callDurationInSeconds")).doubleValue(),refund=Math.round(((900-seconds)/60)*10*100)/100.0;
            assertTrue(seconds>=120 && seconds<180);assertEquals("completed",current.get("status"));
            assertEquals(100+refund,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue(),0.00001);
            assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals(0,mongo.getCollection(Collections.FLAG_LOGS).countDocuments(),"Node attempts continuation before the missed penalty");
            assertEquals(true,mongo.getCollection(Collections.CONSULTANTS).find().first().get("sessionsStatus",Document.class).get("isChatLive"));
            assertEquals(1,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments(new Document("type","BUSY_CHAT")));
            assertEquals(1,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first().get("chatBusyCount"));
            assertEquals("completed",mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).find().first().get("status"));
            assertFalse(completionStore().claimAndApply(room,user.toHexString(),cons.toHexString(),"completed","cons",new CallCompletionStore.Amounts(20,8,12,130,0,0,"SESSION",120),
                    row,new Document("_id",user),new Document("_id",cons),new CallCompletionStore.CompletionPolicy(false,false,null)).claimed());
            assertFalse(completionStore().claimExotelAndApply(room,user.toHexString(),cons.toHexString(),"ended","system",new CallCompletionStore.Amounts(20,8,12,130,0,0,"SESSION",120),
                    row,new Document("_id",user),new Document("_id",cons),new CallCompletionStore.CompletionPolicy(false,false,null),new CallCompletionStore.ExotelCompletion("SID-test",120,null)).claimed());
            assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            store.finishEffects(intent);String jobId=intent+":SESSION_NEXT";
            mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",jobId),new Document("$set",new Document("status","RUNNING").append("claimToken","lease")));
            var job=new CallIntegrationOutboxService.ClaimedJob(jobId,"CALL_TERMINAL_SESSION_NEXT",new Document("intentId",intent),1,List.of(),new Document("claimToken","lease"));
            store.finishScheduledEffects(intent,job);store.finishScheduledEffects(intent,job);
            assertEquals(1,mongo.getCollection(Collections.FLAG_LOGS).countDocuments());assertEquals(true,store.find(intent).get("effectsCompleted"));
            assertEquals(false,mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("terminalEffectsPending"));
            assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        }finally{redis.delete(room);}
    }
    @Test
    void scheduledLedgerFailureRollsBackWalletsProgressBusyTimeAndFixedSessionStatus(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        try{
            var store=terminalStore();String intent=store.prepare(scheduledTerminalRequest(row,user,cons)).getString("_id");
            factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField")))));
            assertThrows(RuntimeException.class,()->store.commit(intent,scheduledReservation(intent,row,user,cons)));
            assertEquals("PENDING",store.find(intent).get("state"));assertEquals("progress",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());
            assertEquals("accepted",mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS).find().first().get("status"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        }finally{redis.delete(room);}
    }
    @Test
    void requiredScheduledRuntimeOutboxFailureRollsBackTheWholeFinancialSettlement(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        try{
            var store=terminalStore();String intent=store.prepare(scheduledTerminalRequest(row,user,cons)).getString("_id");
            factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne","CALL_TERMINAL_EFFECTS"))));
            assertThrows(RuntimeException.class,()->store.commit(intent,scheduledReservation(intent,row,user,cons)));
            assertEquals("PENDING",store.find(intent).get("state"));assertEquals("progress",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_POST_PROCESSING")));
        }finally{redis.delete(room);}
    }
    @Test
    void deferredPenaltyNotificationFailureKeepsFinancialReceiptButRollsBackPenaltyAndUnblock(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedScheduledProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        try{
            mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",cons),new Document("$set",new Document("device.fcmToken",List.of("fake-device"))));
            var store=terminalStore();String intent=store.prepare(scheduledTerminalRequest(row,user,cons)).getString("_id");var held=scheduledReservation(intent,row,user,cons);
            store.commit(intent,held);store.finishEffects(intent);double balance=((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue();
            factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne","CALL_TERMINAL_NOTIFICATION"))));
            String jobId=intent+":SESSION_NEXT";mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",jobId),new Document("$set",new Document("status","RUNNING").append("claimToken","lease")));
            var job=new CallIntegrationOutboxService.ClaimedJob(jobId,"CALL_TERMINAL_SESSION_NEXT",new Document("intentId",intent),1,List.of(),new Document("claimToken","lease"));
            assertThrows(RuntimeException.class,()->store.finishScheduledEffects(intent,job));
            assertNotEquals(true,store.find(intent).get("effectsCompleted"));assertEquals(0,mongo.getCollection(Collections.FLAG_LOGS).countDocuments());assertEquals(0,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments());
            assertEquals(true,mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("terminalEffectsPending"));
            store.commit(intent,held);assertEquals(balance,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        }finally{redis.delete(room);}
    }
    @Test
    void consultantTerminalClosesAvailabilityInsightsAndNotificationHistoryOnceInTheSameTransaction(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        Date from=new Date(System.currentTimeMillis()-120_000);
        mongo.getCollection(Collections.ONLINE_RECORDS).insertOne(new Document("_id",new ObjectId()).append("consultantId",cons).append("type","CHAT")
                .append("endTime",null).append("status",true).append("startTime",from).append("lastFlushedAt",from));
        mongo.getCollection(Collections.STATS).insertOne(new Document("_id",new ObjectId()).append("userType","cons").append("userID",cons.toHexString())
                .append("for","app_chat_online").append("isOnline",true).append("lastActiveTime",from));
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",cons),new Document("$set",new Document("device.fcmToken",List.of("fake-device"))));
        var store=terminalStore();String intent=store.prepare(terminalRequest(row,user,cons,false)).getString("_id");seedTerminalHash(room,user,cons,"initiated");
        try{
            var reservation=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            store.commit(intent,reservation.call());store.commit(intent,reservation.call());
            assertNotNull(mongo.getCollection(Collections.ONLINE_RECORDS).find().first().getDate("endTime"));
            assertEquals(false,mongo.getCollection(Collections.STATS).find().first().get("isOnline"));
            assertEquals(1,mongo.getCollection(Collections.STATS).find().first().getList("last7DaysOnlineTime",Document.class).size());
            assertEquals(1,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());
            double minutes=((Number)mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first().get("chatOnlineMinutes")).doubleValue();
            assertTrue(minutes>=2 && minutes<2.2);assertEquals(1,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments());
            assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_TERMINAL_NOTIFICATION")));
            assertFalse(mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("type","CALL_TERMINAL_NOTIFICATION")).first().toJson().contains("fake-device"));
        }finally{redis.delete(room);}
    }
    @Test
    void requiredNotificationFailureRollsBackFlagHistoryAndAvailabilityClosure(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();Date from=new Date(System.currentTimeMillis()-60_000);
        mongo.getCollection(Collections.ONLINE_RECORDS).insertOne(new Document("_id",new ObjectId()).append("consultantId",cons).append("type","CHAT").append("endTime",null).append("startTime",from));
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",cons),new Document("$set",new Document("device.fcmToken",List.of("fake-device"))));
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).drop();factory.getMongoDatabase().createCollection(Collections.JAVA_INTEGRATION_OUTBOX,
                new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("type",new Document("$ne","CALL_TERMINAL_NOTIFICATION")))));
        var store=terminalStore();String intent=store.prepare(terminalRequest(row,user,cons,false)).getString("_id");seedTerminalHash(room,user,cons,"initiated");
        try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);
            assertThrows(RuntimeException.class,()->store.commit(intent,held.call()));assertEquals("PENDING",store.find(intent).get("state"));
            assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));assertEquals(0,mongo.getCollection(Collections.FLAG_LOGS).countDocuments());
            assertNull(mongo.getCollection(Collections.ONLINE_RECORDS).find().first().get("endTime"));assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());
            assertEquals(0,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments());
        }finally{redis.delete(room);}
    }
    @Test
    void staleDeliveryLeaseCannotUnblockRetryAfterAnotherWorkerClaimsIt(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedExotel(user,cons);String room=row.getObjectId("_id").toHexString();
        var store=terminalStore();String intent=store.prepare(terminalRequest(row,user,cons,true)).getString("_id");seedTerminalHash(room,user,cons,"initiated");
        try{
            var held=new AtomicCallTerminalRepository(redis).reserve(intent,room,"attempt-A",user.toHexString(),cons.toHexString(),CallTerminalPolicy.Kind.CANCEL,false,false);store.commit(intent,held.call());
            mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",intent+":EFFECTS"),new Document("$set",new Document("status","RUNNING").append("claimToken","new-lease")));
            var old=new CallIntegrationOutboxService.ClaimedJob(intent+":EFFECTS","CALL_TERMINAL_EFFECTS",new Document("intentId",intent),1,List.of(),new Document("claimToken","old-lease"));
            assertThrows(IllegalStateException.class,()->store.finishEffects(intent,old));assertNotEquals(true,store.find(intent).get("effectsCompleted"));
            assertEquals(true,mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("terminalEffectsPending"));
            var current=new CallIntegrationOutboxService.ClaimedJob(old.id(),old.type(),old.payload(),2,List.of(),new Document("claimToken","new-lease"));
            store.finishEffects(intent,current);assertEquals(true,store.find(intent).get("effectsCompleted"));
            assertEquals(false,mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("terminalEffectsPending"));
        }finally{redis.delete(room);}
    }
    @Test
    void missedReservationAndTwoPartyAcceptanceCannotBothWinTheirRedisTransition()throws Exception{
        var accepts=new AtomicCallAcceptanceRepository(redis);var terminals=new AtomicCallTerminalRepository(redis);
        ExecutorService threads=Executors.newFixedThreadPool(3);
        try{for(int iteration=0;iteration<20;iteration++){
            String room="audit:"+UUID.randomUUID();redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status","initiated"));
            try{
                CountDownLatch start=new CountDownLatch(1);
                Future<CallAcceptStore.ClaimType> user=threads.submit(()->{start.await();return accepts.claim(room,"U",false,System.currentTimeMillis()).type;});
                Future<CallAcceptStore.ClaimType> cons=threads.submit(()->{start.await();return accepts.claim(room,"C",false,System.currentTimeMillis()).type;});
                Future<String> missed=threads.submit(()->{start.await();return terminals.reserve("I",room,"A","U","C",CallTerminalPolicy.Kind.MISS,false,false).result();});
                start.countDown();boolean accepted=user.get(30,TimeUnit.SECONDS)==CallAcceptStore.ClaimType.SECOND;
                accepted|=cons.get(30,TimeUnit.SECONDS)==CallAcceptStore.ClaimType.SECOND;
                boolean reserved="RESERVED".equals(missed.get(30,TimeUnit.SECONDS));
                assertNotEquals(accepted,reserved,"Exactly one business transition must win, not two or neither");
            }finally{redis.delete(room);}
        }}finally{threads.shutdownNow();}
    }
    @Test
    void activeRingClockPreventsPrematureMissedReservationWithoutBlockingValidAcceptance(){
        String room="audit:"+UUID.randomUUID(),clock="timer:"+room;var terminals=new AtomicCallTerminalRepository(redis);
        try{
            redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status","initiated"));
            redis.opsForValue().set(clock,"pending",java.time.Duration.ofSeconds(60));
            assertEquals("CLOCK_ACTIVE",terminals.reserve("I",room,"A","U","C",CallTerminalPolicy.Kind.MISS,false,true).result());
            assertNull(redis.opsForHash().get(room,"terminalIntentId"));var accepts=new AtomicCallAcceptanceRepository(redis);
            assertEquals(CallAcceptStore.ClaimType.FIRST,accepts.claim(room,"U",false,1000).type);
            assertEquals(CallAcceptStore.ClaimType.SECOND,accepts.claim(room,"C",false,2000).type);
        }finally{redis.delete(List.of(room,clock));}
    }
    private MongoCallTerminalStore.Request terminalRequest(Document row,ObjectId user,ObjectId cons,boolean userCancel){
        return new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.CANCEL,row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"attempt-A",
                userCancel?user.toHexString():null,userCancel?null:cons.toHexString(),"call",false,null,null);
    }
    private void seedTerminalHash(String room,ObjectId user,ObjectId cons,String phase){redis.opsForHash().putAll(room,
            Map.of("owner","java","attemptId","attempt-A","userId",user.toHexString(),"consultantId",cons.toHexString(),"status",phase));}
    @Test
    void settledSessionHashDeleteRequiresSameCommittedAttemptAndIsReplaySafe(){
        String room="audit:"+UUID.randomUUID();var terminal=new AtomicCallTerminalRepository(redis);
        try{
            redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","A","userId","U","consultantId","C","status","partially_accepted","firstAcceptedBy","U"));
            assertEquals("RESERVED",terminal.reserve("I",room,"A","U","C",CallTerminalPolicy.Kind.MISS,false,false).result());assertTrue(terminal.finish("I",room,"A","C","completed"));
            assertFalse(terminal.deleteSettledSession("OTHER",room,"A"));redis.opsForHash().put(room,"attemptId","B");assertFalse(terminal.deleteSettledSession("I",room,"A"));
            redis.opsForHash().put(room,"attemptId","A");redis.opsForHash().put(room,"status","accepted");assertFalse(terminal.deleteSettledSession("I",room,"A"));
            redis.opsForHash().put(room,"status","completed");assertTrue(terminal.deleteSettledSession("I",room,"A"));assertFalse(Boolean.TRUE.equals(redis.hasKey(room)));
            assertTrue(terminal.deleteSettledSession("I",room,"A"));
        }finally{redis.delete(room);}
    }

    private Document seedExotel(ObjectId user,ObjectId consultant){
        Document row=seedProgress(user,consultant);
        Document session=row.get("session_info",Document.class).append("callOwner","java").append("callModeCourier","exotel").append("callAttemptId","attempt-A");
        row.put("status","initiated");row.put("requested_time",120);
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),
                new Document("$set",new Document("status","initiated").append("requested_time",120).append("session_info",session)));
        return row;
    }

    private AdminConsultantProfileStore profileStore() {
        return transactional(new AdminConsultantProfileStore(mongo, new AuthRepository(mongo)), AdminConsultantProfileStore.class);
    }
    private CallCompletionStore completionStore() {
        return transactional(new MongoRedisCallCompletionStore(mongo, redis, mock(JavaCallTimerService.class),
                mock(SocketEventPublisher.class), mock(PushNotificationService.class), mock(CallContinuationService.class)),
                CallCompletionStore.class);
    }
    private Document seedProgress(ObjectId userId, ObjectId consultantId) {
        mongo.getCollection(Collections.USERS).insertOne(new Document("_id", userId).append("wallet", 100));
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id", consultantId).append("wallet", 0));
        Document row = row(userId, consultantId, "progress");
        mongo.getCollection(Collections.WAITLISTS).insertOne(row);
        return row;
    }
    private Document seedJavaProgress(ObjectId user,ObjectId cons){Document row=seedProgress(user,cons);row.get("session_info",Document.class).append("callOwner","java").append("callAttemptId","attempt-A");
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("session_info",row.get("session_info"))));return row;}
    private static void assertMongoValidationFailure(Throwable failure){
        for(Throwable cause=failure;cause!=null;cause=cause.getCause())
            if(cause instanceof com.mongodb.MongoException driver && driver.getCode()==121)return;
        fail("Must reach the injected native MongoDB validation error121, not an unrelated setup/guard failure");
    }
    private static void assertNativeValidatorOrigin(Throwable failure){
        for(Throwable cause=failure;cause!=null;cause=cause.getCause())
            if(cause instanceof com.mongodb.MongoBulkWriteException bulk&&!bulk.getWriteErrors().isEmpty()
                    &&bulk.getWriteErrors().stream().allMatch(error->error.getCode()==121))return;
        assertMongoValidationFailure(failure);
    }
    @Test void requiredOrdinaryCompletionDeliveryFailureRollsBackBothWalletsAndReceipt(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedJavaProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne","CALL_COMPLETION_EFFECTS"))));
        var failure=assertThrows(RuntimeException.class,()->completionStore().claimBoundAndApply(room,user.toHexString(),cons.toHexString(),"ended","user",new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120),
                row,new Document("_id",user).append("wallet",100),new Document("_id",cons),new CallCompletionStore.CompletionPolicy(false,false,null),CallCompletionEvidence.from(row,new Date())));
        assertMongoValidationFailure(failure);
        assertEquals("progress",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find().first().get("wallet")).doubleValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void ordinaryCompletionOriginalSnapshotCannotClaimAReplacementAttempt(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedJavaProgress(user,cons);String room=row.getObjectId("_id").toHexString();var proof=CallCompletionEvidence.from(row,new Date());
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("session_info.callAttemptId","attempt-B")));
        assertFalse(completionStore().claimBoundAndApply(room,user.toHexString(),cons.toHexString(),"ended","user",new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120),row,
                new Document("_id",user).append("wallet",100),new Document("_id",cons),new CallCompletionStore.CompletionPolicy(false,false,null),proof).claimed());
        assertEquals("attempt-B",mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("callAttemptId"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void delayedCompletionRuntimeCleanupCannotDeleteAnotherAttemptOrItsLease(){
        String room="audit:"+UUID.randomUUID(),lock="lock:consultant-call:C";var repository=new CallCompletionRuntimeRepository(redis);var proof=new CallCompletionEvidence(room,"U","C","A",null,new Date(),null);
        try{
            redis.opsForHash().putAll(room,Map.of("owner","java","attemptId","B","userId","U","consultantId","C","status","accepted"));redis.opsForValue().set(lock,room);
            assertThrows(IllegalStateException.class,()->repository.clean(proof));assertEquals("B",redis.opsForHash().get(room,"attemptId"));assertEquals(room,redis.opsForValue().get(lock));
            redis.opsForHash().put(room,"attemptId","A");repository.clean(proof);assertFalse(Boolean.TRUE.equals(redis.hasKey(room)));assertNull(redis.opsForValue().get(lock));
            redis.opsForValue().set(lock,room);repository.clean(proof);assertEquals(room,redis.opsForValue().get(lock),"Absent hash is not authority to delete a new lease");
        }finally{redis.delete(List.of(room,lock));}
    }
    private CallIntegrationOutboxService.ClaimedJob seedBusyCompletion(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedJavaProgress(user,cons);Date end=Date.from(java.time.Instant.parse("2026-11-13T06:00:00Z"));
        var proof=CallCompletionEvidence.from(row,end);
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("status","completed")
                .append("session_info.completionId",proof.id()).append("session_info.completionEffectsPending",true)
                .append("timeLap",new Document("startTime",new Date(end.getTime()-120_000)).append("endTime",end))
                .append("onCompletion",new Document("callDurationInSeconds",120))));
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).insertOne(new Document("_id",proof.id()).append("owner","java").append("status","RUNNING").append("claimToken","T"));
        return new CallIntegrationOutboxService.ClaimedJob(proof.id(),"CALL_COMPLETION_EFFECTS",proof.binding(),1,List.of(),new Document("claimToken","T"));
    }
    @Test void completedBusyAccountingIsExactlyOnceInsideItsReceiptTransaction(){
        var job=seedBusyCompletion();var store=transactional(new CallCompletionDeliveryStore(mongo,new CallIntegrationOutboxService(mongo)),CallCompletionDeliveryStore.class);
        store.recordBusy(job);store.recordBusy(job);
        assertEquals(1,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
        Document daily=mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first();assertNotNull(daily);
        assertEquals(2.0,((Number)daily.get("chatBusyMinutes")).doubleValue());assertEquals(1,((Number)daily.get("chatBusyCount")).intValue());
        assertEquals(job.id(),mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("completionBusyId"));
        assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void failedBusyDailyWriteRollsBackHistoryAndMarkerButNeverTouchesCommittedMoney(){
        var job=seedBusyCompletion();factory.getMongoDatabase().runCommand(new Document("collMod",Collections.CONSULTANT_ONLINE_DAILY).append("validator",
                new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField")))));
        var store=transactional(new CallCompletionDeliveryStore(mongo,new CallIntegrationOutboxService(mongo)),CallCompletionDeliveryStore.class);
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->store.recordBusy(job)));
        assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());
        assertFalse(mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).containsKey("completionBusyId"));
        assertEquals("completed",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
    }
    private CallIntegrationOutboxService.ClaimedJob seedPostReward(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedJavaProgress(user,cons);String room=row.getObjectId("_id").toHexString();
        assertTrue(completionStore().claimAndApply(room,user.toHexString(),cons.toHexString(),"ended","user",new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",179),row,
                new Document("wallet",100),new Document("wallet",0),new CallCompletionStore.CompletionPolicy(false,false,null)).claimed());
        Document saved=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("type","CALL_POST_PROCESSING")).first();assertNotNull(saved);
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",saved.get("_id")),new Document("$set",new Document("status","RUNNING").append("claimToken","T")));
        return new CallIntegrationOutboxService.ClaimedJob(saved.getString("_id"),"CALL_POST_PROCESSING",saved.get("payload",Document.class),1,List.of(),new Document("claimToken","T"));
    }
    @Test void notificationCountIsScopedAndCachedIsoDatesDoNotWidenTheAudience() {
        ObjectId actor=new ObjectId(),other=new ObjectId();Date created=Date.from(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        Date at=new Date();
        mongo.getCollection(Collections.NOTIFICATIONS).insertMany(List.of(
                new Document("receiverId",actor).append("createdAt",at).append("readByReceiver",List.of()),
                new Document("adminReceiverId",List.of(actor)).append("createdAt",at).append("readByReceiver",List.of()),
                new Document("receiverId",actor).append("createdAt",at).append("readByReceiver",List.of(actor)),
                new Document("receiverId",other).append("createdAt",at).append("readByReceiver",List.of()),
                new Document("adminReceiverId",List.of(other)).append("createdAt",at).append("readByReceiver",List.of())));
        var service=new com.vedicmeet.appserver.notification.NotificationService(mongo);
        Document user=new Document("_id",actor).append("createdAt",created.toInstant().toString());
        assertEquals(2,service.countUser(user));assertEquals(3L,service.listUser(user,null,null,"").get("total"));
        assertEquals(2L,service.markAllAsRead(user).get("modifiedCount"));assertEquals(0,service.countUser(user));
        assertEquals(2,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments(new Document("readByReceiver",new Document("$size",0))));
    }

    @Test void notificationMarkReadKeepsPreImageAndRepeatedPushRatherThanChangingNodeContract() {
        ObjectId actor=new ObjectId(),notice=new ObjectId();Date at=new Date();
        mongo.getCollection(Collections.NOTIFICATIONS).insertOne(new Document("_id",notice).append("receiverId",actor)
                .append("createdAt",at).append("readByReceiver",List.of()));
        var service=new com.vedicmeet.appserver.notification.NotificationService(mongo);
        Document user=new Document("_id",actor).append("createdAt",new Date(at.getTime()-1000));
        assertEquals(List.of(),service.markRead(user,notice.toHexString()).get("readByReceiver"));
        assertEquals(List.of(actor),service.markRead(user,notice.toHexString()).get("readByReceiver"));
        assertEquals(List.of(actor,actor),mongo.getCollection(Collections.NOTIFICATIONS).find(new Document("_id",notice)).first().get("readByReceiver"));
        assertEquals(0,service.countUser(user));
    }

    @Test void legacySupportRefundNeverMutatesRealWalletLedgerFormOrEmbeddedBalance() {
        var crypto=new com.vedicmeet.appserver.crypto.CryptoUtil("support-refund-test-only-key-not-real");
        ObjectId user=new ObjectId(),cons=new ObjectId(),formId=new ObjectId();
        mongo.getCollection(Collections.USERS).insertOne(new Document("_id",user).append("wallet",999));
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",cons).append("wallet",888));
        mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS).insertOne(new Document("_id",formId).append("userId",user)
                .append("consultantId",cons).append("isAmountRefunded",false).append("totalAmountPayToConsultant",80).append("totalAmountPayToPlateform",20));
        String userCoins=crypto.encrypt("100"),consCoins=crypto.encrypt("50");
        mongo.getCollection(Collections.WALLETS).insertMany(List.of(new Document("userId",user).append("coins",userCoins),new Document("consultantId",cons).append("coins",consCoins)));
        var legacy=new com.vedicmeet.appserver.support.LegacySupportRefundService(mongo,new com.vedicmeet.appserver.crypto.CryptoService(crypto,new com.fasterxml.jackson.databind.ObjectMapper()));
        var mobile=new com.vedicmeet.appserver.support.SupportService(mongo,new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1"),
                mock(ChatServerClient.class),mock(PushNotificationService.class),mock(com.vedicmeet.appserver.media.MediaUploadService.class),legacy);
        var admin=new com.vedicmeet.appserver.admin.AdminSupportService(mongo,new com.vedicmeet.appserver.admin.AdminMongoSupport(mongo),mobile,mock(ChatServerClient.class),legacy);
        var body=Map.<String,Object>of("requestFrom","consultant","consultantformrequestId",formId.toHexString(),"refundReason","duplicate");
        for(int i=0;i<10;i++) {
            assertEquals("dataEncryption is not defined",assertThrows(IllegalStateException.class,()->mobile.refundAmountToUser(body)).getMessage());
            assertEquals("dataEncryption is not defined",assertThrows(IllegalStateException.class,()->admin.refund(body)).getMessage());
        }
        assertEquals(userCoins,mongo.getCollection(Collections.WALLETS).find(new Document("userId",user)).first().get("coins"));
        assertEquals(consCoins,mongo.getCollection(Collections.WALLETS).find(new Document("consultantId",cons)).first().get("coins"));
        assertEquals(false,mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS).find(new Document("_id",formId)).first().get("isAmountRefunded"));
        assertEquals(999,mongo.getCollection(Collections.USERS).find(new Document("_id",user)).first().get("wallet"));
        assertEquals(888,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).first().get("wallet"));
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    private CallPostCallMoneyService postRewardService(){var store=transactional(new CallPostCallStore(mongo,new CallIntegrationOutboxService(mongo)),CallPostCallStore.class);
        return transactional(new CallPostCallMoneyService(mongo,store),CallPostCallMoneyService.class);}
    @Test void postCallRewardMarkerWalletAndLedgerCommitTogetherExactlyOnce(){var job=seedPostReward();var money=postRewardService();assertEquals(2.0,money.apply(job));assertEquals(2.0,money.apply(job));
        assertEquals(82.0,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(3,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        Document current=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertTrue(((List<?>)current.get("completedSteps")).contains("special-session-reward"));
        assertEquals(2.0,((Number)current.get("work",Document.class).get("verifiedReward")).doubleValue());}
    @Test void failedPostCallRewardLedgerRollsBackOnlyRewardMoneyAndItsClaim(){var job=seedPostReward();factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS)
                .append("validator",new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField")))));
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->postRewardService().apply(job)));assertEquals(80.0,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());
        assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());Document current=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();
        assertFalse(((List<?>)current.get("completedSteps")).contains("special-session-reward"));assertFalse(current.get("work") instanceof Document work&&work.containsKey("verifiedReward"));
        assertEquals("completed",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    @Test void stalePostCallWorkerCannotUseANewerRunningLeaseToCreditCoins(){var job=seedPostReward();mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",job.id()),new Document("$set",new Document("claimToken","NEW")));
        assertThrows(RuntimeException.class,()->postRewardService().apply(job));assertEquals(80.0,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals("NEW",mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first().get("claimToken"));}
    @Test void simultaneousPostCallRewardExecutionCannotDoubleCredit()throws Exception{var job=seedPostReward();var money=postRewardService();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{List<Future<Object>> results=new ArrayList<>();for(int i=0;i<2;i++)results.add(pool.submit(()->{start.await(5,TimeUnit.SECONDS);try{return money.apply(job);}catch(RuntimeException error){return error;}}));start.countDown();int committed=0;
            for(var future:results){Object result=future.get(20,TimeUnit.SECONDS);if(result instanceof Number)committed++;else{Throwable error=(Throwable)result;boolean conflict=false;
                for(Throwable cause=error;cause!=null;cause=cause.getCause())if(cause instanceof com.mongodb.MongoException mongoError&&(mongoError.hasErrorLabel("TransientTransactionError")||mongoError.getCode()==112))conflict=true;
                assertTrue(conflict,"Only a Mongo transient write conflict is an acceptable competing outcome");}}
            assertTrue(committed>=1);assertEquals(2.0,money.apply(job));assertEquals(82.0,((Number)mongo.getCollection(Collections.USERS).find().first().get("wallet")).doubleValue());assertEquals(3,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        }finally{pool.shutdownNow();}}
    @Test void postCallNoticeKeepsOneObjectIdHistoryRowAndSupportsExistingInboxMarkRead(){var job=seedPostReward();postRewardService().apply(job);
        var store=transactional(new CallPostCallStore(mongo,new CallIntegrationOutboxService(mongo)),CallPostCallStore.class);ObjectId user=new ObjectId(job.payload().getString("userId"));
        for(int i=0;i<2;i++)store.saveNotification(job,job.id()+":special-reward",user,"user","Vedic Meet","earned",Map.of("screen","MyWallet"));
        assertEquals(1,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments());Document notice=mongo.getCollection(Collections.NOTIFICATIONS).find().first();
        ObjectId notification=notice.getObjectId("_id");assertNotNull(notification);assertEquals(user,notice.get("receiverId"));
        assertNotNull(new com.vedicmeet.appserver.notification.NotificationService(mongo).markRead(new Document("_id",user),notification.toHexString()));
        assertTrue(mongo.getCollection(Collections.NOTIFICATIONS).find().first().getList("readByReceiver",ObjectId.class).contains(user));}
    private Document row(ObjectId userId, ObjectId consultantId, String status) {
        return new Document("_id", new ObjectId()).append("user_id", userId.toHexString())
                .append("consultant_id", consultantId.toHexString()).append("status", status)
                .append("used_for", "private_call").append("threadId", "fake-thread").append("orderId", "fake-order")
                .append("session_info", new Document("mode", "chat")).append("createdAt", new Date());
    }
    @Test void openingPreparationCommitsOneOriginalReceiptAndHeldWorkButDoesNotRing(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedOpening(user,cons);
        var request=new CallOpeningPreparationStore.Request(row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"user","chat","app",true);
        var store=transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class);
        Document first=store.prepare(request),again=store.prepare(request);assertEquals(first,again);
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("status","HELD")));
        assertEquals(2,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("status","FENCE")));
        assertNull(new CallIntegrationOutboxService(mongo).claimNextDue());
        assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_CALL_TIMERS).countDocuments());
        Document saved=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
        assertEquals("initiated",saved.get("status"));assertEquals(CallOpeningEvidence.anchor(first),saved.get("session_info",Document.class).get("opening"));
        assertEquals(first,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",first.get("id"))).first().get("plan"));
        assertFalse(Boolean.TRUE.equals(redis.hasKey(request.roomId())));
    }
    @Test void failedHeldOpeningInsertRollsBackParentAttemptAndBothPartyFences(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedOpening(user,cons);
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX)
                .append("validator",new Document("status",new Document("$ne","HELD"))));
        var request=new CallOpeningPreparationStore.Request(row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"user","chat","app",true);
        var store=transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class);
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->store.prepare(request)));
        Document saved=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();
        assertEquals("waiting",saved.get("status"));assertFalse(saved.get("session_info",Document.class).containsKey("opening"));
        assertFalse(saved.get("session_info",Document.class).containsKey("callAttemptId"));assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void concurrentOpeningPreparationsSerializeBothSharedUserAndSharedConsultant()throws Exception{
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try{for(boolean sameUser:List.of(false,true)){
            ObjectId u1=new ObjectId(),u2=sameUser?u1:new ObjectId(),c1=new ObjectId(),c2=sameUser?new ObjectId():c1;
            Document one=seedOpening(u1,c1),two=seedOpening(u2,c2);var start=new CyclicBarrier(2);
            var store=transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class);
            List<Future<Object>> outcomes=new ArrayList<>();
            for(Document candidate:List.of(one,two))outcomes.add(pool.submit(()->{
                start.await(10,TimeUnit.SECONDS);
                try{return store.prepare(new CallOpeningPreparationStore.Request(candidate.getObjectId("_id").toHexString(),candidate.getString("user_id"),
                        candidate.getString("consultant_id"),"user","chat","app",true));}catch(RuntimeException error){return error;}
            }));
            int committed=0;for(Future<Object> result:outcomes){Object value=result.get(20,TimeUnit.SECONDS);
                if(value instanceof Document)committed++;
                else if(value instanceof CallOpeningPreparationStore.ReviewRequired review)assertEquals("CALL_OPEN_PARTY_BUSY",review.getMessage());
                else{boolean conflict=false;for(Throwable cause=(Throwable)value;cause!=null;cause=cause.getCause())
                    if(cause instanceof com.mongodb.MongoException error&&(error.hasErrorLabel("TransientTransactionError")||error.getCode()==112||error.getCode()==11000))conflict=true;
                    assertTrue(conflict,"Only a source-busy result or actual Mongo write conflict is valid");}
            }
            assertEquals(1,committed);assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments(new Document("_id",new Document("$in",List.of(one.get("_id"),two.get("_id"))))
                    .append("status","initiated")));
        }}finally{pool.shutdownNow();}
    }
    @Test void openingAdmissionPinsOneOriginalTimestampAcrossWorkerReplay(){
        var job=seedOpeningClaim();var admission=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class);
        var first=admission.begin(job);var again=admission.begin(job);assertEquals(first,again);
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();
        assertTrue(work.get("work",Document.class).get("openingAdmission",Document.class).get("pendingId") instanceof ObjectId);
        var result=new AtomicCallOpeningRepository(redis).admit(first);assertEquals(AtomicCallOpeningRepository.Kind.CREATED,result.kind());
        try{
            redis.expire(first.roomId(),java.time.Duration.ofSeconds(60));
            new AtomicCallAcceptanceRepository(redis).claim(first.roomId(),first.userId(),false,System.currentTimeMillis());
            var retry=new AtomicCallOpeningRepository(redis).admit(again);
            assertEquals(AtomicCallOpeningRepository.Kind.REUSED,retry.kind());assertEquals("partially_accepted",retry.call().get("status"));
            assertTrue(redis.getExpire(first.roomId())<=60);
            new AtomicCallAcceptanceRepository(redis).claim(first.roomId(),first.consultantId(),false,System.currentTimeMillis());
            assertEquals(AtomicCallOpeningRepository.Kind.ACCEPTED,new AtomicCallOpeningRepository(redis).admit(first).kind());
            assertEquals("accepted",redis.opsForHash().get(first.roomId(),"status"));
        }finally{redis.delete(List.of(first.roomId(),"lock:consultant-call:"+first.consultantId(),AtomicCallOpeningRepository.runtimeProofKey(first)));}
    }
    @Test void failedAdmissionCheckpointWriteRollsBackParentAdmissionProof(){
        var job=seedOpeningClaim();factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX)
                .append("validator",new Document("work.openingAdmission",new Document("$exists",false))));
        var admission=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class);
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->admission.begin(job)));
        Document parent=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(job.payload().getString("roomId")))).first();
        assertFalse(parent.get("session_info",Document.class).get("opening",Document.class).containsKey("admissionId"));
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertFalse(work.containsKey("executionVersion"));
    }
    @Test void staleOpeningWorkerCannotPinADifferentAdmissionTime(){
        var job=seedOpeningClaim();mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",job.id()),new Document("$set",new Document("claimToken","new-test-worker")));
        var admission=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class);
        assertThrows(IllegalStateException.class,()->admission.begin(job));
        Document parent=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(job.payload().getString("roomId")))).first();
        assertFalse(parent.get("session_info",Document.class).get("opening",Document.class).containsKey("admissionId"));
    }
    @Test void retiredOpeningCannotBeRecreatedAfterCompletionCleanup(){
        var job=seedOpeningClaim();var admission=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class).begin(job);
        var runtime=new AtomicCallOpeningRepository(redis);assertEquals(AtomicCallOpeningRepository.Kind.CREATED,runtime.admit(admission).kind());
        String retired=CallAcceptanceEvidence.retirementKey(admission.roomId(),admission.attemptId());
        try{
            new CallCompletionRuntimeRepository(redis).clean(new CallCompletionEvidence(admission.roomId(),admission.userId(),admission.consultantId(),admission.attemptId(),admission.startedAt(),new Date(),null));
            assertEquals(AtomicCallOpeningRepository.Kind.RETIRED,runtime.admit(admission).kind());assertFalse(Boolean.TRUE.equals(redis.hasKey(admission.roomId())));
        }finally{redis.delete(List.of(admission.roomId(),"lock:consultant-call:"+admission.consultantId(),AtomicCallOpeningRepository.runtimeProofKey(admission),retired));}
    }
    @Test void unknownSameRoomLeaseOrForeignHashCannotBeAdoptedByOpening(){
        var job=seedOpeningClaim();var proof=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class).begin(job);
        String lease="lock:consultant-call:"+proof.consultantId();var runtime=new AtomicCallOpeningRepository(redis);
        try{
            redis.opsForValue().set(lease,new ObjectId().toHexString(),java.time.Duration.ofSeconds(60));
            assertEquals(AtomicCallOpeningRepository.Kind.BUSY,runtime.admit(proof).kind());assertFalse(Boolean.TRUE.equals(redis.hasKey(proof.roomId())));
            redis.opsForValue().set(lease,proof.roomId(),java.time.Duration.ofSeconds(60));
            assertEquals(AtomicCallOpeningRepository.Kind.CONFLICT,runtime.admit(proof).kind());assertFalse(Boolean.TRUE.equals(redis.hasKey(proof.roomId())));
            redis.opsForHash().putAll(proof.roomId(),Map.of("owner","java","attemptId","OTHER","status","accepted","userId",proof.userId(),"consultantId",proof.consultantId()));
            assertEquals(AtomicCallOpeningRepository.Kind.CONFLICT,runtime.admit(proof).kind());assertEquals("OTHER",redis.opsForHash().get(proof.roomId(),"attemptId"));
        }finally{redis.delete(List.of(proof.roomId(),lease,AtomicCallOpeningRepository.runtimeProofKey(proof)));}
    }
    @Test void expiredOrFutureAdmissionCannotResetTheRuntimeLifetime(){
        var job=seedOpeningClaim();var original=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class).begin(job);
        var expired=new CallOpeningAdmissionEvidence(original.operationId(),original.admissionId(),original.roomId(),original.userId(),original.consultantId(),original.attemptId(),original.planDigest(),new Date(System.currentTimeMillis()-14_400_001L));
        var future=new CallOpeningAdmissionEvidence(original.operationId(),original.admissionId(),original.roomId(),original.userId(),original.consultantId(),original.attemptId(),original.planDigest(),new Date(System.currentTimeMillis()+5000));
        var runtime=new AtomicCallOpeningRepository(redis);
        assertEquals(AtomicCallOpeningRepository.Kind.EXPIRED,runtime.admit(expired).kind());assertEquals(AtomicCallOpeningRepository.Kind.INVALID,runtime.admit(future).kind());
        assertFalse(Boolean.TRUE.equals(redis.hasKey(original.roomId())));assertFalse(Boolean.TRUE.equals(redis.hasKey("lock:consultant-call:"+original.consultantId())));
    }
    @Test void concurrentAdmissionWritersCannotCommitTwoOriginalTimes()throws Exception{
        var job=seedOpeningClaim();var admission=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class);
        var start=new CyclicBarrier(2);ExecutorService pool=Executors.newFixedThreadPool(2);
        try{
            List<Future<Object>> results=new ArrayList<>();for(int i=0;i<2;i++)results.add(pool.submit(()->{start.await(10,TimeUnit.SECONDS);try{return admission.begin(job);}catch(RuntimeException e){return e;}}));
            var original= new ArrayList<CallOpeningAdmissionEvidence>();
            for(Future<Object> result:results){Object value=result.get(20,TimeUnit.SECONDS);
                if(value instanceof CallOpeningAdmissionEvidence evidence)original.add(evidence);
                else{boolean conflict=false;for(Throwable cause=(Throwable)value;cause!=null;cause=cause.getCause())
                    if(cause instanceof com.mongodb.MongoException e&&(e.hasErrorLabel("TransientTransactionError")||e.getCode()==112||e.getCode()==11000))conflict=true;
                    assertTrue(conflict,"Only a real Mongo transient conflict may lose the competing admission");}}
            assertFalse(original.isEmpty());var recovered=admission.begin(job);for(var committed:original)assertEquals(recovered,committed);
        }finally{pool.shutdownNow();}
    }
    @Test void openingPendingCreationAndCheckpointRollbackTogether(){
        var job=seedOpeningClaim();var outbox=spy(new CallIntegrationOutboxService(mongo));
        var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        doThrow(new IllegalStateException("injected checkpoint failure")).when(outbox).markStep(eq(job),eq("OPEN_PENDING_CREATED"));
        var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);
        assertThrows(IllegalStateException.class,()->rings.pending(job,proof));
        assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();
        assertFalse(work.getList("completedSteps",String.class).contains("OPEN_PENDING_CREATED"));
    }
    @Test void openingClockParentTimerAndPrivateCheckpointRollbackTogether(){
        var job=seedOpeningClaim();var outbox=spy(new CallIntegrationOutboxService(mongo));
        var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        doThrow(new IllegalStateException("injected clock failure")).when(outbox).updateWork(eq(job),eq("openingTimer"),any());
        var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);
        assertThrows(IllegalStateException.class,()->rings.schedule(job,proof));
        assertEquals(0,mongo.getCollection(Collections.JAVA_CALL_TIMERS).countDocuments());
        Document parent=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(proof.roomId()))).first();
        assertFalse(parent.get("session_info",Document.class).get("opening",Document.class).containsKey("clockId"));
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();
        assertFalse(work.get("work",Document.class).containsKey("openingClock"));
    }
    @Test void openingClockReplayAndRedisKeyRepairNeverExtendOriginalDeadline(){
        var job=seedOpeningClaim();var outbox=new CallIntegrationOutboxService(mongo);
        var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);
        var runtime=new AtomicCallOpeningRepository(redis);var clockRepo=new CallOpeningClockRepository(redis);
        String key="timer:"+proof.roomId(),meta="java:timer-revision:"+key;
        try{
            assertEquals(AtomicCallOpeningRepository.Kind.CREATED,runtime.admit(proof).kind());
            var clock=rings.schedule(job,proof);assertEquals(CallOpeningClockRepository.Result.ARMED,clockRepo.arm(proof,clock));rings.armed(clock);
            assertEquals(CallOpeningClockRepository.Result.REUSED,clockRepo.arm(proof,rings.read(job,proof)));
            Date due=clock.dueAt();long before=redis.getExpire(key,TimeUnit.MILLISECONDS);assertTrue(before>0&&before<=60000);
            redis.delete(key);assertEquals(CallOpeningClockRepository.Result.NEEDS_REVISION,clockRepo.arm(proof,rings.read(job,proof)));
            var repaired=rings.revise(job,proof,clock);assertEquals(due,repaired.dueAt());
            assertEquals(CallOpeningClockRepository.Result.ARMED,clockRepo.arm(proof,repaired));assertTrue(redis.getExpire(key,TimeUnit.MILLISECONDS)<=before);
            assertEquals(due,rings.read(job,proof).dueAt());
            Date callbackDue=new Date(due.getTime()+30000);
            mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(new Document("_id","CALL_MISSED:"+proof.roomId()),
                    new Document("$inc",new Document("revision",1L)).append("$set",new Document("generation","test-callback").append("dueAt",callbackDue)));
            var advanced=rings.read(job,proof);assertTrue(advanced.inherited());assertEquals(callbackDue,advanced.dueAt());
            assertEquals(due,advanced.intent().getDate("dueAt"));assertEquals(CallOpeningClockRepository.Result.SUPERSEDED,clockRepo.arm(proof,advanced));
        }finally{redis.delete(List.of(key,meta,proof.roomId(),"lock:consultant-call:"+proof.consultantId(),AtomicCallOpeningRepository.runtimeProofKey(proof)));}
    }
    @Test void openingPendingTtlLossDoesNotCreateANewPendingIdentityOrTimestamp(){
        var job=seedOpeningClaim();var outbox=new CallIntegrationOutboxService(mongo);
        var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);
        assertTrue(rings.pending(job,proof));Document initial=mongo.getCollection(Collections.CALL_INITIATED).find().first();assertEquals(proof.startedAt(),initial.getDate("createdAt"));
        mongo.getCollection(Collections.CALL_INITIATED).deleteOne(new Document("_id",initial.get("_id")));
        assertTrue(rings.pending(job,proof));assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());
    }
    @Test void openingPredecessorCleanupRequiresExactRetiredMissedAttemptAndCannotDeleteNewHash(){
        var job=seedOpeningClaim();var proof=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class).begin(job);
        var repo=new AtomicCallOpeningRepository(redis);String old="previous-attempt",terminal="TERM:test",marker=CallAcceptanceEvidence.retirementKey(proof.roomId(),old),lease="lock:consultant-call:"+proof.consultantId();
        Document prior=new Document("attemptId",old).append("terminalId",terminal);
        try{
            redis.opsForHash().putAll(proof.roomId(),Map.of("owner","java","attemptId",old,"terminalIntentId",terminal,"userId",proof.userId(),"consultantId",proof.consultantId(),"status","missed","terminalState","COMMITTED"));
            redis.opsForValue().set(lease,proof.roomId(),java.time.Duration.ofHours(1));
            assertFalse(repo.clearPredecessor(proof,prior));assertEquals(old,redis.opsForHash().get(proof.roomId(),"attemptId"));
            redis.opsForValue().set(marker,"retired");redis.opsForHash().put(proof.roomId(),"userId","wrong");assertFalse(repo.clearPredecessor(proof,prior));
            redis.opsForHash().put(proof.roomId(),"userId",proof.userId());assertTrue(repo.clearPredecessor(proof,prior));assertFalse(Boolean.TRUE.equals(redis.hasKey(proof.roomId())));
            assertEquals(AtomicCallOpeningRepository.Kind.CREATED,repo.admit(proof).kind());assertTrue(repo.clearPredecessor(proof,prior));
            assertEquals(proof.attemptId(),redis.opsForHash().get(proof.roomId(),"attemptId"));
        }finally{redis.delete(List.of(proof.roomId(),lease,marker,AtomicCallOpeningRepository.runtimeProofKey(proof)));}
    }
    @Test void joinJobEnqueueFailureRollsBackParentFence(){
        Document parent=seedJoinParent();var outbox=mock(CallIntegrationOutboxService.class);
        doThrow(new IllegalStateException("injected enqueue failure")).when(outbox).enqueue(any(),any(),any());
        var authority=new CallJoinAuthority(mongo,new com.fasterxml.jackson.databind.ObjectMapper());
        var store=transactional(new CallJoinDeliveryStore(mongo,outbox,authority,new com.fasterxml.jackson.databind.ObjectMapper()),CallJoinDeliveryStore.class);
        assertThrows(IllegalStateException.class,()->store.enqueue(parent.getString("user_id"),joinData(parent)));
        Document actual=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",parent.get("_id"))).first();
        assertFalse(actual.get("session_info",Document.class).containsKey("joinDispatchRevision"));assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void acceptanceChildAndEnqueuedCheckpointRollbackTogether(){
        Document parent=seedJoinParent();var outbox=spy(new CallIntegrationOutboxService(mongo));var id=parent.getObjectId("_id").toHexString();
        Document proof=new Document("roomId",id).append("attemptId","A").append("userId",parent.get("user_id")).append("consultantId",parent.get("consultant_id"))
                .append("secondAcceptedBy",parent.get("consultant_id")).append("startTime",parent.get("timeLap",Document.class).get("startTime")).append("policy",CallAcceptanceEvidence.POLICY);
        String workId=CallAcceptanceEvidence.jobId(id,"A");Document work=new Document("_id",workId).append("owner","java").append("type",CallAcceptanceEvidence.TYPE)
                .append("status","RUNNING").append("claimToken","test-join-lease").append("payload",proof).append("completedSteps",List.of());
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).insertOne(work);
        var job=new CallIntegrationOutboxService.ClaimedJob(workId,CallAcceptanceEvidence.TYPE,proof,1,List.of(),work);
        doThrow(new IllegalStateException("injected checkpoint failure")).when(outbox).markStep(eq(job),eq("JOIN_ENQUEUED"));
        var store=transactional(new CallJoinDeliveryStore(mongo,outbox,new CallJoinAuthority(mongo,new com.fasterxml.jackson.databind.ObjectMapper()),new com.fasterxml.jackson.databind.ObjectMapper()),CallJoinDeliveryStore.class);
        assertThrows(IllegalStateException.class,()->store.enqueueRecovery(job,parent.getString("user_id"),joinData(parent)));
        assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        Document actual=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",workId)).first();assertFalse(actual.containsKey("work"));assertEquals(List.of(),actual.get("completedSteps"));
    }
    @Test void staleAckClaimIsReclaimedAfterThirtySecondsButCannotCheckpointTheNewWorker(){
        Document parent=seedJoinParent();var outbox=new CallIntegrationOutboxService(mongo);
        var store=transactional(new CallJoinDeliveryStore(mongo,outbox,new CallJoinAuthority(mongo,new com.fasterxml.jackson.databind.ObjectMapper()),new com.fasterxml.jackson.databind.ObjectMapper()),CallJoinDeliveryStore.class);
        String id=store.enqueue(parent.getString("user_id"),joinData(parent));var first=outbox.claimNextDue();assertEquals(id,first.id());var delivery=store.claim(first);
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",id),new Document("$set",new Document("claimedAt",new Date(System.currentTimeMillis()-31000))));
        var newer=outbox.claimNextDue();assertNotNull(newer);assertNotEquals(first.raw().get("claimToken"),newer.raw().get("claimToken"));assertFalse(store.current(delivery));
        assertThrows(IllegalStateException.class,()->store.finish(first,delivery,new Document("status","ACKED").append("clients",1).append("replies",1).append("ok",1).append("attempts",1)));
        Document actual=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",id)).first();assertFalse(actual.containsKey("work"));assertEquals("RUNNING",actual.get("status"));
    }
    private Document seedJoinParent(){
        Document parent=row(new ObjectId(),new ObjectId(),"progress").append("threadId","test-join-chat-thread").append("timeLap",new Document("startTime",new Date()));
        parent.get("session_info",Document.class).append("mode","chat").append("callOwner","java").append("callAttemptId","A");
        mongo.getCollection(Collections.WAITLISTS).insertOne(parent);return parent;
    }
    private Document joinData(Document parent){return new Document("waitlistId",parent.getObjectId("_id").toHexString()).append("roomId",parent.get("threadId"))
            .append("channel","chat").append("accessbilities",SessionAccessibilities.resolve(parent));}
    private CallIntegrationOutboxService.ClaimedJob seedOpeningClaim(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document pending=seedOpening(user,cons);
        var request=new CallOpeningPreparationStore.Request(pending.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"user","chat","app",true);
        Document plan=transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class).prepare(request);
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",plan.get("id")),new Document("$set",new Document("status","RUNNING").append("claimToken","test-claim")));
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",plan.get("id"))).first();
        return new CallIntegrationOutboxService.ClaimedJob(work.getString("_id"),CallOpeningPreparationStore.TYPE,work.get("payload",Document.class),1,List.of(),work);
    }
    private Document seedOpening(ObjectId user,ObjectId consultant){
        mongo.getCollection(Collections.USERS).updateOne(new Document("_id",user),new Document("$setOnInsert",new Document("isDeleted",false).append("wallet",100).append("name","Test User")),new com.mongodb.client.model.UpdateOptions().upsert(true));
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",consultant),new Document("$setOnInsert",new Document("accountName","Test Consultant").append("wallet",0)),new com.mongodb.client.model.UpdateOptions().upsert(true));
        Document pending=row(user,consultant,"waiting").append("requested_time",120);mongo.getCollection(Collections.WAITLISTS).insertOne(pending);return pending;
    }
    @Test
    void verifiedPaymentAndOrdinaryConfirmationShareOneRealMongoClaimUnderRetries() throws Exception {
        Document payment = seedInternalPayment(); var authority = PaymentConfirmationSnapshot.capture(payment);
        PaymentConfirmService service = paymentConfirmer(mock(RechargeCouponRewardService.class));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch start = new CountDownLatch(1); List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                boolean verified = i % 2 == 0;
                jobs.add(pool.submit(() -> {
                    start.await();
                    try {
                        assertTrue((verified ? service.confirmVerifiedPayment(authority, "TEST-PAY")
                                : service.confirmPayment("TEST-INTERNAL-ORDER", "TEST-PAY", false)).success);
                    } catch (RuntimeException conflict) {
                        Throwable cause = conflict;
                        while (cause != null && !(cause instanceof com.mongodb.MongoException)) cause = cause.getCause();
                        assertTrue(cause instanceof com.mongodb.MongoException mongoError
                                && mongoError.hasErrorLabel("TransientTransactionError"), "Only a retryable Mongo conflict is expected");
                    }
                    return null;
                }));
            }
            start.countDown(); for (Future<?> job : jobs) job.get(30, TimeUnit.SECONDS);
            assertTrue(service.confirmVerifiedPayment(authority, "TEST-PAY").success);
            assertEquals(94.75, mongo.getCollection(Collections.USERS).find(new Document("_id", payment.get("userId"))).first().get("wallet", Number.class).doubleValue());
            assertEquals(1, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertFalse(mongo.getCollection(Collections.TRANSACTIONS).find().first().getBoolean("eventQueuedFired"));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void verifiedPaymentLedgerFailureRollsBackStatusAndWalletInRealMongo() {
        Document payment = seedInternalPayment(); var authority = PaymentConfirmationSnapshot.capture(payment);
        mongo.getDb().runCommand(new Document("collMod", Collections.WALLET_TRANSACTIONS)
                .append("validator", new Document("test-only-required-marker", new Document("$exists", true)))
                .append("validationLevel", "strict").append("validationAction", "error"));
        PaymentConfirmService service = paymentConfirmer(mock(RechargeCouponRewardService.class));
        assertThrows(RuntimeException.class, () -> service.confirmVerifiedPayment(authority, "TEST-PAY"));
        assertInternalPaymentUntouched(payment);
    }

    @Test
    void verifiedPaymentRewardFailureRollsBackLedgerStatusAndWalletInRealMongo() {
        Document payment = seedInternalPayment(); var authority = PaymentConfirmationSnapshot.capture(payment);
        RechargeCouponRewardService rewards = mock(RechargeCouponRewardService.class);
        when(rewards.process(any())).thenThrow(new IllegalStateException("test-only-reward-write-failure"));
        PaymentConfirmService service = paymentConfirmer(rewards);
        assertThrows(RuntimeException.class, () -> service.confirmVerifiedPayment(authority, "TEST-PAY"));
        assertInternalPaymentUntouched(payment);
    }

    @Test
    void verifiedPaymentRejectsFinancialChangeAfterStatusProbeInRealMongo() {
        Document payment = seedInternalPayment(); var authority = PaymentConfirmationSnapshot.capture(payment);
        mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id", payment.get("_id")),
                new Document("$set", new Document("coins", 99999)));
        assertThrows(IllegalStateException.class, () -> paymentConfirmer(mock(RechargeCouponRewardService.class))
                .confirmVerifiedPayment(authority, "TEST-PAY"));
        assertInternalPaymentUntouched(payment);
    }

    @Test
    void verifiedMobileFacadePersistsAnalyticsFlagAndSingleLedgerInRealMongo() {
        Document payment = seedInternalPayment();
        var phone = mock(com.vedicmeet.appserver.payment.PhonePeGatewayClient.class);
        when(phone.statusDetails("TEST-INTERNAL-ORDER")).thenReturn(new com.vedicmeet.appserver.payment.ProviderPaymentStatus(true,
                com.vedicmeet.appserver.payment.PaymentReconciliationService.ReconStatus.SUCCESS, Map.of("state", "COMPLETED", "amount", 10000)));
        var facade = new com.vedicmeet.appserver.payment.VerifiedPaymentConfirmationService(new InternalPaymentOrderReader(mongo),
                new com.vedicmeet.appserver.payment.PaymentProviderVerifier(phone, mock(com.vedicmeet.appserver.payment.PaytmGatewayClient.class),
                        mock(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient.class)), paymentConfirmer(mock(RechargeCouponRewardService.class)));
        assertTrue(facade.mobile("TEST-INTERNAL-ORDER", payment.get("userId"), "REFERENCE", true).success);
        assertTrue(facade.callback("TEST-INTERNAL-ORDER", "REFERENCE", "phonepe").success);
        assertEquals(1, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertTrue(mongo.getCollection(Collections.TRANSACTIONS).find().first().getBoolean("eventQueuedFired"));
        assertEquals(94.75, mongo.getCollection(Collections.USERS).find().first().get("wallet", Number.class).doubleValue());
        verify(phone, times(1)).statusDetails("TEST-INTERNAL-ORDER");
    }

    @Test
    void providerUnderpaymentThroughMobileFacadeLeavesRealMongoUntouched() {
        Document payment = seedInternalPayment();
        var phone = mock(com.vedicmeet.appserver.payment.PhonePeGatewayClient.class);
        when(phone.statusDetails("TEST-INTERNAL-ORDER")).thenReturn(new com.vedicmeet.appserver.payment.ProviderPaymentStatus(true,
                com.vedicmeet.appserver.payment.PaymentReconciliationService.ReconStatus.SUCCESS, Map.of("state", "COMPLETED", "amount", 1)));
        var facade = new com.vedicmeet.appserver.payment.VerifiedPaymentConfirmationService(new InternalPaymentOrderReader(mongo),
                new com.vedicmeet.appserver.payment.PaymentProviderVerifier(phone, mock(com.vedicmeet.appserver.payment.PaytmGatewayClient.class),
                        mock(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient.class)), paymentConfirmer(mock(RechargeCouponRewardService.class)));
        assertThrows(RuntimeException.class, () -> facade.mobile("TEST-INTERNAL-ORDER", payment.get("userId"), "REFERENCE", false));
        assertInternalPaymentUntouched(payment);
    }

    @Test
    void verifiedWebhookUsesRealMongoTransactionAndDuplicateIsWalletNoOp() {
        Document payment=seedWebhookPayment();
        var service=webhookService(payment,false);
        assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.CREDITED,service.confirmPaymentWithWebhook(webhookPayload()).kind());
        assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.ALREADY_PROCESSED,service.confirmPaymentWithWebhook(webhookPayload()).kind());
        assertEquals(94.75,mongo.getCollection(Collections.USERS).find().first().get("wallet",Number.class).doubleValue());
        assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(2,mongo.getCollection(Collections.PAYMENT_WEBHOOKS).countDocuments());
        assertFalse(mongo.getCollection(Collections.TRANSACTIONS).find().first().getBoolean("metaEventFired"));
    }
    @Test
    void webhookLedgerFailureRollsBackStatusAndWalletButKeepsAuditInRealMongo() {
        Document payment=seedWebhookPayment();
        mongo.getDb().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS)
                .append("validator",new Document("test-only-required-marker",new Document("$exists",true)))
                .append("validationLevel","strict").append("validationAction","error"));
        assertThrows(RuntimeException.class,()->webhookService(payment,false).confirmPaymentWithWebhook(webhookPayload()));
        assertInternalPaymentUntouched(payment);
        assertEquals(1,mongo.getCollection(Collections.PAYMENT_WEBHOOKS).countDocuments());
    }
    @Test
    void webhookCannotAuthorizeAnActualMongoRowChangedDuringProviderIo() {
        Document payment=seedWebhookPayment();
        assertThrows(RuntimeException.class,()->webhookService(payment,true).confirmPaymentWithWebhook(webhookPayload()));
        assertInternalPaymentUntouched(payment);assertEquals(1,mongo.getCollection(Collections.PAYMENT_WEBHOOKS).countDocuments());
    }
    private Document seedWebhookPayment() {
        Document payment=seedInternalPayment();payment.put("orderId","order_TEST");payment.put("paymentMethod","razorpay");
        mongo.getCollection(Collections.TRANSACTIONS).replaceOne(new Document("_id",payment.get("_id")),payment);
        return payment;
    }
    private Map<String,Object> webhookPayload() {
        return Map.of("event","payment.captured","payload",Map.of("payment",Map.of("entity",Map.of(
                "id","pay_TEST","order_id","order_TEST","status","captured","captured",true,"amount",10000,"currency","INR"))));
    }
    private com.vedicmeet.appserver.payment.PaymentWebhookService webhookService(Document payment,boolean mutate) {
        var api=mock(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient.class);
        when(api.statusDetails("pay_TEST")).thenAnswer(call->{
            if(mutate)mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",payment.get("_id")),new Document("$set",new Document("coins",99999)));
            return new com.vedicmeet.appserver.payment.ProviderPaymentStatus(true,com.vedicmeet.appserver.payment.PaymentReconciliationService.ReconStatus.SUCCESS,
                    Map.of("id","pay_TEST","order_id","order_TEST","status","captured","captured",true,"amount",10000,"currency","INR"));
        });
        return nativeWebhookService(api);
    }
    private com.vedicmeet.appserver.payment.PaymentWebhookService nativeWebhookService(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient api) {
        return new com.vedicmeet.appserver.payment.PaymentWebhookService(new com.vedicmeet.appserver.payment.MongoWalletGateway(mongo,new com.fasterxml.jackson.databind.ObjectMapper(),
                new com.vedicmeet.appserver.payment.OngoingSessionExtensionService(transactional(new com.vedicmeet.appserver.payment.RechargeExtensionStore(mongo,true),com.vedicmeet.appserver.payment.RechargeExtensionStore.class)),
                transactional(new com.vedicmeet.appserver.payment.PaymentReceiptStore(mongo,"TEST"),com.vedicmeet.appserver.payment.PaymentReceiptStore.class)),
                new MongoTransactionManager(factory),mock(RechargeCouponRewardService.class),new InternalPaymentOrderReader(mongo),
                new com.vedicmeet.appserver.payment.PaymentProviderVerifier(null,null,api));
    }

    private Document seedInternalPayment() {
        ObjectId user = new ObjectId();
        mongo.getCollection(Collections.USERS).insertOne(new Document("_id", user).append("wallet", 10.0));
        // TEST database only: deployment must separately prove legacy order uniqueness before enabling.
        mongo.getCollection(Collections.TRANSACTIONS).createIndex(new Document("orderId", 1),
                new com.mongodb.client.model.IndexOptions().unique(true));
        Document payment = new Document("_id", new ObjectId()).append("userId", user)
                .append("orderId", "TEST-INTERNAL-ORDER").append("status", "INITIATED")
                .append("paymentMethod", "phonepe").append("currency", "INR").append("paidAmount", "100.00").append("coins", 84.75);
        mongo.getCollection(Collections.TRANSACTIONS).insertOne(payment);
        assertEquals(payment.get("_id"), new InternalPaymentOrderReader(mongo).unique("TEST-INTERNAL-ORDER").get("_id"));
        return payment;
    }

    private PaymentConfirmService paymentConfirmer(RechargeCouponRewardService rewards) {
        WalletService wallet = transactional(new WalletService(new MongoWalletStore(mongo,
                mock(OngoingSessionExtensionService.class))), WalletService.class);
        return transactional(new PaymentConfirmService(new PaymentConfirmStore.Mongo(mongo, wallet, rewards)), PaymentConfirmService.class);
    }

    private void assertInternalPaymentUntouched(Document payment) {
        assertEquals("INITIATED", mongo.getCollection(Collections.TRANSACTIONS).find(new Document("_id", payment.get("_id"))).first().getString("status"));
        assertEquals(10.0, mongo.getCollection(Collections.USERS).find(new Document("_id", payment.get("userId"))).first().get("wallet", Number.class).doubleValue());
        assertEquals(0, mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test void paytmNativeMobileCallbackAndReconciliationShareOneCredit() {
        Document payment=seedInternalPayment();payment.put("paymentMethod","paytm");
        mongo.getCollection(Collections.TRANSACTIONS).replaceOne(new Document("_id",payment.get("_id")),payment);
        var paytm=nativePaytmClient();
        doReturn(nativeProviderStatus(nativePaytmProof())).when(paytm).statusDetails("TEST-INTERNAL-ORDER");
        var facade=nativeVerifiedFacade(null,paytm,null);
        assertTrue(facade.mobile("TEST-INTERNAL-ORDER",payment.get("userId"),"TEST-TXN",true).success);
        assertTrue(facade.callback("TEST-INTERNAL-ORDER","TEST-TXN","paytm").success);
        assertTrue(facade.reconciliation("TEST-INTERNAL-ORDER",payment.get("userId").toString(),"TEST-TXN").success);
        assertEquals(94.75,mongo.getCollection(Collections.USERS).find().first().get("wallet",Number.class).doubleValue());
        assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        Document stored=mongo.getCollection(Collections.TRANSACTIONS).find().first();
        assertEquals("COMPLETED",stored.get("status"));assertEquals("TEST-TXN",stored.get("paymentId"));assertEquals(true,stored.get("eventQueuedFired"));
        verify(paytm,times(1)).statusDetails("TEST-INTERNAL-ORDER");
    }
    @Test void paytmNativeRejectsFailedWrongOrderAmountCurrencyAndMerchantProof() {
        Document payment=seedInternalPayment();payment.put("paymentMethod","paytm");
        mongo.getCollection(Collections.TRANSACTIONS).replaceOne(new Document("_id",payment.get("_id")),payment);
        var paytm=nativePaytmClient();
        var proof=new java.util.concurrent.atomic.AtomicReference<Map<String,Object>>();
        doAnswer(c->nativeProviderStatus(proof.get())).when(paytm).statusDetails("TEST-INTERNAL-ORDER");
        var facade=nativeVerifiedFacade(null,paytm,null);
        var changes=List.of(new Document("resultInfo",Map.of("resultStatus","TXN_FAILURE","resultCode","227")),
                new Document("resultInfo",Map.of("resultStatus","TXN_SUCCESS","resultCode","401")),
                new Document("orderId","OTHER-ORDER"),new Document("txnAmount","99.99"),
                new Document("currency","USD"),new Document("mid","OTHER-MERCHANT"));
        for(var change:changes){var body=new java.util.LinkedHashMap<>(nativePaytmProof());body.putAll(change);proof.set(body);
            assertThrows(com.vedicmeet.appserver.payment.InternalPaymentService.Rejected.class,
                    ()->facade.callback("TEST-INTERNAL-ORDER","TEST-TXN","paytm"));
            assertInternalPaymentUntouched(payment);
        }
        verify(paytm,times(changes.size())).statusDetails("TEST-INTERNAL-ORDER");
    }
    @Test void paytmNativeChangedFinancialRowDuringLookupCannotBeCredited() {
        Document payment=seedInternalPayment();payment.put("paymentMethod","paytm");
        mongo.getCollection(Collections.TRANSACTIONS).replaceOne(new Document("_id",payment.get("_id")),payment);
        var paytm=nativePaytmClient();
        doAnswer(c->{
            mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",payment.get("_id")),new Document("$set",new Document("coins",99999)));
            return nativeProviderStatus(nativePaytmProof());
        }).when(paytm).statusDetails("TEST-INTERNAL-ORDER");
        assertThrows(IllegalStateException.class,()->nativeVerifiedFacade(null,paytm,null)
                .mobile("TEST-INTERNAL-ORDER",payment.get("userId"),"TEST-TXN",false));
        assertInternalPaymentUntouched(payment);
        assertEquals(99999,mongo.getCollection(Collections.TRANSACTIONS).find().first().get("coins"));
    }
    @Test void nativePaymentAdmissionRejectsPayerGatewayAndUnsafeIndexesBeforeProviderIo() {
        Document payment=seedInternalPayment();var phone=mock(com.vedicmeet.appserver.payment.PhonePeGatewayClient.class);
        var paytm=mock(com.vedicmeet.appserver.payment.PaytmGatewayClient.class);var api=mock(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient.class);
        var facade=nativeVerifiedFacade(phone,paytm,api);
        assertThrows(com.vedicmeet.appserver.payment.InternalPaymentService.Rejected.class,
                ()->facade.mobile("TEST-INTERNAL-ORDER",new ObjectId(),"TEST-TXN",false));
        assertThrows(com.vedicmeet.appserver.payment.InternalPaymentService.Rejected.class,
                ()->facade.callback("TEST-INTERNAL-ORDER","TEST-TXN","paytm"));
        var transactions=mongo.getCollection(Collections.TRANSACTIONS);transactions.dropIndex("orderId_1");
        assertThrows(com.vedicmeet.appserver.payment.InternalPaymentService.Rejected.class,
                ()->facade.mobile("TEST-INTERNAL-ORDER",payment.get("userId"),"TEST-TXN",false));
        var indexes=List.of(new com.mongodb.client.model.IndexOptions().unique(true).sparse(true).name("native_sparse"),
                new com.mongodb.client.model.IndexOptions().unique(true).partialFilterExpression(new Document("status","INITIATED")).name("native_partial"),
                new com.mongodb.client.model.IndexOptions().unique(true).collation(com.mongodb.client.model.Collation.builder().locale("en").build()).name("native_collation"));
        for(var index:indexes){transactions.createIndex(new Document("orderId",1),index);
            assertThrows(com.vedicmeet.appserver.payment.InternalPaymentService.Rejected.class,
                    ()->facade.mobile("TEST-INTERNAL-ORDER",payment.get("userId"),"TEST-TXN",false));
            transactions.dropIndex(index.getName());
        }
        verifyNoInteractions(phone,paytm,api);assertInternalPaymentUntouched(payment);
    }
    @Test void razorpayNativeMobileAndWebhookRaceCommitExactlyOneWalletCredit() throws Exception {
        Document payment=seedWebhookPayment();var api=mock(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient.class);
        var arrived=new CountDownLatch(2);
        when(api.statusDetails("pay_TEST")).thenAnswer(c->{arrived.countDown();assertTrue(arrived.await(15,TimeUnit.SECONDS));
            return nativeProviderStatus(Map.of("id","pay_TEST","order_id","order_TEST","status","captured","captured",true,"amount",10000,"currency","INR"));});
        var facade=nativeVerifiedFacade(null,null,api);var webhook=nativeWebhookService(api);var pool=Executors.newFixedThreadPool(2);
        try {
            Callable<Object> mobile=()->{try{return facade.mobile("order_TEST",payment.get("userId"),"pay_TEST",false);}catch(RuntimeException failure){assertTrue(nativePaymentConflict(failure));return null;}};
            Callable<Object> capture=()->{try{return webhook.confirmPaymentWithWebhook(webhookPayload());}catch(RuntimeException failure){assertTrue(nativePaymentConflict(failure));return null;}};
            var a=pool.submit(mobile);var b=pool.submit(capture);a.get(30,TimeUnit.SECONDS);b.get(30,TimeUnit.SECONDS);
            assertEquals(94.75,mongo.getCollection(Collections.USERS).find().first().get("wallet",Number.class).doubleValue());
            assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            assertEquals("COMPLETED",mongo.getCollection(Collections.TRANSACTIONS).find().first().get("status"));
            assertTrue(facade.mobile("order_TEST",payment.get("userId"),"pay_TEST",false).success);
            assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.ALREADY_PROCESSED,webhook.confirmPaymentWithWebhook(webhookPayload()).kind());
            assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());verify(api,times(2)).statusDetails("pay_TEST");
        }finally{pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void razorpayNativeLateEventsCannotDowngradeCompletionOrReopenFailure() {
        Document paid=seedWebhookPayment();var api=mock(com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient.class);
        when(api.statusDetails("pay_TEST")).thenReturn(nativeProviderStatus(Map.of("id","pay_TEST","order_id","order_TEST","status","captured","captured",true,"amount",10000,"currency","INR")));
        var service=nativeWebhookService(api);
        assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.CREDITED,service.confirmPaymentWithWebhook(webhookPayload()).kind());
        assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.ALREADY_PROCESSED,
                service.confirmPaymentWithWebhook(nativeRazorpayEvent("order_TEST","pay_TEST",false)).kind());
        Document failed=seedInternalPayment();failed.put("orderId","order_FAILEDNATIVE");failed.put("paymentMethod","razorpay");
        mongo.getCollection(Collections.TRANSACTIONS).replaceOne(new Document("_id",failed.get("_id")),failed);
        assertThrows(IllegalArgumentException.class,()->service.confirmPaymentWithWebhook(nativeRazorpayEvent("order_FAILED_NATIVE","pay_FAILED_NATIVE",false)));
        assertEquals("INITIATED",mongo.getCollection(Collections.TRANSACTIONS).find(new Document("_id",failed.get("_id"))).first().get("status"));
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments(new Document("userId",failed.get("userId"))));
        assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.FAILED,
                service.confirmPaymentWithWebhook(nativeRazorpayEvent("order_FAILEDNATIVE","pay_FAILEDNATIVE",false)).kind());
        assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.ALREADY_PROCESSED,
                service.confirmPaymentWithWebhook(nativeRazorpayEvent("order_FAILEDNATIVE","pay_FAILEDNATIVE",true)).kind());
        assertEquals("COMPLETED",mongo.getCollection(Collections.TRANSACTIONS).find(new Document("_id",paid.get("_id"))).first().get("status"));
        assertEquals("FAILED",mongo.getCollection(Collections.TRANSACTIONS).find(new Document("_id",failed.get("_id"))).first().get("status"));
        assertEquals(94.75,mongo.getCollection(Collections.USERS).find(new Document("_id",paid.get("userId"))).first().get("wallet",Number.class).doubleValue());
        assertEquals(10d,mongo.getCollection(Collections.USERS).find(new Document("_id",failed.get("userId"))).first().get("wallet",Number.class).doubleValue());
        assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());verify(api,times(1)).statusDetails("pay_TEST");verifyNoMoreInteractions(api);
    }
    private com.vedicmeet.appserver.payment.VerifiedPaymentConfirmationService nativeVerifiedFacade(
            com.vedicmeet.appserver.payment.PhonePeGatewayClient phone,com.vedicmeet.appserver.payment.PaytmGatewayClient paytm,
            com.vedicmeet.appserver.payment.RazorpayPaymentStatusClient api){
        return new com.vedicmeet.appserver.payment.VerifiedPaymentConfirmationService(new InternalPaymentOrderReader(mongo),
                new com.vedicmeet.appserver.payment.PaymentProviderVerifier(phone,paytm,api),paymentConfirmer(mock(RechargeCouponRewardService.class)));
    }
    private com.vedicmeet.appserver.payment.PaytmGatewayClient nativePaytmClient(){
        // Merchant comparison is REAL. Only statusDetails is stubbed; disabled/mock transport cannot issue HTTP.
        return spy(new com.vedicmeet.appserver.payment.PaytmGatewayClient(mock(com.vedicmeet.appserver.payment.PaymentHttpTransport.class),
                new com.fasterxml.jackson.databind.ObjectMapper(),false,"TEST-MERCHANT","","","",""));
    }
    private Map<String,Object> nativePaytmProof(){return Map.of("resultInfo",Map.of("resultStatus","TXN_SUCCESS","resultCode","01"),
            "orderId","TEST-INTERNAL-ORDER","txnAmount","100.00","mid","TEST-MERCHANT","currency","INR");}
    private com.vedicmeet.appserver.payment.ProviderPaymentStatus nativeProviderStatus(Map<String,Object> body){
        return new com.vedicmeet.appserver.payment.ProviderPaymentStatus(true,com.vedicmeet.appserver.payment.PaymentReconciliationService.ReconStatus.SUCCESS,body);
    }
    private Map<String,Object> nativeRazorpayEvent(String order,String payment,boolean captured){return Map.of("event",captured?"payment.captured":"payment.failed",
            "payload",Map.of("payment",Map.of("entity",Map.of("id",payment,"order_id",order,"status",captured?"captured":"failed","captured",captured,"amount",10000,"currency","INR"))));}
    private boolean nativePaymentConflict(Throwable failure){for(Throwable cause=failure;cause!=null;cause=cause.getCause())
        if(cause instanceof com.mongodb.MongoException mongoFailure)return mongoFailure.hasErrorLabel("TransientTransactionError")&&!mongoFailure.hasErrorLabel("UnknownTransactionCommitResult");return false;}

    @Test
    void botTicketDuplicateAdmissionsHaveOneRealMongoWinnerAndCounter() throws Exception {
        SupportBotTicketStore store = transactional(new SupportBotTicketStore(mongo), SupportBotTicketStore.class);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch start = new CountDownLatch(1); List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < 12; i++) jobs.add(pool.submit(() -> {
                start.await();
                try { store.admit(botCandidate()); }
                catch (RuntimeException conflict) {
                    Throwable cause = conflict; while (cause != null && !(cause instanceof com.mongodb.MongoException)) cause = cause.getCause();
                    assertTrue(cause instanceof com.mongodb.MongoException e && e.hasErrorLabel("TransientTransactionError"));
                }
                return null;
            }));
            start.countDown(); for (Future<?> job : jobs) job.get(30, TimeUnit.SECONDS);
            assertTrue(store.admit(botCandidate()).existing());
            assertEquals(1, mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).countDocuments());
            assertEquals(1, mongo.getCollection(Collections.JAVA_SUPPORT_TICKET_CLAIMS).find(new Document("_id", "ticket-number")).first().get("sequence", Number.class).longValue());
        } finally { pool.shutdownNow(); }
    }
    @Test
    void botTicketTerminalOldTicketAllowsNewClaimWithoutDeletingHistory() {
        SupportBotTicketStore store = transactional(new SupportBotTicketStore(mongo), SupportBotTicketStore.class);
        var first = store.admit(botCandidate());
        mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).updateOne(new Document("_id", first.ticket().get("_id")), new Document("$set", new Document("status", "completed")));
        var second = store.admit(botCandidate());
        assertFalse(second.existing()); assertNotEquals(first.ticket().get("_id"), second.ticket().get("_id"));
        assertEquals("#QUERY_2", second.ticket().get("ticketNumber")); assertEquals(2, mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).countDocuments());
    }
    @Test
    void botTicketInsertFailureRollsBackClaimAndDisplayCounter() {
        mongo.getDb().runCommand(new Document("collMod", Collections.CUSTOMER_SUPPORT_QUERIES)
                .append("validator", new Document("test-only-required-marker", new Document("$exists", true))).append("validationLevel", "strict").append("validationAction", "error"));
        SupportBotTicketStore store = transactional(new SupportBotTicketStore(mongo), SupportBotTicketStore.class);
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class, () -> store.admit(botCandidate())));
        assertEquals(0, mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES).countDocuments());
        assertEquals(0, mongo.getCollection(Collections.JAVA_SUPPORT_TICKET_CLAIMS).countDocuments());
    }
    @Test
    void callBotOptionsDoNotLeakAnotherAccountsSessionThroughModeOr() {
        ObjectId owner = new ObjectId(), other = new ObjectId(), consultant = new ObjectId();
        Document mine = row(owner, consultant, "completed"), theirs = row(other, consultant, "completed");
        mine.put("session_info", new Document("mode", "audio")); theirs.put("session_info", new Document("mode", "audio"));
        mongo.getCollection(Collections.WAITLISTS).insertMany(List.of(mine, theirs));
        SupportBotStore store = new SupportBotStore(mongo);
        var reads = new SupportBotReadsService(store, new com.vedicmeet.appserver.config.AppConstants("test", "test"));
        var options = new SupportBotChecks(store, reads, "en-US", "UTC").options("CALL_DURATION_MISMATCH", owner);
        assertEquals(1, options.size()); assertEquals(mine.getObjectId("_id").toHexString(), options.get(0).get("id"));
    }
    private Document botCandidate() {
        Date now = new Date();
        return new Document("_id", new ObjectId()).append("dedupeKey", "TEST-USER:TEST-QUERY:general").append("status", "open")
                .append("userType", "user").append("supportType", "QUERY").append("createdAt", now).append("updatedAt", now).append("threadId", "");
    }

    @Test void rechargeReceiptFailureRollsBackWalletLedgerAndDurationWithoutRedisMutation(){
        try(var f=seedRecharge(new ObjectId())){
            long ttl=redis.getExpire(f.room()+":duration",TimeUnit.MILLISECONDS);
            mongo.getDb().runCommand(new Document("collMod",Collections.JAVA_RECHARGE_EXTENSIONS).append("validator",new Document("test-only-marker",new Document("$exists",true))).append("validationLevel","strict").append("validationAction","error"));
            assertThrows(RuntimeException.class,()->rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100)));
            assertEquals(100.0,mongo.getCollection(Collections.USERS).find(new Document("_id",f.user())).first().get("wallet",Number.class).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(300.0,rechargeRow(f).get("requested_time",Number.class).doubleValue());
            assertEquals("PENDING",rechargeTimer(f).get("status"));assertTrue(redis.getExpire(f.room()+":duration",TimeUnit.MILLISECONDS)<=ttl);
        }
    }
    @Test void rechargeCommitsBaseDurationOnceAndBonusOnlyToWalletThenSynchronizesAbsoluteClock(){
        try(var f=seedRecharge(new ObjectId())){
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100).append("extraCoins",5));
            assertEquals(205.0,mongo.getCollection(Collections.USERS).find(new Document("_id",f.user())).first().get("wallet",Number.class).doubleValue());
            assertEquals(300+6000.0/13,rechargeRow(f).get("requested_time",Number.class).doubleValue(),1e-9);
            assertEquals(200.0,rechargeRow(f).get("session_info",Document.class).get("holdAmount",Number.class).doubleValue());
            var store=rechargeStore(true);Document ledger=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find().first();
            long added=new org.springframework.transaction.support.TransactionTemplate(new MongoTransactionManager(factory)).execute(s->store.stage(ledger.get("_id"),f.user(),100));
            assertEquals(Math.round(6000.0/13*1000),added);assertEquals(1,mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).countDocuments());
            assertEquals("RECHARGE_PENDING",rechargeTimer(f).get("status"));assertEquals("ARM",redis.opsForHash().get(rechargeMeta(f),"action"));
            new RechargeExtensionWorker(store,new RechargeClockRepository(redis)).poll();assertEquals("PENDING",rechargeTimer(f).get("status"));
            assertEquals("APPLIED",mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).find().first().get("status"));
            long expected=f.anchor()+added-System.currentTimeMillis(),ttl=redis.getExpire(f.room()+":duration",TimeUnit.MILLISECONDS);assertTrue(Math.abs(expected-ttl)<150);
        }
    }
    @Test void rechargeRedisSuccessBeforeCheckpointReplaysWithoutAddingTime(){
        try(var f=seedRecharge(new ObjectId())){
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));var store=rechargeStore(true);Document lease=store.claim();
            var plan=store.prepare(lease);var clock=new RechargeClockRepository(redis);assertEquals(RechargeClockRepository.Result.APPLIED,clock.apply(plan));
            long first=redis.getExpire(f.room()+":duration",TimeUnit.MILLISECONDS);assertEquals(RechargeClockRepository.Result.REUSED,clock.apply(plan));
            long second=redis.getExpire(f.room()+":duration",TimeUnit.MILLISECONDS);assertTrue(second<=first);store.applied(lease,plan,false);
            assertEquals("PENDING",rechargeTimer(f).get("status"));
        }
    }
    @Test void rechargeNaturalKeyExpiryRecoversOnlyOriginalDeadlineNotAnotherDuration(){
        try(var f=seedRecharge(new ObjectId())){
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));var store=rechargeStore(true);var lease=store.claim();var plan=store.prepare(lease);
            redis.delete(f.room()+":duration");assertEquals(RechargeClockRepository.Result.APPLIED,new RechargeClockRepository(redis).apply(plan));
            assertTrue(Math.abs(redis.getExpire(f.room()+":duration",TimeUnit.MILLISECONDS)-(plan.dueMillis()-System.currentTimeMillis()))<150);
        }
    }
    @Test void rechargeCannotRestoreRetiredOrTerminalAttempt(){
        try(var f=seedRecharge(new ObjectId())){
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));var store=rechargeStore(true);var plan=store.prepare(store.claim());
            redis.opsForHash().put(f.room(),"terminalState","RESERVED");assertEquals(RechargeClockRepository.Result.SUPERSEDED,new RechargeClockRepository(redis).apply(plan));
            assertEquals("ARM",redis.opsForHash().get(rechargeMeta(f),"action"));
        }
    }
    @Test void acceptedScheduledRejoinCanExtendButChangedRejoinCannotReusePlan(){
        try(var f=seedRecharge(new ObjectId())){
            String id="SESSION_REJOIN:"+"a".repeat(64);mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",new ObjectId(f.room())),new Document("$set",new Document("session_info.scheduledRejoin",new Document("id",id).append("state","ACCEPTED"))));
            mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(new Document("_id","CALL_TIMEOUT:"+f.room()),new Document("$set",new Document("rejoinId",id)));
            redis.opsForHash().putAll(f.room(),Map.of("rejoinId",id,"rejoinState","ACCEPTED"));
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));var store=rechargeStore(true);var plan=store.prepare(store.claim());var clock=new RechargeClockRepository(redis);
            assertEquals(id,plan.rejoinId());assertEquals(RechargeClockRepository.Result.APPLIED,clock.apply(plan));redis.opsForHash().put(f.room(),"rejoinState","ENDED");assertEquals(RechargeClockRepository.Result.SUPERSEDED,clock.apply(plan));
        }
    }
    @Test void missingRuntimeCannotBeMistakenForACompletedRecharge(){
        try(var f=seedRecharge(new ObjectId())){
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));redis.delete(f.room());
            new RechargeExtensionWorker(rechargeStore(true),new RechargeClockRepository(redis)).poll();
            assertEquals("REVIEW_REQUIRED",mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).find().first().get("status"));assertEquals("RECHARGE_PENDING",rechargeTimer(f).get("status"));
        }
    }
    @Test void rechargeCannotShortenAnUnknownNewerClockOrRepairPersistentKey(){
        try(var f=seedRecharge(new ObjectId())){
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));var store=rechargeStore(true);var plan=store.prepare(store.claim());var clock=new RechargeClockRepository(redis);
            redis.opsForValue().set(f.room()+":duration","pending",java.time.Duration.ofHours(24));assertEquals(RechargeClockRepository.Result.CONFLICT,clock.apply(plan));
            redis.opsForValue().set(f.room()+":duration","pending");assertEquals(RechargeClockRepository.Result.CONFLICT,clock.apply(plan));assertEquals(-1,redis.getExpire(f.room()+":duration"));
        }
    }
    @Test void newerRechargeSequenceWinsAndDelayedOlderPlanCannotAddOrShortenTime(){
        try(var f=seedRecharge(new ObjectId())){
            var wallet=rechargeWallet(true);var store=rechargeStore(true);var clock=new RechargeClockRepository(redis);
            wallet.creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));Document first=store.claim();var old=store.prepare(first);
            wallet.creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",50));var latest=store.prepare(first);
            assertEquals(2,latest.sequence());assertEquals(RechargeClockRepository.Result.APPLIED,clock.apply(latest));
            assertEquals(RechargeClockRepository.Result.AHEAD,clock.apply(old));assertThrows(RechargeExtensionStore.RetryLater.class,()->store.applied(first,old,false));
            store.applied(first,latest,false);new RechargeExtensionWorker(store,clock).poll();assertEquals(2,mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).countDocuments(new Document("status","APPLIED")));
        }
    }
    @Test void concurrentCreditsAccumulateWithRealTransactionConflictsAndNoLostDuration()throws Exception{
        try(var f=seedRecharge(new ObjectId())){
            var wallet=rechargeWallet(true);var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
            try{List<Future<?>> futures=new ArrayList<>();for(int i=0;i<2;i++)futures.add(pool.submit(()->{start.await();
                for(int attempt=0;;attempt++){try{wallet.creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",10));return null;}
                    catch(RuntimeException failure){boolean conflict=false;for(Throwable cause=failure;cause!=null;cause=cause.getCause())if(cause instanceof com.mongodb.MongoException e&&(e.hasErrorLabel("TransientTransactionError")||e.getCode()==112))conflict=true;
                        if(!conflict||attempt>=19)throw failure;}}
            }));start.countDown();for(var future:futures)future.get(20,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
            assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(120.0,mongo.getCollection(Collections.USERS).find(new Document("_id",f.user())).first().get("wallet",Number.class).doubleValue());
            assertEquals(300+1200.0/13,rechargeRow(f).get("requested_time",Number.class).doubleValue(),1e-9);assertEquals(2L,rechargeTimer(f).get("rechargeSequence",Number.class).longValue());
            new RechargeExtensionWorker(rechargeStore(true),new RechargeClockRepository(redis)).poll();assertEquals("PENDING",rechargeTimer(f).get("status"));
        }
    }
    @Test void disabledRechargeFeatureCannotCommitJavaCallCreditWithoutExtension(){
        try(var f=seedRecharge(new ObjectId())){assertThrows(RuntimeException.class,()->rechargeWallet(false).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100)));
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).countDocuments());assertEquals(300.0,rechargeRow(f).get("requested_time",Number.class).doubleValue());}
    }
    @Test void pendingRechargeInvalidatesAnActualOldTimeoutLeaseBeforeAnyRedisRead(){
        try(var f=seedRecharge(new ObjectId())){
            mongo.getCollection(Collections.JAVA_CALL_TIMERS).updateOne(new Document("_id","CALL_TIMEOUT:"+f.room()),new Document("$set",new Document("status","RUNNING").append("claimToken","OLD")));
            var old=new JavaCallTimerService.ClaimedTimer("CALL_TIMEOUT:"+f.room(),JavaCallTimerService.Type.CALL_TIMEOUT,f.room(),f.user().toHexString(),f.consultant().toHexString(),"call",1,"G","OLD","A",new Date(f.anchor()));
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));var clocks=mock(TimerWriteService.class);
            assertFalse(new JavaCallTimerService(mongo,clocks).canExecute(old));verifyNoInteractions(clocks);
            assertEquals("RECHARGE_PENDING",rechargeTimer(f).get("status"));assertFalse(rechargeTimer(f).containsKey("claimToken"));
        }
    }
    @Test void webhookProducerStagesSameRechargeInItsFinancialTransaction(){
        Document payment=seedWebhookPayment();try(var f=seedRecharge(payment.getObjectId("userId"))){
            assertEquals(com.vedicmeet.appserver.payment.WebhookResult.Kind.CREDITED,webhookService(payment,false).confirmPaymentWithWebhook(webhookPayload()).kind());
            assertEquals(1,mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).countDocuments());assertEquals("RECHARGE_PENDING",rechargeTimer(f).get("status"));
            assertEquals(300+84.75*60/13,rechargeRow(f).get("requested_time",Number.class).doubleValue(),1e-9);
        }
    }
    @Test void staleSettlementQuoteCannotCompleteAfterRechargeAndDoesNotLoseMoney(){
        try(var f=seedRecharge(new ObjectId())){
            Document original=rechargeRow(f);var proof=CallCompletionEvidence.from(original,new Date());
            rechargeWallet(true).creditAndDebitOnWallet("user","credit",new Document("userId",f.user()).append("coins",100));
            var store=transactional(new MongoRedisCallCompletionStore(mongo,redis,null,null,null,null),CallCompletionStore.class);
            assertThrows(CallCompletionStore.StaleQuote.class,()->store.claimBoundAndApply(f.room(),f.user().toHexString(),f.consultant().toHexString(),"completed","user",
                    new CallCompletionStore.Amounts(10,4,6,-10,0,0,"PRIVATE",60),original,new Document(),new Document(),new CallCompletionStore.CompletionPolicy(false,false,null),proof));
            assertEquals("progress",rechargeRow(f).get("status"));assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        }
    }
    @Test void clockPlanAlreadyExpiredCannotResurrectAClock(){
        try(var f=seedRecharge(new ObjectId())){
            redis.delete(f.room()+":duration");long anchor=System.currentTimeMillis()-20_000;
            var p=new RechargeClockPlan(f.room(),f.user().toHexString(),f.consultant().toHexString(),"A",null,"G",1,1,0,"GROUP",anchor,1000,anchor+1000);
            assertEquals(RechargeClockRepository.Result.EXPIRED,new RechargeClockRepository(redis).apply(p));assertFalse(Boolean.TRUE.equals(redis.hasKey(f.room()+":duration")));
        }
    }
    private RechargeExtensionStore rechargeStore(boolean enabled){return transactional(new RechargeExtensionStore(mongo,enabled),RechargeExtensionStore.class);}
    private WalletService rechargeWallet(boolean enabled){return transactional(new WalletService(new MongoWalletStore(mongo,new OngoingSessionExtensionService(rechargeStore(enabled)))),WalletService.class);}
    private Document rechargeRow(RechargeFixture f){return mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(f.room()))).first();}
    private Document rechargeTimer(RechargeFixture f){return mongo.getCollection(Collections.JAVA_CALL_TIMERS).find(new Document("_id","CALL_TIMEOUT:"+f.room())).first();}
    private static String rechargeMeta(RechargeFixture f){return "java:timer-revision:"+f.room()+":duration";}
    private RechargeFixture seedRecharge(ObjectId user){
        ObjectId consultant=new ObjectId();String room=new ObjectId().toHexString();long anchor=System.currentTimeMillis()+120_000;
        if(mongo.getCollection(Collections.USERS).find(new Document("_id",user)).first()==null)mongo.getCollection(Collections.USERS).insertOne(new Document("_id",user).append("wallet",100.0));
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",consultant).append("wallet",0.0).append("price",new Document("default",13.0).append("platformShare",60)));
        mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id",new ObjectId(room)).append("user_id",user.toHexString()).append("consultant_id",consultant.toHexString())
                .append("status","progress").append("used_for","private_call").append("requested_time",300.0).append("timeLap",new Document("startTime",new Date(System.currentTimeMillis()-1000)))
                .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("holdAmount",100.0).append("price",13.0)));
        mongo.getCollection(Collections.JAVA_CALL_TIMERS).insertOne(new Document("_id","CALL_TIMEOUT:"+room).append("type","CALL_TIMEOUT").append("owner","java").append("status","PENDING")
                .append("roomId",room).append("userId",user.toHexString()).append("consultantId",consultant.toHexString()).append("attemptId","A").append("generation","G").append("revision",1L).append("dueAt",new Date(anchor)));
        redis.opsForHash().putAll(room,Map.of("owner","java","status","accepted","attemptId","A","userId",user.toHexString(),"consultantId",consultant.toHexString()));
        redis.opsForValue().set(room+":duration","pending",java.time.Duration.ofMillis(Math.max(1,anchor-System.currentTimeMillis())));
        redis.opsForHash().putAll("java:timer-revision:"+room+":duration",Map.of("revision","1","action","ARM"));return new RechargeFixture(user,consultant,room,anchor);
    }
    private record RechargeFixture(ObjectId user,ObjectId consultant,String room,long anchor) implements AutoCloseable {
        @Override public void close(){redis.delete(List.of(room,room+":duration","java:timer-revision:"+room+":duration",CallAcceptanceEvidence.retirementKey(room,"A")));}
    }

    @Test void receiptStagingFailureRollsBackCapturedStatusWalletLedgerAndRechargeWork(){
        Document payment=seedWebhookPayment();mongo.getDb().runCommand(new Document("collMod",Collections.JAVA_PAYMENT_RECEIPTS)
                .append("validator",new Document("test-only-marker",new Document("$exists",true))).append("validationLevel","strict").append("validationAction","error"));
        assertThrows(RuntimeException.class,()->webhookService(payment,false).confirmPaymentWithWebhook(webhookPayload()));assertInternalPaymentUntouched(payment);
        assertEquals(0,mongo.getCollection(Collections.JAVA_RECHARGE_EXTENSIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).countDocuments());assertEquals(1,mongo.getCollection(Collections.PAYMENT_WEBHOOKS).countDocuments());
    }
    @Test void capturedDuplicateStagesOnlyOneReceiptAndRequiresNoCounterBeforeCredit(){
        Document payment=seedWebhookPayment();var service=webhookService(payment,false);service.confirmPaymentWithWebhook(webhookPayload());service.confirmPaymentWithWebhook(webhookPayload());
        assertEquals(1,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).countDocuments());
        assertEquals(94.75,mongo.getCollection(Collections.USERS).find(new Document("_id",payment.get("userId"))).first().get("wallet",Number.class).doubleValue());
    }
    @Test void receiptCounterAndFinalPayloadRollbackTogetherWithoutUndoingCommittedPayment(){
        seedReceiptWork("ROLLBACK");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);
        mongo.getDb().runCommand(new Document("collMod",Collections.JAVA_PAYMENT_RECEIPTS).append("validator",new Document("payload",new Document("$exists",false))).append("validationLevel","strict").append("validationAction","error"));
        assertThrows(RuntimeException.class,()->store.prepare(lease));assertEquals(5000L,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).find(new Document("_id",PaymentReceiptStore.COUNTER)).first().getLong("lastValue"));
        assertEquals(0,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).countDocuments(new Document("_id",new Document("$regex","^NUMBER:"))));
        Document current=mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).find().first();assertFalse(current.containsKey("payload"));assertEquals("COMPLETED",mongo.getCollection(Collections.TRANSACTIONS).find().first().get("status"));
    }
    @Test void twoChannelsReuseOneDurableReceiptNumber(){
        seedReceiptWork("CHANNELS");seedReceiptCounter();var store=receiptStore();var email=store.prepare(store.claim(PaymentReceiptPlan.Channel.EMAIL));var clever=store.prepare(store.claim(PaymentReceiptPlan.Channel.CLEVERTAP));
        assertEquals("VM-INV265001",email.payload().get("INVOICE"));assertEquals(email.payload().get("INVOICE"),clever.payload().get("INVOICE"));assertEquals(5001L,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).find(new Document("_id",PaymentReceiptStore.COUNTER)).first().getLong("lastValue"));
    }
    @Test void concurrentReceiptsHaveDifferentCounterNumbersWithRealMongoConflicts()throws Exception{
        seedReceiptWork("FIRST");seedReceiptWork("SECOND");seedReceiptCounter();var store=receiptStore();Document a=store.claim(PaymentReceiptPlan.Channel.EMAIL),b=store.claim(PaymentReceiptPlan.Channel.EMAIL);assertNotEquals(a.get("_id"),b.get("_id"));
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{List<Future<String>> jobs=new ArrayList<>();for(Document lease:List.of(a,b))jobs.add(pool.submit(()->{start.await();for(int i=0;;i++)try{return store.prepare(lease).payload().getString("INVOICE");}catch(RuntimeException failure){boolean conflict=false;
            for(Throwable cause=failure;cause!=null;cause=cause.getCause())if(cause instanceof com.mongodb.MongoException e&&(e.hasErrorLabel("TransientTransactionError")||e.getCode()==112))conflict=true;if(!conflict||i>=19)throw failure;}}));
            start.countDown();assertNotEquals(jobs.get(0).get(20,TimeUnit.SECONDS),jobs.get(1).get(20,TimeUnit.SECONDS));assertEquals(5002L,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).find(new Document("_id",PaymentReceiptStore.COUNTER)).first().getLong("lastValue"));
        }finally{pool.shutdownNow();}
    }
    @Test void changedRecipientAfterNumberAllocationCannotEnterSending(){
        ObjectId user=seedReceiptWork("RECIPIENT");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var plan=store.prepare(lease);
        mongo.getCollection(Collections.USERS).updateOne(new Document("_id",user),new Document("$set",new Document("details.email","different@example.invalid")));
        assertThrows(PaymentReceiptStore.Review.class,()->store.begin(lease,plan));assertEquals("RUNNING",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));assertFalse(mongo.getCollection(Collections.TRANSACTIONS).find().first().containsKey("__v"));
    }
    @Test void staleReceiptLeaseCannotDispatchAfterAnotherWorkerReclaimsIt(){
        seedReceiptWork("LEASE");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var plan=store.prepare(lease);
        mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(new Document("_id",lease.get("_id")),new Document("$set",new Document("deliveries.email.leaseUntil",new Date(0))));
        Document replacement=store.claim(PaymentReceiptPlan.Channel.EMAIL);assertNotNull(replacement);assertThrows(PaymentReceiptStore.Retry.class,()->store.begin(lease,plan));assertEquals("RUNNING",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));
    }
    @Test void revokedCounterCannotDispatchAlreadyNumberedReceipt(){
        seedReceiptWork("REVOKED");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var plan=store.prepare(lease);
        mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(new Document("_id",PaymentReceiptStore.COUNTER),new Document("$set",new Document("approved",false)));
        assertThrows(PaymentReceiptStore.Review.class,()->store.begin(lease,plan));assertEquals("RUNNING",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));assertFalse(mongo.getCollection(Collections.TRANSACTIONS).find().first().containsKey("__v"));
    }
    @Test void accidentalCounterResetCannotReuseAJavaIssuedInvoiceNumber(){
        seedReceiptWork("SERIALFIRST");seedReceiptCounter();var store=receiptStore();Document firstLease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var first=store.prepare(firstLease);
        mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(new Document("_id",PaymentReceiptStore.COUNTER),new Document("$set",new Document("lastValue",5000L)));
        seedReceiptWork("SERIALSECOND");Document second=store.claim(PaymentReceiptPlan.Channel.EMAIL);assertNotNull(second);assertNotEquals(firstLease.get("_id"),second.get("_id"));
        assertThrows(PaymentReceiptStore.Review.class,()->store.prepare(second));assertFalse(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).find(new Document("_id",second.get("_id"))).first().containsKey("payload"));
        assertEquals(first.id(),mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).find(new Document("_id","NUMBER:"+first.payload().getString("INVOICE"))).first().get("receiptId"));
        assertEquals(5000L,mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).find(new Document("_id",PaymentReceiptStore.COUNTER)).first().getLong("lastValue"));
    }
    @Test void reassignedNumberReservationCannotDispatchAnotherReceiptsInvoice(){
        seedReceiptWork("SERIALOWNER");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var plan=store.prepare(lease);
        mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).updateOne(new Document("_id","NUMBER:"+plan.payload().getString("INVOICE")),new Document("$set",new Document("receiptId","different-receipt")));
        assertThrows(PaymentReceiptStore.Review.class,()->store.begin(lease,plan));assertEquals("RUNNING",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));assertFalse(mongo.getCollection(Collections.TRANSACTIONS).find().first().containsKey("__v"));
    }
    @Test void abandonedSendingIsReviewNotRunnableAndDoesNotRecreditMoney(){
        seedReceiptWork("UNKNOWN");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var plan=store.prepare(lease);store.begin(lease,plan);
        assertNull(store.claim(PaymentReceiptPlan.Channel.EMAIL));mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).updateOne(new Document("_id",lease.get("_id")),new Document("$set",new Document("deliveries.email.dispatchAt",new Date(0))));
        store.recoverAmbiguous(PaymentReceiptPlan.Channel.EMAIL);assertEquals("REVIEW_REQUIRED",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));assertNull(store.claim(PaymentReceiptPlan.Channel.EMAIL));assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void transportFailureReviewsOnlyThatChannelWithRealSendingState(){
        seedReceiptWork("TRANSPORT");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var transport=mock(PaymentReceiptDelivery.class);
        when(transport.prepare(any())).thenAnswer(c->new PaymentReceiptDelivery.Prepared(c.getArgument(0),"test-html"));doThrow(new IllegalStateException("test-only-provider-text")).when(transport).send(any());
        new PaymentReceiptWorker(store,transport).process(lease);assertEquals("REVIEW_REQUIRED",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));assertEquals("PENDING",receiptChannel(PaymentReceiptPlan.Channel.CLEVERTAP).get("status"));assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void sendingReservationRollsBackFinancialVersionFencesWhenReceiptWriteFails(){
        seedReceiptWork("DISPATCH");seedReceiptCounter();var store=receiptStore();Document lease=store.claim(PaymentReceiptPlan.Channel.EMAIL);var plan=store.prepare(lease);
        mongo.getDb().runCommand(new Document("collMod",Collections.JAVA_PAYMENT_RECEIPTS).append("validator",new Document("deliveries.email.status",new Document("$ne","SENDING"))).append("validationLevel","strict").append("validationAction","error"));
        assertThrows(RuntimeException.class,()->store.begin(lease,plan));assertEquals("RUNNING",receiptChannel(PaymentReceiptPlan.Channel.EMAIL).get("status"));assertFalse(mongo.getCollection(Collections.TRANSACTIONS).find().first().containsKey("__v"));assertFalse(mongo.getCollection(Collections.WALLET_TRANSACTIONS).find().first().containsKey("__v"));assertFalse(mongo.getCollection(Collections.USERS).find().first().containsKey("__v"));assertFalse(mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).find(new Document("_id",PaymentReceiptStore.COUNTER)).first().containsKey("dispatchVersion"));
    }
    private Document receiptChannel(PaymentReceiptPlan.Channel c){return mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPTS).find().first().get("deliveries",Document.class).get(c.name().toLowerCase(java.util.Locale.ROOT),Document.class);}
    private PaymentReceiptStore receiptStore(){return transactional(new PaymentReceiptStore(mongo,"TEST"),PaymentReceiptStore.class);}
    private void seedReceiptCounter(){mongo.getCollection(Collections.JAVA_PAYMENT_RECEIPT_COUNTERS).insertOne(new Document("_id",PaymentReceiptStore.COUNTER).append("owner","java").append("policy",PaymentReceiptStore.POLICY).append("approved",true).append("generation","TEST").append("lastValue",5000L));}
    /** Synthetic completed payment + ledger for delivery/counter tests, NOT a simulated gateway proof. */
    private ObjectId seedReceiptWork(String suffix){
        ObjectId user=new ObjectId(),id=new ObjectId(),ledger=new ObjectId();Document customer=new Document("_id",user).append("wallet",84.75).append("status",true).append("name","Test Buyer").append("details",new Document("phone","7000000001").append("phonePrefix","91").append("email","buyer@example.invalid").append("state","Delhi"));
        Document payment=new Document("_id",id).append("userId",user).append("orderId","order_"+suffix).append("paymentId","pay_"+suffix).append("paymentMethod","razorpay").append("paidAmount",100.0).append("coins",84.75).append("currency","INR").append("status","COMPLETED").append("updatedAt",Date.from(java.time.Instant.parse("2026-11-14T12:00:00Z")));
        mongo.getCollection(Collections.USERS).insertOne(customer);mongo.getCollection(Collections.TRANSACTIONS).insertOne(payment);mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(new Document("_id",ledger).append("transactionId",id).append("userId",user).append("transactionType",0).append("userType","user").append("coins",84.75));
        new org.springframework.transaction.support.TransactionTemplate(new MongoTransactionManager(factory)).executeWithoutResult(s->receiptStore().stage(payment,customer,Map.of("id","pay_"+suffix,"method","upi"),ledger));return user;
    }

    @Test void onlyOneParallelPollConsumesTheSameSelectedRetry() throws Exception {
        var store=reconciliationStore();Document selected=seedReconciliation("PARALLEL");ExecutorService pool=Executors.newFixedThreadPool(8);CountDownLatch start=new CountDownLatch(1);
        try{List<Future<Boolean>> work=new ArrayList<>();for(int i=0;i<20;i++)work.add(pool.submit(()->{start.await();return store.claimPoll(selected);}));start.countDown();int wins=0;for(var result:work)if(result.get(10,TimeUnit.SECONDS))wins++;assertEquals(1,wins);assertEquals(1,mongo.getCollection(Collections.TRANSACTIONS).find().first().getInteger("metaEventRetryCount"));}
        finally{pool.shutdownNow();}
    }
    @Test void pendingReconciliationBatchUsesRealSourceFilterOldestSortAndFiftyLimit(){
        var store=reconciliationStore();for(int i=0;i<55;i++){Document row=seedReconciliation("BATCH"+i);mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("createdAt",new Date(i*1000L))));}
        Document missing=seedReconciliation("MISSING");mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",missing.get("_id")),new Document("$unset",new Document("metaEventRetryCount","")));
        Document excluded=seedReconciliation("EXHAUSTED");mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",excluded.get("_id")),new Document("$set",new Document("metaEventRetryCount",10)));
        List<Document> batch=store.getPendingPayments();assertEquals(50,batch.size());assertEquals("BATCH0",batch.get(0).getString("orderId"));assertEquals("BATCH49",batch.get(49).getString("orderId"));assertFalse(batch.stream().anyMatch(r->r.get("_id").equals(missing.get("_id"))||r.get("_id").equals(excluded.get("_id"))));
    }
    @Test void failedPollCannotDowngradeCompletedOrChangedMoney(){
        var store=reconciliationStore();Document row=seedReconciliation("FAILURE");assertTrue(store.claimPoll(row));
        mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("status","COMPLETED")));store.markTransactionFailed(row);assertEquals("COMPLETED",mongo.getCollection(Collections.TRANSACTIONS).find().first().get("status"));
        mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("status","INITIATED").append("coins",999.0)));store.markTransactionFailed(row);assertEquals("INITIATED",mongo.getCollection(Collections.TRANSACTIONS).find().first().get("status"));
    }
    @Test void anOlderFailureCannotOverrideANewerPollAndFailedOrderNeverReopens(){
        var store=reconciliationStore();Document first=seedReconciliation("NEWERPOLL");assertTrue(store.claimPoll(first));Document second=mongo.getCollection(Collections.TRANSACTIONS).find().first();assertTrue(store.claimPoll(second));
        store.markTransactionFailed(first);assertEquals("INITIATED",mongo.getCollection(Collections.TRANSACTIONS).find().first().get("status"));store.markTransactionFailed(second);Document failed=mongo.getCollection(Collections.TRANSACTIONS).find().first();assertEquals("FAILED",failed.get("status"));assertFalse(store.claimPoll(failed));assertTrue(store.getPendingPayments().isEmpty());
    }
    @Test void metaClaimRequiresUnchangedCompletedFinancialAuthorityAndWinsOnce(){
        var store=reconciliationStore();Document row=seedReconciliation("METACLAIM");assertFalse(store.claimMetaEvent(row));
        mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("status","COMPLETED").append("coins",999.0)));assertFalse(store.claimMetaEvent(row));
        mongo.getCollection(Collections.TRANSACTIONS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("coins",84.75)));assertTrue(store.claimMetaEvent(row));assertFalse(store.claimMetaEvent(row));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void retryClaimParticipatesInAnOuterMongoRollback(){
        var store=reconciliationStore();Document row=seedReconciliation("ROLLBACK");
        assertThrows(IllegalStateException.class,()->new org.springframework.transaction.support.TransactionTemplate(new MongoTransactionManager(factory)).executeWithoutResult(s->{assertTrue(store.claimPoll(row));throw new IllegalStateException("synthetic-after-claim");}));
        assertEquals(0,mongo.getCollection(Collections.TRANSACTIONS).find().first().getInteger("metaEventRetryCount"));assertTrue(store.claimPoll(row));
    }
    private com.vedicmeet.appserver.payment.MongoReconciliationStore reconciliationStore(){return new com.vedicmeet.appserver.payment.MongoReconciliationStore(mongo,mock(com.vedicmeet.appserver.payment.VerifiedPaymentConfirmationService.class),mock(com.vedicmeet.appserver.payment.PhonePeGatewayClient.class),mock(com.vedicmeet.appserver.payment.PaytmGatewayClient.class),mock(com.vedicmeet.appserver.integrations.MetaConversionsClient.class));}
    private Document seedReconciliation(String order){Document row=new Document("_id",new ObjectId()).append("userId",new ObjectId()).append("orderId",order).append("paymentMethod","phonepe").append("paymentGateway","phonepe").append("paidAmount",100.0).append("coins",84.75).append("currency","INR").append("status","INITIATED").append("metaEventRetryCount",0).append("createdAt",new Date());mongo.getCollection(Collections.TRANSACTIONS).insertOne(row);return row;}

    @Test void actualRedisRenewalChecksTokenAndCannotExtendSuccessor(){
        var locks=new com.vedicmeet.appserver.cron.RedisLockImpl(redis);String key="audit:recon:"+UUID.randomUUID();
        try{assertTrue(locks.setNxEx(key,"ORIGINAL",2));assertTrue(locks.renewIfMatches(key,"ORIGINAL",30));assertTrue(redis.getExpire(key,TimeUnit.MILLISECONDS)>20_000);
            redis.opsForValue().set(key,"SUCCESSOR",java.time.Duration.ofSeconds(10));assertFalse(locks.renewIfMatches(key,"ORIGINAL",30));assertEquals("SUCCESSOR",redis.opsForValue().get(key));assertTrue(redis.getExpire(key,TimeUnit.MILLISECONDS)<=10_000);assertFalse(locks.delIfMatches(key,"ORIGINAL"));assertEquals("SUCCESSOR",redis.opsForValue().get(key));}
        finally{redis.delete(key);}
    }
    @Test void actualRedisMissingAndPersistentKeysCannotBecomeRenewedLeases(){
        var locks=new com.vedicmeet.appserver.cron.RedisLockImpl(redis);String key="audit:recon:"+UUID.randomUUID();
        try{assertFalse(locks.renewIfMatches(key,"TOKEN",30));assertNull(redis.opsForValue().get(key));redis.opsForValue().set(key,"TOKEN");assertEquals(-1L,redis.getExpire(key));assertFalse(locks.renewIfMatches(key,"TOKEN",30));assertEquals(-1L,redis.getExpire(key));}
        finally{redis.delete(key);}
    }
    @Test void actualRedisLeaseLosesAdmissionAfterReplacementWithoutDeletingIt(){
        var locks=new com.vedicmeet.appserver.cron.RedisLockImpl(redis);ScheduledExecutorService executor=Executors.newSingleThreadScheduledExecutor();String key=com.vedicmeet.appserver.payment.PaymentReconciliationLease.KEY;
        try(var lease=com.vedicmeet.appserver.payment.PaymentReconciliationLease.acquire(locks,executor,30,()->false)){
            assertNotNull(lease);lease.check();redis.opsForValue().set(key,"TEST-SUCCESSOR",java.time.Duration.ofSeconds(30));assertThrows(com.vedicmeet.appserver.payment.ReconciliationExecution.Stopped.class,lease::check);lease.close();assertEquals("TEST-SUCCESSOR",redis.opsForValue().get(key));}
        finally{executor.shutdownNow();redis.delete(key);}
    }
    @Test void actualRedisExpiredLeaseCannotBeRecreatedByOldSweep(){
        var locks=new com.vedicmeet.appserver.cron.RedisLockImpl(redis);ScheduledExecutorService executor=Executors.newSingleThreadScheduledExecutor();String key=com.vedicmeet.appserver.payment.PaymentReconciliationLease.KEY;
        try(var lease=com.vedicmeet.appserver.payment.PaymentReconciliationLease.acquire(locks,executor,30,()->false)){
            assertNotNull(lease);redis.delete(key);assertThrows(com.vedicmeet.appserver.payment.ReconciliationExecution.Stopped.class,lease::check);assertNull(redis.opsForValue().get(key));}
        finally{executor.shutdownNow();redis.delete(key);}
    }

    @Test void bankHistoryQueriesOnlyOwnedRequestTypesWithRealSortAndCount(){
        ObjectId actor=new ObjectId(),other=new ObjectId();var coll=mongo.getCollection(Collections.REQUESTS);
        coll.insertMany(List.of(new Document("consultantId",actor).append("requestType","BANK").append("createdAt",new Date(1)),new Document("consultantId",actor).append("requestType","BANK_EDIT").append("status",false).append("createdAt",new Date(2)),new Document("consultantId",other).append("requestType","BANK").append("createdAt",new Date(3)),new Document("consultantId",actor).append("requestType","PANCARD").append("createdAt",new Date(4))));
        var result=new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo).requests(actor,true,new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,1,0));assertEquals(2,result.total());assertEquals("BANK_EDIT",result.rows().get(0).get("requestType"));assertFalse(result.rows().get(0).containsKey("consultantId"));assertEquals(4,coll.countDocuments());
    }
    @Test void panHistoryIncludesPanEditButCannotReadBankOrOtherConsultant(){
        ObjectId actor=new ObjectId();var coll=mongo.getCollection(Collections.REQUESTS);coll.insertMany(List.of(new Document("consultantId",actor).append("requestType","PANCARD"),new Document("consultantId",actor).append("requestType","PAN_EDIT"),new Document("consultantId",actor).append("requestType","BANK_EDIT"),new Document("consultantId",new ObjectId()).append("requestType","PAN_EDIT")));
        var result=new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo).requests(actor,false,new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,20,0));assertEquals(2,result.total());assertTrue(result.rows().stream().allMatch(d->List.of("PANCARD","PAN_EDIT").contains(d.get("requestType"))));
    }
    @Test void followUpFacetJoinsOwnedPartyCardsAndWaitlistWithoutFinancialOrStateChanges(){
        ObjectId user=new ObjectId(),cons=new ObjectId(),waitlist=new ObjectId();seedHistoryGraph(user,cons,waitlist,"Test Consultant","7000000001");
        var calls=mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS);calls.insertMany(List.of(historyCall(user,cons,waitlist,1),historyCall(user,cons,waitlist,2),historyCall(new ObjectId(),cons,waitlist,3)));
        var result=new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo).followUps(user,false,"",new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,1,0));assertEquals(2,result.total());assertEquals(1,result.rows().size());var row=result.rows().get(0);assertEquals(new Date(2),row.get("createdAt"));var card=((List<Document>)row.get("_historyUser")).get(0);assertEquals(user,card.get("_id"));assertFalse(card.containsKey("wallet"));assertFalse(card.containsKey("privateNote"));assertEquals(1,((List<?>)row.get("_historyWaitlist")).size());assertEquals(3,calls.countDocuments());assertEquals(12,mongo.getCollection(Collections.USERS).find().first().get("wallet"));
    }
    @Test void followUpSearchByConsultantNameRemainsInsideTheAuthenticatedUser(){
        ObjectId user=new ObjectId(),cons=new ObjectId(),wl=new ObjectId();seedHistoryGraph(user,cons,wl,"Match Name","7000000001");mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).insertMany(List.of(historyCall(user,cons,wl,1),historyCall(new ObjectId(),cons,wl,2)));
        var store=new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo);assertEquals(1,store.followUps(user,false,"match.*",new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,10,0)).total());assertEquals(0,store.followUps(user,false,"absent",new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,10,0)).total());
    }
    @Test void consultantFollowUpSearchUsesUserPhoneAndDoesNotDuplicateCount(){
        ObjectId user=new ObjectId(),cons=new ObjectId(),wl=new ObjectId();seedHistoryGraph(user,cons,wl,"Test Consultant","7000000001");mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).insertOne(historyCall(user,cons,wl,1));
        var result=new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo).followUps(cons,true,"700000",new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,10,0));assertEquals(1,result.total());assertEquals(1,result.rows().size());assertEquals(1,((List<?>)result.rows().get(0).get("_historyUser")).size());
    }
    @Test void missingPopulatedReferencesRemainNullAndFallbacksAreReadOnly(){
        ObjectId user=new ObjectId();mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).insertOne(historyCall(user,new ObjectId(),new ObjectId(),1));
        var result=new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo).followUps(user,false,"",new com.vedicmeet.appserver.consultant.ConsultantHistoryInput.Page(1,10,0));var payload=com.vedicmeet.appserver.consultant.ConsultantHistoryPayloads.followUp(result.rows().get(0),"https://media.example.invalid/");assertNull(payload.get("consultantId"));assertNull(payload.get("waitlistId"));assertEquals("User",((Map<?,?>)payload.get("userDetail")).get("name"));assertEquals(0,mongo.getCollection(Collections.USERS).countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    private void seedHistoryGraph(ObjectId user,ObjectId cons,ObjectId waitlist,String consName,String phone){mongo.getCollection(Collections.USERS).insertOne(new Document("_id",user).append("name","Test User").append("details",new Document("phone",phone)).append("wallet",12).append("privateNote","must not be joined"));mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",cons).append("userName",consName).append("sessionsStatus",new Document("isChatLive",true)).append("privateNote","must not be joined"));mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id",waitlist).append("orderId","TEST-ORDER").append("request_form",new Document("firstName","Test")).append("session_info",new Document("mode","call").append("price",0)));}
    private Document historyCall(ObjectId user,ObjectId cons,ObjectId waitlist,long created){return new Document("_id",new ObjectId()).append("userId",user).append("consultantId",cons).append("waitlistId",waitlist).append("duration",90).append("status","completed").append("createdAt",new Date(created));}

    @Test void newHistoryHttpFlowUsesRealMongoAndPreservesAllThreeReadEnvelopes()throws Exception{
        ObjectId user=new ObjectId(),cons=new ObjectId(),wl=new ObjectId();seedHistoryGraph(user,cons,wl,"Test Consultant","7000000001");mongo.getCollection(Collections.CONSULTANT_DAILY_CALLS).insertOne(historyCall(user,cons,wl,1));
        mongo.getCollection(Collections.REQUESTS).insertMany(List.of(new Document("consultantId",cons).append("requestType","BANK").append("newData","{\"attachment\":\"bank/test.jpg\"}"),new Document("consultantId",cons).append("requestType","PAN_EDIT").append("approveStatus",2)));
        var auth=mock(com.vedicmeet.appserver.security.AuthUserService.class);var consultant=new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","consultant"));var customer=new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","user"));when(auth.loadForHttp(argThat(p->p!=null&&"consultant".equals(p.getRole())))).thenReturn(new Document("_id",cons));when(auth.loadForHttp(argThat(p->p!=null&&"user".equals(p.getRole())))).thenReturn(new Document("_id",user));
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();var reads=new com.vedicmeet.appserver.consultant.ConsultantHistoryService(new com.vedicmeet.appserver.consultant.ConsultantHistoryStore(mongo),mapper,new com.vedicmeet.appserver.config.AppConstants("history-fixtures","test"));
        var controller=new com.vedicmeet.appserver.consultant.ConsultantHistoryController(reads,new com.vedicmeet.appserver.consultant.ConsultantHistoryInput(mock(com.vedicmeet.appserver.crypto.CryptoService.class)),auth);
        var http=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(new com.vedicmeet.appserver.security.CurrentUserArgumentResolver()).addInterceptors(new com.vedicmeet.appserver.security.RoleInterceptor(auth)).build();
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v2/v1/cons/bank_request_history").requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,consultant)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.total").value(1)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.list[0].approveStatus").value(1));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v2/v1/cons/pan_request_history").requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,consultant)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.list[0].title").value("Edit access request"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v2/v1/cons/order/follow_ups").requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,customer)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.total").value(1)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.list[0].totalUserUsedCallMinutes").value(2));
        verify(auth,atLeastOnce()).loadForHttp(argThat(p->p!=null&&cons.toHexString().equals(p.getId())));verify(auth,atLeastOnce()).loadForHttp(argThat(p->p!=null&&user.toHexString().equals(p.getId())));
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(2,mongo.getCollection(Collections.REQUESTS).countDocuments());
    }

    @Test void onlineDashboardRepairsOnlyPersistedAvailabilityAndDoesNotDoubleCount(){
        ObjectId id=onlineActor(new Document("isChatLive",true).append("isVoiceLive",true));var store=onlineDashboardStore();Date now=Date.from(java.time.Instant.parse("2026-11-16T12:00:00Z"));store.dashboard(id,"today",now);store.dashboard(id,"today",new Date(now.getTime()+60000));
        assertEquals(4,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());Document daily=mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first();for(String field:List.of("chatSessionCount","callSessionCount","bothSessionCount","anySessionCount"))assertEquals(1,((Number)daily.get(field)).intValue());assertEquals(0,((Number)daily.get("appSessionCount")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void onlineDashboardCloseFlushesEachIstDayOnlyOnce(){
        ObjectId id=onlineActor(new Document());Date start=Date.from(java.time.Instant.parse("2026-11-15T18:00:00Z")),now=Date.from(java.time.Instant.parse("2026-11-16T12:00:00Z"));mongo.getCollection(Collections.ONLINE_RECORDS).insertOne(new Document("consultantId",id).append("type","CHAT").append("startTime",start).append("lastFlushedAt",start).append("endTime",null));var store=onlineDashboardStore();store.dashboard(id,"today",now);store.dashboard(id,"today",new Date(now.getTime()+60000));
        var daily=mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY);assertEquals(30d,((Number)daily.find(new Document("date","2026-11-15")).first().get("chatOnlineMinutes")).doubleValue());assertEquals(1050d,((Number)daily.find(new Document("date","2026-11-16")).first().get("chatOnlineMinutes")).doubleValue());assertEquals(now,mongo.getCollection(Collections.ONLINE_RECORDS).find().first().get("endTime"));
    }
    @Test void onlineDashboardDailyFailureRollsBackOpenRowsAndAccountFence(){
        ObjectId id=onlineActor(new Document("isChatLive",true));mongo.executeCommand(new Document("collMod",Collections.CONSULTANT_ONLINE_DAILY).append("validator",new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField")))));
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->onlineDashboardStore().dashboard(id,"today",new Date())));assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first().get("__v")).intValue());
    }
    @Test void onlineDashboardCloseFailureRollsBackAlreadyFlushedDailyMinutes(){
        ObjectId id=onlineActor(new Document());Date now=new Date();mongo.getCollection(Collections.ONLINE_RECORDS).insertOne(new Document("consultantId",id).append("type","CHAT").append("startTime",new Date(now.getTime()-60000)).append("endTime",null).append("status",true));mongo.executeCommand(new Document("collMod",Collections.ONLINE_RECORDS).append("validator",new Document("status",new Document("$ne",false))));
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->onlineDashboardStore().dashboard(id,"today",now)));assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());Document open=mongo.getCollection(Collections.ONLINE_RECORDS).find().first();assertNull(open.get("endTime"));assertEquals(true,open.get("status"));assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first().get("__v")).intValue());
    }
    @Test void onlineDashboardMalformedBusyProjectionRollsBackEarlierRepair(){
        ObjectId id=onlineActor(new Document("isChatLive",true));mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("consultant_id",id.toHexString()).append("status","progress").append("timeLap",new Document("startTime","invalid")));
        assertThrows(RuntimeException.class,()->onlineDashboardStore().dashboard(id,"today",new Date()));assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first().get("__v")).intValue());
    }
    @Test void onlineDashboardRejectsBlockedDeletedAndUnapprovedCurrentActors(){
        for(Document change:List.of(new Document("status",false),new Document("isDeleted",true),new Document("isAdminVerify",false))){ObjectId id=onlineActor(new Document("isChatLive",true));mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",id),new Document("$set",change));assertThrows(RuntimeException.class,()->onlineDashboardStore().dashboard(id,"today",new Date()));}assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
    }
    @Test void onlineDashboardConcurrentSameActorRepairsCannotCreateDuplicateOpenRows()throws Exception{
        ObjectId id=onlineActor(new Document("isChatLive",true).append("isVoiceLive",true).append("isVideoLive",true));var store=onlineDashboardStore();var pool=Executors.newFixedThreadPool(4);CountDownLatch ready=new CountDownLatch(4),go=new CountDownLatch(1);List<Future<Boolean>> futures=new ArrayList<>();
        try{for(int i=0;i<4;i++)futures.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));try{store.dashboard(id,"today",new Date());return true;}catch(RuntimeException error){Throwable cause=error;while(cause!=null&&!(cause instanceof com.mongodb.MongoException))cause=cause.getCause();assertNotNull(cause,"Only a real Mongo transaction conflict may reject the parallel request");var conflict=(com.mongodb.MongoException)cause;assertTrue(conflict.hasErrorLabel("TransientTransactionError")||conflict.getCode()==112||conflict.getCode()==251);return false;}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int committed=0;for(var f:futures)if(f.get(30,TimeUnit.SECONDS))committed++;assertTrue(committed>=1);store.dashboard(id,"today",new Date());assertEquals(5,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());Document day=mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first();for(String field:List.of("chatSessionCount","callSessionCount","videoSessionCount","bothSessionCount","anySessionCount"))assertEquals(1,((Number)day.get(field)).intValue());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void onlineDashboardActorProjectionCannotReadAnotherConsultantsProgress(){
        ObjectId id=onlineActor(null),other=onlineActor(null);Date now=new Date();mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("consultant_id",other.toHexString()).append("status","progress").append("session_info",new Document("mode","audio")).append("timeLap",new Document("startTime",new Date(now.getTime()-60000))));var result=onlineDashboardStore().dashboard(id,"today",now);assertEquals(false,((Map<?,?>)result.get("live")).get("callBusyNow"));assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
    }
    @Test void onlineDashboardHttpUsesRealTransactionalTrackingStore()throws Exception{
        ObjectId id=onlineActor(new Document("isVoiceLive",true));var actor=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first();var auth=mock(com.vedicmeet.appserver.security.AuthUserService.class);when(auth.loadForHttp(any())).thenReturn(actor);var service=new com.vedicmeet.appserver.consultant.ConsultantOnlineTimeService(onlineDashboardStore(),true,true,true,"java");var controller=new com.vedicmeet.appserver.consultant.ConsultantOnlineTimeController(service,auth);var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var http=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(new com.vedicmeet.appserver.security.CurrentUserArgumentResolver()).addInterceptors(new com.vedicmeet.appserver.security.RoleInterceptor(auth),new com.vedicmeet.appserver.migration.MigrationWriteInterceptor(true,mapper)).build();var principal=new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","consultant"));http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/v2/cons/availability/online-time").param("range","invalid").requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,principal)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.success").value(true)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.days").value(1)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.goalMinutes").value(480)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message").value("Online time fetched successfully"));assertEquals(2,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
    }
    private ObjectId onlineActor(Document status){ObjectId id=new ObjectId();Document actor=new Document("_id",id).append("status",true).append("isAdminVerify",true).append("isDeleted",false).append("__v",0);if(status!=null)actor.put("sessionsStatus",status);mongo.getCollection(Collections.CONSULTANTS).insertOne(actor);return id;}
    private com.vedicmeet.appserver.consultant.ConsultantOnlineTimeStore onlineDashboardStore(){return transactional(new com.vedicmeet.appserver.consultant.ConsultantOnlineTimeStore(mongo),com.vedicmeet.appserver.consultant.ConsultantOnlineTimeStore.class);}

    @Test void ecommerceGuestAndCurrentAudienceUseActualMongoPredicates(){var graph=seedCatalog();var service=catalogService();assertEquals(1,((List<?>)service.storefront(Map.of(),null).get("products")).size());assertEquals(2,((List<?>)service.storefront(Map.of(),graph.get("user")).get("products")).size());assertEquals(1,((List<?>)service.storefront(Map.of(),new ObjectId()).get("products")).size());}
    @Test void ecommerceDetailRejectsTargetedProductBeforeReadingReviews(){var graph=seedCatalog();assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->catalogService().productDetail(graph.get("target"),Map.of(),null));var allowed=catalogService().productDetail(graph.get("target"),Map.of(),graph.get("user"));assertEquals("Targeted",allowed.get("title"));}
    @Test void ecommerceDetailReviewSummaryCountsOnlyRecentFifty(){var graph=seedCatalog();var reviews=mongo.getCollection("ecommerce_reviews");Date now=catalogNow();for(int i=0;i<53;i++)reviews.insertOne(new Document("_id",new ObjectId()).append("productId",graph.get("product")).append("reviewerName","Test reviewer").append("rating",i<50?4:1).append("sortOrder",0).append("reviewDate",new Date(now.getTime()-i*1000L)).append("createdAt",now).append("status",true).append("isDeleted",false));var detail=catalogService().productDetail(graph.get("product"),Map.of(),null);assertEquals(50,((List<?>)detail.get("reviews")).size());assertEquals(Map.of("averageRating",4,"reviewCount",50),detail.get("reviewSummary"));}
    @Test void ecommerceCategoryPopulationDoesNotRequireAnActiveCategory(){var graph=seedCatalog();mongo.getCollection("ecommerce_categories").updateOne(new Document("_id",graph.get("category")),new Document("$set",new Document("status",false)));var value=catalogService().productDetail(graph.get("product"),Map.of(),null);var category=(Map<?,?>)value.get("categoryId");assertEquals("Test category",category.get("title"));assertEquals("",category.get("imageUrl"));assertFalse(category.containsKey("status"));}
    @Test void ecommerceBannersUseNullableInclusiveBounds(){var graph=seedCatalog();var banners=mongo.getCollection("ecommerce_banners");Date now=catalogNow();for(int i=0;i<3;i++)banners.insertOne(new Document("title","Test banner"+i).append("startsAt",i==0?null:now).append("endsAt",i==2?new Date(now.getTime()-1):i==0?null:now).append("status",true).append("isDeleted",false));assertEquals(2,((List<?>)catalogService().storefront(Map.of(),null).get("banners")).size());}
    @Test void ecommerceReadPricingUsesPlatformAndPriorityButNeverCreatesMoneyOrCartWork(){var graph=seedCatalog();assertEquals(0,mongo.getCollection("ecommerce_carts").countDocuments());mongo.getCollection("ecommerce_carts").drop();Date now=catalogNow();mongo.getCollection("ecommerce_products").updateOne(new Document("_id",graph.get("product")),new Document("$set",new Document("androidPrice",120)));ObjectId offer=new ObjectId();mongo.getCollection("ecommerce_offers").insertOne(new Document("_id",offer).append("title","Test cap").append("scope","ALL_PRODUCTS").append("discountType","PERCENTAGE").append("discountValue",20).append("maxDiscountAmount",15).append("priority",1).append("startsAt",new Date(now.getTime()-1000)).append("endsAt",new Date(now.getTime()+1000)).append("status",true).append("isDeleted",false));var out=catalogService().productDetail(graph.get("product"),Map.of("platform","android"),null);assertEquals(105,out.get("finalPrice"));assertEquals(120,out.get("price"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());assertFalse(mongo.getCollectionNames().contains("ecommerce_carts"));assertEquals(0,mongo.getCollection(Collections.TRANSACTIONS).countDocuments());}
    @Test void ecommerceActualMongoProjectionsRemoveUnknownBackofficeFields(){var graph=seedCatalog();mongo.getCollection("ecommerce_products").updateOne(new Document("_id",graph.get("product")),new Document("$set",new Document("privateBackofficeNote","TEST private").append("device",new Document("token","TEST only"))));var out=catalogService().productDetail(graph.get("product"),Map.of(),null);assertFalse(out.containsKey("privateBackofficeNote"));assertFalse(out.containsKey("device"));assertTrue(mongo.getCollection("ecommerce_products").find(new Document("_id",graph.get("product"))).first().containsKey("privateBackofficeNote"));}
    private Date catalogNow(){return Date.from(java.time.Instant.parse("2026-11-16T08:00:00Z"));}
    private Map<String,ObjectId> seedCatalog(){ObjectId category=new ObjectId(),product=new ObjectId(),target=new ObjectId(),user=new ObjectId();mongo.getCollection("ecommerce_categories").insertOne(new Document("_id",category).append("title","Test category").append("slug","test-category").append("status",true).append("isDeleted",false));for(ObjectId id:List.of(product,target)){Document p=new Document("_id",id).append("title",id.equals(product)?"Public":"Targeted").append("slug",id.toHexString()).append("categoryId",category).append("price",100).append("status",true).append("isDeleted",false).append("createdAt",catalogNow());if(id.equals(target))p.append("userScope","SPECIFIC_USERS").append("userIds",List.of(user));mongo.getCollection("ecommerce_products").insertOne(p);}return Map.of("category",category,"product",product,"target",target,"user",user);}
    private com.vedicmeet.appserver.ecommerce.EcommerceCatalogService catalogService(){return new com.vedicmeet.appserver.ecommerce.EcommerceCatalogService(new com.vedicmeet.appserver.ecommerce.EcommerceCatalogStore(mongo),new com.vedicmeet.appserver.config.AppConstants("https://media.example.invalid/","test"),java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC));}

    @Test void ecommerceCartRealMongoAddUpdateRemoveJourneyHasOneOwnerAndThreeEvents(){
        var g=cartGraph();var service=cartCommands();var owner=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user");var result=service.execute("add",Map.of("productId",g.get("product").toHexString(),"quantity",2),owner);assertEquals(2,result.get("itemCount"));var item=(Map<?,?>)((List<?>)result.get("items")).get(0);String itemId=(String)item.get("cartItemId");assertEquals(3,service.execute("update",Map.of("cartItemId",itemId,"quantity",3),owner).get("itemCount"));assertEquals(0,service.execute("remove",Map.of("cartItemId",itemId),owner).get("itemCount"));assertEquals(1,mongo.getCollection("ecommerce_carts").countDocuments());assertEquals(3,mongo.getCollection("ecommerce_events").countDocuments());assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceCartEventFailureRollsBackCreationItemAndAccountFence(){
        var g=cartGraph();mongo.getCollection("ecommerce_events").drop();factory.getMongoDatabase().createCollection("ecommerce_events",new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));assertThrows(RuntimeException.class,()->cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user")));assertEquals(0,mongo.getCollection("ecommerce_carts").countDocuments());assertEquals(0,mongo.getCollection("ecommerce_events").countDocuments());assertEquals(0,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("__v")).intValue());
    }
    @Test void ecommerceCartBlockedCurrentAccountCannotCreateAnything(){
        var g=cartGraph();mongo.getCollection(Collections.USERS).updateOne(new Document("_id",g.get("user")),new Document("$set",new Document("status",false)));assertThrows(RuntimeException.class,()->cartCommands().execute("summary",Map.of(),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user")));assertEquals(0,mongo.getCollection("ecommerce_carts").countDocuments());
    }
    @Test void ecommerceCartAnotherActorsItemCannotBeUpdatedAndFailedLookupRollsBackCreation(){
        var g=cartGraph();var service=cartCommands();var result=service.execute("add",Map.of("productId",g.get("product").toHexString()),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user"));String item=(String)((Map<?,?>)((List<?>)result.get("items")).get(0)).get("cartItemId");ObjectId other=new ObjectId();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",other).append("status",true).append("isDeleted",false).append("__v",0));assertThrows(RuntimeException.class,()->service.execute("update",Map.of("cartItemId",item,"quantity",99),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(other,"user")));assertEquals(1,mongo.getCollection("ecommerce_carts").countDocuments());assertEquals(1,mongo.getCollection("ecommerce_events").countDocuments());
    }
    @Test void ecommerceCouponUsageRefreshCountsIdOrCodeOnceAndExcludesOnlyCancelled(){
        var g=cartGraph();ObjectId coupon=seedCartCoupon(new Document("usageLimit",10).append("usedCount",99));for(Document row:List.of(new Document("couponId",coupon).append("couponCode","SAVE").append("orderStatus","PLACED"),new Document("couponCode","SAVE").append("orderStatus","RTO"),new Document("couponId",coupon).append("orderStatus","CANCELLED")))mongo.getCollection("ecommerce_orders").insertOne(row);var quote=cartCommands().execute("quote",cartQuote(g),null);assertEquals(99,((Map<?,?>)quote.get("coupon")).get("usedCount"));assertEquals(2,((Number)mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first().get("usedCount")).intValue());assertEquals(0,mongo.getCollection("ecommerce_carts").countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceSavedInvalidCouponClearsPersistedStateButEchoesOldCodeOnce(){
        var g=cartGraph();var owner=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user");var service=cartCommands();service.execute("add",Map.of("productId",g.get("product").toHexString()),owner);mongo.getCollection("ecommerce_carts").updateOne(new Document("userId",g.get("user")),new Document("$set",new Document("couponCode","INVALID")));assertEquals("INVALID",service.execute("summary",Map.of(),owner).get("couponCode"));assertEquals("",mongo.getCollection("ecommerce_carts").find().first().get("couponCode"));assertEquals("",service.execute("summary",Map.of(),owner).get("couponCode"));
    }
    @Test void ecommerceConsultationAggregationUsesRealMixedIdentitiesAndDurationPrecedence(){
        var g=cartGraph();ObjectId cons=new ObjectId();for(Document row:List.of(new Document("user_id",g.get("user").toHexString()).append("consultant_id",cons).append("onCompletion",new Document("callDurationInSeconds",120).append("duration",9999)),new Document("user_id",g.get("user")).append("consultant_id",cons.toHexString()).append("onCompletion",new Document("duration",180)),new Document("user_id",g.get("user").toHexString()).append("consultant_id",cons.toHexString()).append("timeLap",new Document("startTime",new Date(0)).append("endTime",new Date(120000))),new Document("user_id",g.get("user").toHexString()).append("consultant_id",cons.toHexString()).append("timeLap",new Document("startTime",new Date(1000)).append("endTime",new Date(0)))))mongo.getCollection(Collections.WAITLISTS).insertOne(row.append("status","completed"));seedCartCoupon(new Document("consultantScope","SPECIFIC_CONSULTANTS").append("consultantIds",List.of(cons)).append("minConsultationMinutes",7));var result=cartCommands().execute("quote",cartQuote(g),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user"));assertEquals(cons.toHexString(),result.get("consultantId"));
    }
    @Test void ecommerceConcurrentAddsSerializeCreationAndDoNotLoseAnyCommittedQuantity()throws Exception{
        var g=cartGraph();mongo.getCollection("ecommerce_carts").createIndex(new Document("userId",1),new com.mongodb.client.model.IndexOptions().unique(true));var service=cartCommands();var actor=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user");var pool=Executors.newFixedThreadPool(4);CountDownLatch ready=new CountDownLatch(4),go=new CountDownLatch(1);List<Future<Boolean>> jobs=new ArrayList<>();try{for(int i=0;i<4;i++)jobs.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));try{service.execute("add",Map.of("productId",g.get("product").toHexString()),actor);return true;}catch(RuntimeException conflict){boolean aborted=false;for(Throwable c=conflict;c!=null;c=c.getCause())if(c instanceof com.mongodb.MongoException m)aborted|=m.hasErrorLabel("TransientTransactionError");assertTrue(aborted,"Only an actually aborted transaction may be rejected");return false;}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int committed=0;for(var job:jobs)if(job.get(30,TimeUnit.SECONDS))committed++;assertTrue(committed>=1);var result=service.execute("summary",Map.of(),actor);assertEquals(committed,result.get("itemCount"));assertEquals(1,mongo.getCollection("ecommerce_carts").countDocuments());assertEquals(committed,mongo.getCollection("ecommerce_events").countDocuments());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceRejectedQuoteRollsUsageRefreshBackInsteadOfLeavingPartialWrites(){
        var g=cartGraph();ObjectId coupon=seedCartCoupon(new Document("usageLimit",1).append("usedCount",0));mongo.getCollection("ecommerce_orders").insertOne(new Document("couponId",coupon).append("orderStatus","PLACED"));assertThrows(RuntimeException.class,()->cartCommands().execute("quote",cartQuote(g),null));Document after=mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first();assertEquals(0,((Number)after.get("usedCount")).intValue());assertEquals(0,((Number)after.get("__v")).intValue());
    }
    private Map<String,ObjectId> cartGraph(){var graph=seedCatalog();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",graph.get("user")).append("status",true).append("isDeleted",false).append("wallet",100).append("__v",0));return graph;}
    private Map<String,Object> cartQuote(Map<String,ObjectId> g){return Map.of("code","SAVE","items",List.of(Map.of("productId",g.get("product").toHexString(),"quantity",1)));}
    private ObjectId seedCartCoupon(Document fields){ObjectId id=new ObjectId();Document row=new Document("_id",id).append("code","SAVE").append("scope","ALL_PRODUCTS").append("discountType","PERCENTAGE").append("discountValue",10).append("status",true).append("isDeleted",false).append("__v",0);row.putAll(fields);mongo.getCollection("ecommerce_coupons").insertOne(row);return id;}
    private com.vedicmeet.appserver.ecommerce.EcommerceCartService cartCommands(){var constants=new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1");var catalog=new com.vedicmeet.appserver.ecommerce.EcommerceCatalogStore(mongo);var productService=new com.vedicmeet.appserver.ecommerce.EcommerceCatalogService(catalog,constants);var engine=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine(constants);var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceCartStore(mongo,catalog,productService,constants,engine),com.vedicmeet.appserver.ecommerce.EcommerceCartStore.class);return new com.vedicmeet.appserver.ecommerce.EcommerceCartService(store,true,true,true,"java");}

    @Test void ecommerceCodOrderClearAndEventCommitTogetherWithoutWalletStockOrShippingEffects(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"quantity",2),actor);Document productBefore=new Document(mongo.getCollection("ecommerce_products").find(new Document("_id",g.get("product"))).first());var result=codCommands(true).create(codBody(),actor);assertEquals("COD",result.get("paymentMethod"));assertEquals("PENDING",result.get("paymentStatus"));assertEquals("PLACED",result.get("orderStatus"));assertEquals(200,result.get("total"));assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());Document cart=mongo.getCollection("ecommerce_carts").find().first();assertEquals("ACTIVE",cart.get("status"));assertEquals(List.of(),cart.get("items"));assertEquals(1,mongo.getCollection("ecommerce_events").countDocuments(new Document("eventType","order_place")));assertEquals(productBefore,mongo.getCollection("ecommerce_products").find(new Document("_id",g.get("product"))).first());assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());assertInstanceOf(ObjectId.class,mongo.getCollection("ecommerce_orders").find().first().get("userId"));assertInstanceOf(Date.class,mongo.getCollection("ecommerce_orders").find().first().get("createdAt"));
    }
    @Test void ecommerceCodRequiredEventFailureRollsOrderCartAndActorWritesBack(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);int before=((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("__v")).intValue();mongo.getCollection("ecommerce_events").drop();factory.getMongoDatabase().createCollection("ecommerce_events",new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));assertThrows(RuntimeException.class,()->codCommands(true).create(codBody(),actor));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,mongo.getCollection("ecommerce_carts").find().first().getList("items",Document.class).size());assertEquals(before,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("__v")).intValue());
    }
    @Test void ecommerceCodOrderInsertFailureRestoresConsumedCouponAndOriginalCart(){
        var g=cartGraph();var actor=codActor(g);ObjectId coupon=seedCartCoupon(new Document("usageLimit",1).append("usedCount",0));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);mongo.getCollection("ecommerce_orders").drop();factory.getMongoDatabase().createCollection("ecommerce_orders",new CreateCollectionOptions().validationOptions(new ValidationOptions().validator(new Document("$jsonSchema",new Document("required",List.of("injectedRequiredField"))))));assertThrows(RuntimeException.class,()->codCommands(true).create(codBody(),actor));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(0,((Number)mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first().get("usedCount")).intValue());assertEquals("SAVE",mongo.getCollection("ecommerce_carts").find().first().get("couponCode"));assertEquals(0,mongo.getCollection("ecommerce_events").countDocuments(new Document("eventType","order_place")));
    }
    @Test void ecommerceCodTwoConsumersCannotExceedOneRemainingCouponUse()throws Exception{
        var g=cartGraph();var first=codActor(g);ObjectId other=codAdditionalUser();var second=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(other,"user");ObjectId coupon=seedCartCoupon(new Document("usageLimit",1).append("usedCount",0));for(var actor:List.of(first,second))cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);var service=codCommands(true);var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);try{List<Future<String>> work=new ArrayList<>();for(var actor:List.of(first,second))work.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));try{service.create(codBody(),actor);return "OK";}catch(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected rejected){return rejected.getMessage();}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();List<String> outcomes=List.of(work.get(0).get(30,TimeUnit.SECONDS),work.get(1).get(30,TimeUnit.SECONDS));assertEquals(1,outcomes.stream().filter("OK"::equals).count());assertTrue(outcomes.contains("COUPON_LIMIT_EXCEEDED"));assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,((Number)mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first().get("usedCount")).intValue());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceCodSameCartConcurrentCheckoutProducesOneOrderAndOneEmptyCartRejection()throws Exception{
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var service=codCommands(true);var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);try{List<Future<String>> work=new ArrayList<>();for(int i=0;i<2;i++)work.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));try{service.create(codBody(),actor);return "OK";}catch(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected rejected){return rejected.getMessage();}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();List<String> outcomes=List.of(work.get(0).get(30,TimeUnit.SECONDS),work.get(1).get(30,TimeUnit.SECONDS));assertEquals(1,outcomes.stream().filter("OK"::equals).count());assertTrue(outcomes.contains("CART_EMPTY"));assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,mongo.getCollection("ecommerce_events").countDocuments(new Document("eventType","order_place")));}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceCodSameMillisecondOrderNumberCollisionUsesRealUniqueIndexAndRetry(){
        var g=cartGraph();var first=codActor(g);var second=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(codAdditionalUser(),"user");for(var actor:List.of(first,second))cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var service=codCommands(true);String a=(String)service.create(codBody(),first).get("orderNo"),b=(String)service.create(codBody(),second).get("orderNo");assertTrue(a.matches("VED-\\d{6}"));assertTrue(b.matches("VED-\\d{6}"));assertNotEquals(a,b);assertEquals(2,mongo.getCollection("ecommerce_orders").countDocuments());
    }
    @Test void ecommerceCodMissingOrderNumberIndexFailsBeforeCartOrAccountMutation(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);int before=((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("__v")).intValue();assertThrows(IllegalStateException.class,()->codCommands(false).create(codBody(),actor));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(before,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("__v")).intValue());
    }
    @Test void ecommerceCodConsultantShareIsHeldButPendingPaymentNeverCreditsOrNotifies(){
        var g=cartGraph();var actor=codActor(g);ObjectId cons=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",cons).append("wallet",5));seedCartCoupon(new Document("usageLimit",0).append("usedCount",0).append("consultantScope","SPECIFIC_CONSULTANTS").append("consultantIds",List.of(cons)).append("minConsultationMinutes",0).append("consultantShareType","FLAT").append("consultantShareValue",12));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);var result=codCommands(true).create(codBody(),actor);assertEquals(true,result.get("consultantShareHeld"));assertEquals(false,result.get("consultantShareCredited"));assertEquals(5,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void ecommerceCodHttpRunsActualTransactionalStoreUnderSyntheticVerifiedPrincipal()throws Exception{
        var g=cartGraph();cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),codActor(g));var auth=mock(com.vedicmeet.appserver.security.AuthUserService.class);when(auth.loadForHttp(any())).thenReturn(new Document("_id",g.get("user")));var controller=new com.vedicmeet.appserver.ecommerce.EcommerceOrderController(codCommands(true),auth,mock(com.vedicmeet.appserver.security.TokenRevocationService.class));var mapper=new com.fasterxml.jackson.databind.ObjectMapper();var http=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(new com.vedicmeet.appserver.security.CurrentUserArgumentResolver()).addInterceptors(new com.vedicmeet.appserver.security.RoleInterceptor(auth),new com.vedicmeet.appserver.migration.MigrationWriteInterceptor(true,mapper)).build();http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/v2/v1/ecommerce/orders").contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(codBody())).requestAttr(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","user")))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.success").value(true)).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.paymentStatus").value("PENDING")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.result.userId").value(g.get("user").toHexString()));assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());
    }
    @Test void ecommerceCodPostInsertCountFailureRollsNewOrderAndConsumedCouponBack(){
        var g=cartGraph();var actor=codActor(g);ObjectId coupon=seedCartCoupon(new Document("usageLimit",0).append("usedCount",0));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);mongo.getCollection("ecommerce_orders").insertOne(new Document("orderNo","VED-000777").append("couponId",coupon).append("orderStatus","PLACED"));factory.getMongoDatabase().runCommand(new Document("collMod","ecommerce_coupons").append("validator",new Document("usedCount",new Document("$lte",1))).append("validationLevel","strict"));assertThrows(RuntimeException.class,()->codCommands(true).create(codBody(),actor));assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(0,((Number)mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first().get("usedCount")).intValue());assertEquals("SAVE",mongo.getCollection("ecommerce_carts").find().first().get("couponCode"));assertEquals(0,mongo.getCollection("ecommerce_events").countDocuments(new Document("eventType","order_place")));
    }
    private ObjectId codAdditionalUser(){ObjectId id=new ObjectId();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",id).append("wallet",100).append("status",true).append("isDeleted",false).append("__v",0));return id;}
    private com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor codActor(Map<String,ObjectId> g){return new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(g.get("user"),"user");}
    private Map<String,Object> codBody(){return Map.of("paymentMethod","COD","fullName","Synthetic User","address","Test Avenue","city","Mumbai","pincode","001234");}
    private com.vedicmeet.appserver.ecommerce.EcommerceCodService codCommands(boolean prepareIndex){if(prepareIndex)mongo.getCollection("ecommerce_orders").createIndex(new Document("orderNo",1),new com.mongodb.client.model.IndexOptions().unique(true));var constants=new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1");var catalog=new com.vedicmeet.appserver.ecommerce.EcommerceCatalogStore(mongo);var engine=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine(constants);var carts=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceCartStore(mongo,catalog,new com.vedicmeet.appserver.ecommerce.EcommerceCatalogService(catalog,constants),constants,engine),com.vedicmeet.appserver.ecommerce.EcommerceCartStore.class);var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceCodStore(mongo,carts,engine,new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels()),com.vedicmeet.appserver.ecommerce.EcommerceCodStore.class);var next=new java.util.concurrent.atomic.AtomicInteger(840000);return new com.vedicmeet.appserver.ecommerce.EcommerceCodService(store,new com.vedicmeet.appserver.ecommerce.EcommerceCartService(carts,true,true,true,"java"),true,true,true,"java",java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC),next::getAndIncrement);}

    @Test void ecommerceWalletRealOrderDebitLedgerAndCartCommitAsOneJourney(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var result=walletCheckout().pay(codBody(),actor);assertEquals("PAID",result.get("paymentStatus"));assertEquals("WALLET",result.get("paymentGateway"));assertEquals(0,((Number)result.get("walletBalance")).intValue());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments(new Document("transactionFor","ecommerce")));assertEquals(List.of(),mongo.getCollection("ecommerce_carts").find().first().get("items"));assertEquals(2,mongo.getCollection("ecommerce_events").countDocuments(new Document("eventType",new Document("$in",List.of("order_place","payment_wallet")))));assertEquals(0,mongo.getCollection(Collections.TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceWalletInsufficientBalanceKeepsAllFinancialRowsUntouched(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"quantity",2),actor);var error=assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceWalletPlan.Insufficient.class,()->walletCheckout().pay(codBody(),actor));assertEquals(100,((Number)error.result().get("shortfall")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,((List<?>)mongo.getCollection("ecommerce_carts").find().first().get("items")).size());
    }
    @Test void ecommerceWalletRequiredEventFailureRestoresDebitLedgerOrderAndCart(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);factory.getMongoDatabase().runCommand(new Document("collMod","ecommerce_events").append("validator",new Document("eventType",new Document("$ne","payment_wallet"))));assertThrows(RuntimeException.class,()->walletCheckout().pay(codBody(),actor));assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,((List<?>)mongo.getCollection("ecommerce_carts").find().first().get("items")).size());
    }
    @Test void ecommerceWalletConsultantCreditAndDurableNoticeShareThePurchaseTransaction(){
        var g=cartGraph();var actor=codActor(g);ObjectId cons=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",cons).append("wallet",5));seedCartCoupon(new Document("usageLimit",0).append("usedCount",0).append("consultantScope","SPECIFIC_CONSULTANTS").append("consultantIds",List.of(cons)).append("minConsultationMinutes",0).append("consultantShareType","FLAT").append("consultantShareValue",12));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);var result=walletCheckout().pay(codBody(),actor);assertEquals(true,result.get("consultantShareCredited"));assertEquals(false,result.get("consultantShareHeld"));assertEquals(17,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).first().get("wallet")).intValue());assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).countDocuments());assertEquals(0,mongo.getCollection(Collections.NOTIFICATIONS).countDocuments());assertEquals(10,((Number)result.get("walletBalance")).intValue());
    }
    @Test void ecommerceWalletOutboxFailureRollsBothBalancesAndLedgersBack(){
        var g=cartGraph();var actor=codActor(g);ObjectId cons=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",cons).append("wallet",5));seedCartCoupon(new Document("usageLimit",0).append("usedCount",0).append("consultantScope","SPECIFIC_CONSULTANTS").append("consultantIds",List.of(cons)).append("minConsultationMinutes",0).append("consultantShareType","FLAT").append("consultantShareValue",12));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);factory.getMongoDatabase().runCommand(new Document("collMod",com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).append("validator",new Document("syntheticRequired",true)));assertThrows(RuntimeException.class,()->walletCheckout().pay(codBody(),actor));assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());assertEquals(5,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());
    }
    @Test void ecommerceWalletConcurrentSameCartCanDebitOnlyOnce()throws Exception{
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var service=walletCheckout();var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);List<Future<Boolean>> jobs=new ArrayList<>();try{for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));try{service.pay(codBody(),actor);return true;}catch(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected failure){assertEquals("CART_EMPTY",failure.getMessage());return false;}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int committed=0;for(var job:jobs)if(job.get(30,TimeUnit.SECONDS))committed++;assertEquals(1,committed);assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceWalletLedgerValidationFailureCannotLeaveAnUnrecordedDebit(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("transactionFor",new Document("$ne","ecommerce"))));assertThrows(RuntimeException.class,()->walletCheckout().pay(codBody(),actor));assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());
    }
    @Test void ecommerceWalletNativeMongoPipelineSupportsLegacyNumericStringBalance(){
        var g=cartGraph();var actor=codActor(g);mongo.getCollection(Collections.USERS).updateOne(new Document("_id",g.get("user")),new Document("$set",new Document("wallet","100.50")));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var result=walletCheckout().pay(codBody(),actor);assertEquals(0.5,((Number)result.get("walletBalance")).doubleValue());Object stored=mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet");assertInstanceOf(Number.class,stored);assertEquals(0.5,((Number)stored).doubleValue());
    }
    @Test void ecommerceWalletUsesActualMongoRoundingRatherThanJavaPreReadSubtraction(){
        var g=cartGraph();var actor=codActor(g);mongo.getCollection(Collections.USERS).updateOne(new Document("_id",g.get("user")),new Document("$set",new Document("wallet",118.125)));mongo.getCollection("ecommerce_products").updateOne(new Document("_id",g.get("product")),new Document("$set",new Document("price",118.12).append("compareAtPrice",118.12)));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var result=walletCheckout().pay(codBody(),actor);assertEquals(0,((Number)result.get("walletBalance")).doubleValue());assertEquals(118.12,((Number)mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("transactionFor","ecommerce")).first().get("coins")).doubleValue());
    }
    @Test void ecommerceWalletCouponCapacityRaceCannotDebitTheLosingCustomer()throws Exception{
        var g=cartGraph();ObjectId second=codAdditionalUser();seedCartCoupon(new Document("usageLimit",1).append("usedCount",0));List<com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor> actors=List.of(codActor(g),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(second,"user"));for(var actor:actors)cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);var service=walletCheckout();var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);List<Future<Boolean>> jobs=new ArrayList<>();try{for(var actor:actors)jobs.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));try{service.pay(codBody(),actor);return true;}catch(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected rejected){assertTrue(rejected.getMessage().contains("usage limit")||rejected.getMessage().contains("COUPON_LIMIT"));return false;}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int count=0;for(var job:jobs)if(job.get(30,TimeUnit.SECONDS))count++;assertEquals(1,count);assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());double total=0;for(var actor:actors)total+=((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",actor.id())).first().get("wallet")).doubleValue();assertEquals(110,total);}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceCouponNoticeLeaseTakeoverRejectsStaleCheckpointWithoutFinancialEffects(){
        Date now=new Date();ObjectId order=new ObjectId();Document job=com.vedicmeet.appserver.ecommerce.EcommerceWalletPlan.notification(new Document("_id",order).append("consultantId",new ObjectId()).append("orderNo","VED-900001"),12,now);mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).insertOne(job);var store=new com.vedicmeet.appserver.ecommerce.EcommerceCouponNoticeStore(mongo);Document first=store.claim();assertNotNull(first);assertNull(store.claim());mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).updateOne(new Document("_id",order),new Document("$set",new Document("claimedAt",new Date(System.currentTimeMillis()-180_000))));Document second=store.claim();assertNotNull(second);assertNotEquals(first.get("claimToken"),second.get("claimToken"));assertThrows(IllegalStateException.class,()->store.acknowledge(first,"stale-hash"));store.acknowledge(second,"current-hash");store.complete(second,"DELIVERED");assertNull(store.claim());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(List.of("current-hash"),mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).find().first().get("sent"));
    }
    private com.vedicmeet.appserver.ecommerce.EcommerceWalletService walletCheckout(){
        var constants=new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1");var catalog=new com.vedicmeet.appserver.ecommerce.EcommerceCatalogStore(mongo);var engine=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine(constants);var carts=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceCartStore(mongo,catalog,new com.vedicmeet.appserver.ecommerce.EcommerceCatalogService(catalog,constants),constants,engine),com.vedicmeet.appserver.ecommerce.EcommerceCartStore.class);var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();var checkout=new com.vedicmeet.appserver.ecommerce.EcommerceCodStore(mongo,carts,engine,models);mongo.getCollection("ecommerce_orders").createIndex(new Document("orderNo",1),new com.mongodb.client.model.IndexOptions().unique(true));var admission=new com.vedicmeet.appserver.ecommerce.EcommerceCodService(checkout,new com.vedicmeet.appserver.ecommerce.EcommerceCartService(carts,true,true,true,"java"),true,true,true,"java");var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceWalletStore(mongo,carts,checkout,models),com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.class);var next=new java.util.concurrent.atomic.AtomicInteger(850000);return new com.vedicmeet.appserver.ecommerce.EcommerceWalletService(store,checkout,admission,true,true,java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC),next::getAndIncrement);
    }

    @Test void ecommerceOnlinePhonePeJourneyLinksOneOrderWithoutUserWalletDebit(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();Map<String,Object> payment=flow.service().initiate(codBody(),actor);Map<String,Object> order=flow.service().confirm(Map.of("paymentIntentId",payment.get("paymentIntentId")),actor);assertEquals("PAID",order.get("paymentStatus"));assertEquals("PHONEPE",order.get("paymentGateway"));assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",g.get("user"))).first().get("wallet")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.RECEIPTS).countDocuments());assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(List.of(),mongo.getCollection("ecommerce_carts").find().first().get("items"));assertEquals("ORDER_CREATED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find().first().get("status"));
    }
    @Test void ecommerceOnlineRazorpayBoundCallbackAndDuplicateReturnExactlySameOrder(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();Map<String,Object> input=new java.util.HashMap<>(codBody());input.put("gateway","RAZORPAY");var payment=flow.service().initiate(input,actor);var confirm=Map.<String,Object>of("paymentIntentId",payment.get("paymentIntentId"),"razorpay_order_id",payment.get("orderId"),"razorpay_payment_id","pay_TEST","razorpay_signature","a".repeat(64));var first=flow.service().confirm(confirm,actor);var second=flow.service().confirm(confirm,actor);assertEquals(first,second);assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.RECEIPTS).countDocuments());verify(flow.provider(),times(1)).status(any(),any());
    }
    @Test void ecommerceOnlineCouponReserveFinalizeAndPaidConsultantLedgerAreAtomic(){
        var g=cartGraph();var actor=codActor(g);ObjectId cons=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",cons).append("wallet",5));ObjectId coupon=seedCartCoupon(new Document("usageLimit",1).append("usedCount",0).append("reservedCount",0).append("consultantScope","SPECIFIC_CONSULTANTS").append("consultantIds",List.of(cons)).append("minConsultationMinutes",0).append("consultantShareType","FLAT").append("consultantShareValue",12));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);var flow=onlineFlow();var payment=flow.service().initiate(codBody(),actor);assertEquals(1,((Number)mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first().get("reservedCount")).intValue());flow.service().confirm(Map.of("paymentIntentId",payment.get("paymentIntentId")),actor);Document after=mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first();assertEquals(0,((Number)after.get("reservedCount")).intValue());assertEquals(1,((Number)after.get("usedCount")).intValue());assertEquals(17,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).first().get("wallet")).intValue());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments(new Document("transactionFor","ecommerce_coupon")));assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).countDocuments());
    }
    @Test void ecommerceOnlineOrderEventFailureRollsAllOrderEffectsBackButKeepsPaidProof(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var payment=flow.service().initiate(codBody(),actor);factory.getMongoDatabase().runCommand(new Document("collMod","ecommerce_events").append("validator",new Document("eventType",new Document("$ne","order_place"))));assertThrows(RuntimeException.class,()->flow.service().confirm(Map.of("paymentIntentId",payment.get("paymentIntentId")),actor));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(0,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.RECEIPTS).countDocuments());assertEquals(1,((List<?>)mongo.getCollection("ecommerce_carts").find().first().get("items")).size());Document cmd=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS).find().first();assertEquals("PAID",((Document)cmd.get("proof")).get("state"));assertEquals("PAYMENT_PENDING",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find().first().get("status"));
    }
    @Test void ecommerceOnlinePendingCreationDuplicateUsesSingleExternalDispatch(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var first=flow.service().initiate(codBody(),actor);var second=flow.service().initiate(codBody(),actor);assertEquals(first,second);verify(flow.provider()).create(any());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).countDocuments());
    }
    @Test void ecommerceOnlineConcurrentConfirmationCreatesOnlyOneOrderReceiptAndCouponUse()throws Exception{
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var payment=flow.service().initiate(codBody(),actor);var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);List<Future<Map<String,Object>>> jobs=new ArrayList<>();try{for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));return flow.service().confirm(Map.of("paymentIntentId",payment.get("paymentIntentId")),actor);}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var one=jobs.get(0).get(30,TimeUnit.SECONDS);var two=jobs.get(1).get(30,TimeUnit.SECONDS);assertEquals(one,two);assertEquals(1,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.RECEIPTS).countDocuments());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceOnlineCancelAndConfirmRaceCannotDowngradeCreatedOrderOrDoubleRelease()throws Exception{
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var payment=flow.service().initiate(codBody(),actor);var pool=Executors.newFixedThreadPool(2);CountDownLatch go=new CountDownLatch(1);try{Future<?> confirm=pool.submit(()->{try{assertTrue(go.await(10,TimeUnit.SECONDS));flow.service().confirm(Map.of("paymentIntentId",payment.get("paymentIntentId")),actor);}catch(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected expected){assertTrue(List.of("PAYMENT_FAILED","User cancelled").contains(expected.getMessage()));}catch(InterruptedException interrupted){throw new RuntimeException(interrupted);}});Future<?> cancel=pool.submit(()->{try{assertTrue(go.await(10,TimeUnit.SECONDS));flow.service().fail(Map.of("paymentIntentId",payment.get("paymentIntentId"),"reason","User cancelled"),actor);}catch(InterruptedException interrupted){throw new RuntimeException(interrupted);}});go.countDown();confirm.get(30,TimeUnit.SECONDS);cancel.get(30,TimeUnit.SECONDS);Document intent=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find().first();long orders=mongo.getCollection("ecommerce_orders").countDocuments();assertTrue(orders==0||orders==1);assertEquals(orders==1?"ORDER_CREATED":"PAYMENT_FAILED",intent.get("status"));assertEquals(orders,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.RECEIPTS).countDocuments());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceOnlineUnknownCreateIsDurableWithoutBlindRetry(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();doThrow(new IllegalStateException("synthetic transport timeout")).when(flow.provider()).create(any());for(int i=0;i<2;i++)assertEquals("PAYMENT_INIT_PENDING",assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->flow.service().initiate(codBody(),actor)).getMessage());verify(flow.provider()).create(any());assertEquals("UNKNOWN",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS).find().first().get("createState"));
    }
    @Test void ecommerceOnlineCartChangedAfterPaymentPersistsTerminalReviewWithoutCreatingAnOrder(){
        var g=cartGraph();var actor=codActor(g);var carts=cartCommands();carts.execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var payment=flow.service().initiate(codBody(),actor);carts.execute("add",Map.of("productId",g.get("product").toHexString()),actor);assertEquals("CART_CHANGED_AFTER_PAYMENT_INIT",assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->flow.service().confirm(Map.of("paymentIntentId",payment.get("paymentIntentId")),actor)).getMessage());Document intent=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find().first();assertEquals("ORDER_FAILED",intent.get("status"));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals("REVIEW",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS).find().first().get("state"));assertEquals(false,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.CLAIMS).find().first().get("active"));
    }
    @Test void ecommerceOnlineLatePaidFailedIntentRemainsFailedAndEntersReview(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var payment=flow.service().initiate(codBody(),actor);flow.service().fail(Map.of("paymentIntentId",payment.get("paymentIntentId"),"reason","User cancelled"),actor);flow.service().reconcileOne();assertEquals("PAYMENT_FAILED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find().first().get("status"));assertEquals("REVIEW",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS).find().first().get("state"));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceOnlineCreationAttachmentFailureRetainsObservedProviderId(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();factory.getMongoDatabase().runCommand(new Document("collMod","ecommerce_events").append("validator",new Document("eventType",new Document("$ne","payment_initiate"))));assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->flow.service().initiate(codBody(),actor));Document command=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS).find().first();assertEquals("UNKNOWN",command.get("createState"));assertNotNull(((Document)command.get("createObservation")).get("orderId"));assertEquals("INITIATED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find().first().get("status"));verify(flow.provider()).create(any());
    }
    @Test void ecommerceOnlineSameMillisecondNewCheckoutAfterCancellationSafelyAdvancesMerchantId(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();var first=flow.service().initiate(codBody(),actor);flow.service().fail(Map.of("paymentIntentId",first.get("paymentIntentId"),"reason","User cancelled"),actor);var second=flow.service().initiate(codBody(),actor);assertNotEquals(first.get("merchantOrderId"),second.get("merchantOrderId"));assertNotEquals(first.get("paymentIntentId"),second.get("paymentIntentId"));assertEquals(2,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).countDocuments());verify(flow.provider(),times(2)).create(any());
    }
    @Test void ecommerceOnlineUnrepresentableMinorAmountAbortsBeforeProviderAndIntentWrite(){
        var g=cartGraph();var actor=codActor(g);mongo.getCollection("ecommerce_products").updateOne(new Document("_id",g.get("product")),new Document("$set",new Document("price",0.004).append("compareAtPrice",0.004)));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();assertEquals("INVALID_PAYMENT_AMOUNT",assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->flow.service().initiate(codBody(),actor)).getMessage());verify(flow.provider(),never()).create(any());assertEquals(0,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).countDocuments());
    }
    @Test void ecommerceOnlinePrepareReplacesItsOwnExpiredClaimAndCouponReservationAtomically(){
        var g=cartGraph();var actor=codActor(g);ObjectId coupon=seedCartCoupon(new Document("usageLimit",1).append("usedCount",0).append("reservedCount",0));cartCommands().execute("add",Map.of("productId",g.get("product").toHexString(),"couponCode","SAVE"),actor);var flow=onlineFlow();var initial=flow.service().initiate(codBody(),actor);ObjectId oldId=new ObjectId(initial.get("paymentIntentId").toString());
        mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).updateOne(new Document("_id",oldId),new Document("$set",new Document("expiresAt",new java.util.Date(catalogNow().getTime()-1))));ObjectId next=new ObjectId();
        var replacement=flow.store().prepare(codBody(),actor,catalogNow(),next,"ECOM-REPLACEMENT",List.of("phonepe","razorpay"));assertEquals(next,replacement.intent().get("_id"));assertEquals("INITIATED",replacement.intent().get("status"));Document old=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find(new Document("_id",oldId)).first();assertEquals("PAYMENT_FAILED",old.get("status"));assertEquals("PAYMENT_EXPIRED",old.get("failureReason"));assertEquals(false,old.get("couponUsageReserved"));assertEquals(1,((Number)mongo.getCollection("ecommerce_coupons").find(new Document("_id",coupon)).first().get("reservedCount")).intValue());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.CLAIMS).countDocuments(new Document("intentId",next).append("active",true)));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());verify(flow.provider()).create(any());
    }
    @Test void ecommerceOnlineCorruptForeignExpiryRecordDoesNotBlockAnOwnedCheckout(){
        var g=cartGraph();var actor=codActor(g);cartCommands().execute("add",Map.of("productId",g.get("product").toHexString()),actor);var flow=onlineFlow();ObjectId bad=new ObjectId();java.util.Date before=new java.util.Date(catalogNow().getTime()-1);
        mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).insertOne(new Document("_id",bad).append("userId",new ObjectId()).append("status","PAYMENT_PENDING").append("orderId",null).append("expiresAt",before));mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.COMMANDS).insertOne(new Document("_id",bad).append("state","ACTIVE").append("createdAt",before).append("binding",new Document()));
        var payment=flow.service().initiate(codBody(),actor);assertNotNull(payment.get("paymentIntentId"));assertEquals("PAYMENT_PENDING",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).find(new Document("_id",bad)).first().get("status"));assertEquals(0,mongo.getCollection("ecommerce_orders").countDocuments());verify(flow.provider()).create(any());
    }
    private record OnlineFlow(com.vedicmeet.appserver.ecommerce.EcommerceOnlineService service,com.vedicmeet.appserver.ecommerce.EcommerceOnlineGateway provider,com.vedicmeet.appserver.ecommerce.EcommerceOnlineStore store){}
    private OnlineFlow onlineFlow(){
        var constants=new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1");var catalog=new com.vedicmeet.appserver.ecommerce.EcommerceCatalogStore(mongo);var engine=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine(constants);var carts=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceCartStore(mongo,catalog,new com.vedicmeet.appserver.ecommerce.EcommerceCatalogService(catalog,constants),constants,engine),com.vedicmeet.appserver.ecommerce.EcommerceCartStore.class);var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();var cod=new com.vedicmeet.appserver.ecommerce.EcommerceCodStore(mongo,carts,engine,models);var paid=new com.vedicmeet.appserver.ecommerce.EcommerceWalletStore(mongo,carts,cod,models);var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceOnlineStore(mongo,carts,engine,cod,models,paid),com.vedicmeet.appserver.ecommerce.EcommerceOnlineStore.class);
        mongo.getCollection("ecommerce_orders").createIndex(new Document("orderNo",1),new com.mongodb.client.model.IndexOptions().unique(true));mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.INTENTS).createIndex(new Document("merchantOrderId",1),new com.mongodb.client.model.IndexOptions().unique(true));
        var provider=mock(com.vedicmeet.appserver.ecommerce.EcommerceOnlineGateway.class);when(provider.create(any())).thenAnswer(invocation->{Document request=invocation.getArgument(0);String gateway=request.getString("gateway").toUpperCase(java.util.Locale.ROOT);Map<String,Object> result=new java.util.HashMap<>();result.put("gateway",gateway);result.put("orderId",("RAZORPAY".equals(gateway)?"order_":"OMO_")+new ObjectId().toHexString());result.put("amountPaise",request.get("amountPaise"));result.put("amount",request.get("paidAmount"));result.put("currency","INR");result.put("merchantOrderId",request.get("merchantOrderId"));result.put("receipt",request.get("merchantOrderId"));result.put("key","rzp_test_synthetic");result.put("token","synthetic-sdk-token");result.put("merchantId","TEST_MERCHANT");result.put("environment","SANDBOX");result.put("state","PENDING");result.put("expireAt",catalogNow().getTime()+1_200_000);return result;});when(provider.signature(anyString(),anyString(),anyString())).thenReturn(true);when(provider.status(any(),any())).thenAnswer(invocation->{Document intent=invocation.getArgument(0);return new com.vedicmeet.appserver.ecommerce.EcommerceOnlineGateway.Proof("PAID",intent.getString("gateway"),intent.getString("gatewayOrderId"),"RAZORPAY".equals(intent.get("gateway"))?"pay_TEST":"TXN_TEST",((Number)intent.get("amountPaise")).longValue(),"INR",intent.getString("merchantOrderId"),catalogNow());});
        var gateways=mock(com.vedicmeet.appserver.payment.GatewayService.class);when(gateways.getActivePaymentGateways()).thenReturn(List.of("phonepe","razorpay"));var owner=new com.vedicmeet.appserver.ecommerce.EcommerceWalletService(paid,cod,new com.vedicmeet.appserver.ecommerce.EcommerceCodService(cod,new com.vedicmeet.appserver.ecommerce.EcommerceCartService(carts,true,true,true,"java"),true,true,true,"java"),true,true);var next=new java.util.concurrent.atomic.AtomicInteger(860000);return new OnlineFlow(new com.vedicmeet.appserver.ecommerce.EcommerceOnlineService(store,owner,provider,gateways,true,true,java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC),next::getAndIncrement),provider,store);
    }

    @Test void ecommerceHistoryCreditsExactlyOnceAcrossRepeatedReads(){
        var f=historyFinance();f.finance().settle(f.order(),f.actor(),catalogNow());f.finance().settle(f.order(),f.actor(),catalogNow());assertEquals(112.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",f.consultant())).first().get("wallet")).doubleValue());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).countDocuments());assertEquals(0,((Number)mongo.getCollection("ecommerce_orders").find(new Document("_id",f.order())).first().get("__v")).intValue());
    }
    @Test void ecommerceHistoryReversalAndRepeatDoNotDoubleDebit(){
        var f=historyFinance();f.finance().settle(f.order(),f.actor(),catalogNow());mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("orderStatus","CANCELLED")));f.finance().settle(f.order(),f.actor(),catalogNow());f.finance().settle(f.order(),f.actor(),catalogNow());assertEquals(100.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",f.consultant())).first().get("wallet")).doubleValue());assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceHistoryConcurrentReadersProduceOneCreditAndNotice()throws Exception{
        var f=historyFinance();var reads=new com.vedicmeet.appserver.ecommerce.EcommerceHistoryStore(mongo);var service=new com.vedicmeet.appserver.ecommerce.EcommerceHistoryService(reads,f.finance(),new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels(),mock(com.vedicmeet.appserver.ecommerce.EcommerceWalletService.class),true,true,"java",java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC));var pool=Executors.newFixedThreadPool(2);CountDownLatch go=new CountDownLatch(1);try{List<Future<?>> tasks=new ArrayList<>();for(int i=0;i<2;i++)tasks.add(pool.submit(()->{try{assertTrue(go.await(10,TimeUnit.SECONDS));service.detail(f.order(),f.actor());}catch(InterruptedException e){throw new RuntimeException(e);}}));go.countDown();for(var task:tasks)task.get(30,TimeUnit.SECONDS);assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).countDocuments());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceHistoryRequiredNoticeFailureRollsBackEveryFinancialEffect(){
        var f=historyFinance();factory.getMongoDatabase().runCommand(new Document("collMod",com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).append("validator",new Document("title",new Document("$eq","not-a-credit-title"))));assertThrows(RuntimeException.class,()->f.finance().settle(f.order(),f.actor(),catalogNow()));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(100.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",f.consultant())).first().get("wallet")).doubleValue());assertEquals(false,mongo.getCollection("ecommerce_orders").find(new Document("_id",f.order())).first().get("consultantShareCredited"));
    }
    @Test void ecommerceHistoryAmbiguousLegacyCreditIsReviewNotAnotherCredit(){
        var f=historyFinance();var order=mongo.getCollection("ecommerce_orders").find(new Document("_id",f.order())).first();var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(models.ledger(com.vedicmeet.appserver.ecommerce.EcommerceSharePlan.ledger(order,com.vedicmeet.appserver.ecommerce.EcommerceSharePlan.Action.CREDIT,new ObjectId(),catalogNow()),catalogNow()));assertEquals("ECOMMERCE_SHARE_FINANCIAL_REVIEW_REQUIRED",assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->f.finance().settle(f.order(),f.actor(),catalogNow())).getMessage());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(false,mongo.getCollection("ecommerce_orders").find(new Document("_id",f.order())).first().get("consultantShareCredited"));
    }
    @Test void ecommerceHistorySourceReversalMayTakeConsultantWalletBelowZero(){
        var f=historyFinance();f.finance().settle(f.order(),f.actor(),catalogNow());mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",f.consultant()),new Document("$set",new Document("wallet",0)));mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("orderStatus","RETURNED")));f.finance().settle(f.order(),f.actor(),catalogNow());assertEquals(-12,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",f.consultant())).first().get("wallet")).intValue());
    }
    @Test void ecommerceHistoryRecreditCannotReviveAnOldNotification(){
        var f=historyFinance();f.finance().settle(f.order(),f.actor(),catalogNow());Document old=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).find().first();mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("orderStatus","RTO")));f.finance().settle(f.order(),f.actor(),catalogNow());mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("orderStatus","PLACED")));f.finance().settle(f.order(),f.actor(),catalogNow());var notices=new com.vedicmeet.appserver.ecommerce.EcommerceCouponNoticeStore(mongo);assertFalse(notices.stillCredited(old));Document latest=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).find(new Document("creditGeneration",2)).first();assertTrue(notices.stillCredited(latest));assertEquals(3,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceHistoryForeignOrderCannotBeSettled(){var f=historyFinance();ObjectId other=new ObjectId();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",other).append("status",true).append("isDeleted",false));assertEquals("ORDER_NOT_FOUND",assertThrows(com.vedicmeet.appserver.ecommerce.EcommerceValues.Rejected.class,()->f.finance().settle(f.order(),new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor(other,"user"),catalogNow())).getMessage());}
    private record HistoryFinance(ObjectId order,ObjectId consultant,com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.Actor actor,com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore finance){}
    private HistoryFinance historyFinance(){
        var g=cartGraph();var actor=codActor(g);ObjectId consultant=new ObjectId(),order=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",consultant).append("wallet",100.25));var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();mongo.getCollection("ecommerce_orders").insertOne(models.document(new Document("_id",order).append("userId",actor.id()).append("orderNo","HISTORY-"+order).append("consultantId",consultant).append("consultantShareAmount",12).append("consultantShareHeld",true).append("consultantShareCredited",false).append("paymentStatus","PAID").append("orderStatus","PLACED").append("createdAt",catalogNow()).append("updatedAt",catalogNow()).append("__v",0),catalogNow()));
        var constants=new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1");var catalog=new com.vedicmeet.appserver.ecommerce.EcommerceCatalogStore(mongo);var engine=new com.vedicmeet.appserver.ecommerce.EcommerceCartEngine(constants);var carts=new com.vedicmeet.appserver.ecommerce.EcommerceCartStore(mongo,catalog,new com.vedicmeet.appserver.ecommerce.EcommerceCatalogService(catalog,constants),constants,engine);var finance=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore(mongo,carts,models),com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore.class);return new HistoryFinance(order,consultant,actor,finance);
    }

    @Test void ecommerceCancellationCommitsOneRefundAndOneHistoryEntryOnRepeatedRequest(){
        var f=cancelFlow();f.service().cancel(Map.of("id",f.order()),f.admin());f.service().cancel(Map.of("orderId",f.order()),f.admin());assertEquals(100,cancelBalance(f));assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());Document order=cancelOrder(f);assertEquals("CANCELLED",order.get("orderStatus"));assertEquals(true,order.get("walletRefunded"));assertEquals(1,((Number)order.get("__v")).intValue());assertEquals(1,((List<?>)order.get("statusHistory")).size());assertEquals("COMPLETED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).find().first().get("phase"));
    }
    @Test void ecommerceCancellationConcurrentAdminsCannotCreditTwice()throws Exception{
        var f=cancelFlow();var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);List<Future<?>> jobs=new ArrayList<>();try{for(int i=0;i<2;i++)jobs.add(pool.submit(()->{ready.countDown();try{assertTrue(go.await(10,TimeUnit.SECONDS));f.service().cancel(Map.of("id",f.order()),f.admin());}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new AssertionError(interrupted);}}));assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();for(var job:jobs)job.get(30,TimeUnit.SECONDS);assertEquals(100,cancelBalance(f));assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,((List<?>)cancelOrder(f).get("statusHistory")).size());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceCancellationRefundLedgerFailureRollsBackNativeWalletOrderAndHistory(){
        var f=cancelFlow();factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("transactionType",new Document("$ne",0))));assertThrows(RuntimeException.class,()->f.service().cancel(Map.of("id",f.order()),f.admin()));assertEquals(0,cancelBalance(f));assertEquals("PLACED",cancelOrder(f).get("orderStatus"));assertEquals(false,cancelOrder(f).get("walletRefunded"));assertEquals(0,((List<?>)cancelOrder(f).get("statusHistory")).size());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals("CONFIRMED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).find().first().get("phase"));
    }
    @Test void ecommerceCancellationMissingDebitCannotCreateMoney(){var f=cancelFlow();mongo.getCollection(Collections.WALLET_TRANSACTIONS).deleteMany(new Document());assertThrows(RuntimeException.class,()->f.service().cancel(Map.of("id",f.order()),f.admin()));assertEquals(0,cancelBalance(f));assertEquals("PLACED",cancelOrder(f).get("orderStatus"));}
    @Test void ecommerceCancellationRefundSupportsDeletedBlockedCustomerWithoutImpersonatingLogin(){var f=cancelFlow();mongo.getCollection(Collections.USERS).updateOne(new Document("_id",f.user()),new Document("$set",new Document("status",false).append("isDeleted",true)));f.service().cancel(Map.of("id",f.order()),f.admin());assertEquals(100,cancelBalance(f));}
    @Test void ecommerceCancellationUsesNativeMongoRoundingOnLegacyStringWallet(){var f=cancelFlow();mongo.getCollection(Collections.USERS).updateOne(new Document("_id",f.user()),new Document("$set",new Document("wallet","0.125")));f.service().cancel(Map.of("id",f.order()),f.admin());assertEquals(100.12,cancelBalance(f));}
    @Test void ecommerceCancellationRecountsCouponOnlyAfterNativeCancellation(){
        var f=cancelFlow();ObjectId coupon=new ObjectId();mongo.getCollection("ecommerce_coupons").insertOne(new Document("_id",coupon).append("code","SAVE").append("__v",0).append("usedCount",1));mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("couponId",coupon).append("couponCode","SAVE")));f.service().cancel(Map.of("id",f.order()),f.admin());assertEquals(0,((Number)mongo.getCollection("ecommerce_coupons").find().first().get("usedCount")).intValue());
    }
    @Test void ecommerceCancellationLateRefundFailureAlsoRollsBackCouponRecount(){
        var f=cancelFlow();ObjectId coupon=new ObjectId();mongo.getCollection("ecommerce_coupons").insertOne(new Document("_id",coupon).append("code","SAVE").append("__v",0).append("usedCount",1));mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("couponId",coupon).append("couponCode","SAVE")));factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("transactionType",new Document("$ne",0))));assertThrows(RuntimeException.class,()->f.service().cancel(Map.of("id",f.order()),f.admin()));assertEquals(1,((Number)mongo.getCollection("ecommerce_coupons").find().first().get("usedCount")).intValue());assertEquals("PLACED",cancelOrder(f).get("orderStatus"));assertEquals(0,cancelBalance(f));
    }
    @Test void ecommerceCancellationUnknownRemoteOutcomeRecoversByReadWithoutAnotherPost(){
        var f=cancelFlow();mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.order()),new Document("$set",new Document("shiprocketOrderId",12345)));doThrow(new IllegalStateException("synthetic timeout")).when(f.gateway()).cancel(any());assertThrows(RuntimeException.class,()->f.service().cancel(Map.of("id",f.order()),f.admin()));assertEquals("PLACED",cancelOrder(f).get("orderStatus"));mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).updateOne(new Document("_id",f.order()),new Document("$set",new Document("nextAttemptAt",catalogNow())));f.service().reconcileOne();assertEquals("CANCELLED",cancelOrder(f).get("orderStatus"));assertEquals(100,cancelBalance(f));verify(f.gateway()).cancel(any());verify(f.gateway()).inspect(any());
    }
    @Test void ecommerceCancellationStolenRecoveryLeaseCannotFinalizeFunds(){var f=cancelFlow();f.store().prepare(f.order(),"reason",f.admin(),catalogNow());Document job=f.store().claim(catalogNow());mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).updateOne(new Document("_id",f.order()),new Document("$set",new Document("leaseToken","replacement-owner")));assertThrows(RuntimeException.class,()->f.store().complete(f.order(),catalogNow(),job));assertEquals(0,cancelBalance(f));assertEquals("PLACED",cancelOrder(f).get("orderStatus"));}
    private record CancelFlow(ObjectId order,ObjectId user,com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.Admin admin,com.vedicmeet.appserver.ecommerce.EcommerceCancelStore store,com.vedicmeet.appserver.ecommerce.EcommerceCancelService service,com.vedicmeet.appserver.ecommerce.EcommerceShippingGateway gateway){}
    private CancelFlow cancelFlow(){
        var g=cartGraph();ObjectId order=new ObjectId(),admin=new ObjectId(),debit=new ObjectId();var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();mongo.getCollection(Collections.ADMINS).insertOne(new Document("_id",admin).append("status",true).append("isDeleted",false));mongo.getCollection(Collections.USERS).updateOne(new Document("_id",g.get("user")),new Document("$set",new Document("wallet",0)));String number="CANCEL-"+order;
        mongo.getCollection("ecommerce_orders").insertOne(models.document(new Document("_id",order).append("userId",g.get("user")).append("orderNo",number).append("merchantOrderId","M-"+order).append("total",100).append("walletTransactionId",debit).append("paymentMethod","WALLET").append("paymentStatus","PAID").append("orderStatus","PLACED").append("createdAt",catalogNow()).append("updatedAt",catalogNow()).append("__v",0),catalogNow()));mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(models.ledger(new Document("_id",debit).append("userId",g.get("user")).append("userType","user").append("transactionFor","ecommerce").append("transactionType",1).append("coins",100).append("meta",new Document("source","ecommerce_wallet_debit").append("orderId",order).append("orderNo",number).append("merchantOrderId","M-"+order)),catalogNow()));
        var shares=new com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore(mongo,null,models);var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceCancelStore(mongo,models,shares),com.vedicmeet.appserver.ecommerce.EcommerceCancelStore.class);var gateway=mock(com.vedicmeet.appserver.ecommerce.EcommerceShippingGateway.class);when(gateway.inspect(any())).thenAnswer(i->{Document o=i.getArgument(0);return new com.vedicmeet.appserver.ecommerce.EcommerceShippingGateway.Proof("CONFIRMED",com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.providerId(o),com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.channel(o),catalogNow());});var owner=mock(com.vedicmeet.appserver.ecommerce.EcommerceHistoryService.class);var service=new com.vedicmeet.appserver.ecommerce.EcommerceCancelService(store,gateway,models,owner,true,true,java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC));return new CancelFlow(order,g.get("user"),new com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.Admin(admin,"admin",null),store,service,gateway);
    }
    private Document cancelOrder(CancelFlow flow){return mongo.getCollection("ecommerce_orders").find(new Document("_id",flow.order())).first();}
    private double cancelBalance(CancelFlow flow){return ((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",flow.user())).first().get("wallet")).doubleValue();}

    @Test void ecommerceAdminCatalogCreateUpdateSoftDeleteUseNativeBsonAndSourceDefaults(){
        var f=adminStoreFlow();Map<?,?> created=(Map<?,?>)f.service().upsert("category",true,Map.of("title"," Test Gems ","description","old"),Map.of(),f.admin());ObjectId id=new ObjectId(created.get("_id").toString());Document row=mongo.getCollection("ecommerce_categories").find(new Document("_id",id)).first();assertEquals("Test Gems",row.get("title"));assertEquals("test-gems",row.get("slug"));assertInstanceOf(Date.class,row.get("createdAt"));f.service().upsert("category",false,Map.of("id",id,"title","Changed"),Map.of(),f.admin());row=mongo.getCollection("ecommerce_categories").find(new Document("_id",id)).first();assertEquals("",row.get("description"));assertEquals(0,((Number)row.get("__v")).intValue());f.service().status("category",Map.of("id",id),true,f.admin());assertEquals(0,((List<?>)f.service().adminList(Map.of("type","category"),f.admin()).get("list")).size());assertEquals(1,mongo.getCollection("ecommerce_categories").countDocuments());
    }
    @Test void ecommerceAdminUniqueSlugFailureRollsBackTheNativeAuthorityFence(){
        var f=adminStoreFlow();f.service().upsert("category",true,Map.of("title","Same"),Map.of(),f.admin());assertThrows(RuntimeException.class,()->f.service().upsert("category",true,Map.of("title","Same"),Map.of(),f.admin()));assertEquals(1,mongo.getCollection("ecommerce_categories").countDocuments());Document admin=mongo.getCollection(Collections.ADMINS).find(new Document("_id",f.admin().id())).first();assertEquals(1,((Number)admin.get("javaEcommerceAdminFence")).intValue());
    }
    @Test void ecommerceAdminBlockedNativeAdminCannotWriteWithStaleHttpIdentity(){
        var f=adminStoreFlow();mongo.getCollection(Collections.ADMINS).updateOne(new Document("_id",f.admin().id()),new Document("$set",new Document("status",false)));assertThrows(RuntimeException.class,()->f.service().upsert("category",true,Map.of("title","Blocked"),Map.of(),f.admin()));assertEquals(0,mongo.getCollection("ecommerce_categories").countDocuments());
    }
    @Test void ecommerceAdminCouponEditPreservesNativeUsageAndReservationCounters(){
        var f=adminStoreFlow();Map<String,Object> body=Map.of("code","SAVE","discountType","FLAT","discountValue",2,"consultantScope","SPECIFIC_CONSULTANTS");Map<?,?> created=(Map<?,?>)f.service().upsert("coupon",true,body,Map.of(),f.admin());ObjectId id=new ObjectId(created.get("_id").toString());mongo.getCollection("ecommerce_coupons").updateOne(new Document("_id",id),new Document("$set",new Document("usedCount",5).append("reservedCount",2)));Map<String,Object> update=new java.util.HashMap<>(body);update.put("id",id);update.put("usedCount",0);update.put("reservedCount",0);f.service().upsert("coupon",false,update,Map.of(),f.admin());Document row=mongo.getCollection("ecommerce_coupons").find(new Document("_id",id)).first();assertEquals(5,((Number)row.get("usedCount")).intValue());assertEquals(2,((Number)row.get("reservedCount")).intValue());assertEquals(0,((Number)row.get("__v")).intValue());
    }
    @Test void ecommerceAdminSourceCouponCreateEnumFailureCannotLeaveARecordOrAdminFence(){
        var f=adminStoreFlow();assertThrows(RuntimeException.class,()->f.service().upsert("coupon",true,Map.of("code","SAVE","discountType","FLAT","discountValue",2),Map.of(),f.admin()));assertEquals(0,mongo.getCollection("ecommerce_coupons").countDocuments());assertFalse(mongo.getCollection(Collections.ADMINS).find(new Document("_id",f.admin().id())).first().containsKey("javaEcommerceAdminFence"));
    }
    @Test void ecommerceAdminOrderListCreditsOnceWithoutImpersonatingTheCustomer(){
        var h=historyFinance();var f=adminStoreFlow();for(int i=0;i<2;i++)assertEquals(1,((List<?>)f.service().adminList(Map.of("type","order"),f.admin()).get("list")).size());assertEquals(112.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",h.consultant())).first().get("wallet")).doubleValue());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).countDocuments());
    }
    @Test void ecommerceAdminOrderListRequiredNoticeFailureRollsBackFinancialChanges(){
        var h=historyFinance();var f=adminStoreFlow();factory.getMongoDatabase().runCommand(new Document("collMod",com.vedicmeet.appserver.ecommerce.EcommerceWalletStore.NOTICES).append("validator",new Document("requiredSyntheticMarker",new Document("$exists",true))));assertEquals(1,((List<?>)f.service().adminList(Map.of("type","order"),f.admin()).get("list")).size());assertEquals(100.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",h.consultant())).first().get("wallet")).doubleValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(false,mongo.getCollection("ecommerce_orders").find(new Document("_id",h.order())).first().get("consultantShareCredited"));
    }
    @Test void ecommerceAdminTrackingUsesRealGroupingButReturnsTheWholeMatchingGroupHistory(){
        var f=adminStoreFlow();for(int i=0;i<2;i++)mongo.getCollection("ecommerce_events").insertOne(new Document("_id",new ObjectId()).append("userId",null).append("deviceId","synthetic-device").append("eventType",i==0?"open":"view").append("screen","store").append("createdAt",new Date(catalogNow().getTime()-i*1000L)));Map<String,Object> result=f.service().adminList(Map.of("type","tracking","search","open"),f.admin());assertEquals(1,((Number)result.get("total")).intValue());Map<?,?> group=(Map<?,?>)((List<?>)result.get("list")).get(0);assertEquals(1,((Number)group.get("totalEvents")).intValue());assertEquals(2,((List<?>)group.get("events")).size());assertEquals("device:synthetic-device",group.get("_id"));
    }
    @Test void ecommerceAdminFailedWriteAfterSyntheticUploadCreatesAReviewNotADelete(){
        var f=adminStoreFlow();f.service().upsert("category",true,Map.of("title","Duplicate"),Map.of(),f.admin());when(f.media().upload(any(org.springframework.web.multipart.MultipartFile.class),anyString())).thenReturn("synthetic/ecommerce/new.jpg");var file=new org.springframework.mock.web.MockMultipartFile("image","a.jpg","image/jpeg",new byte[]{1});assertThrows(RuntimeException.class,()->f.service().upsert("category",true,Map.of("title","Duplicate"),Map.of("image",List.of(file)),f.admin()));assertEquals(1,mongo.getCollection("ecommerce_categories").countDocuments());assertEquals("REVIEW_REQUIRED",mongo.getCollection(Collections.JAVA_MEDIA_RECONCILIATION).find().first().get("status"));
    }
    @Test void ecommerceAdminGenericDeleteCannotCancelAnOrderOrMoveAnyWallet(){
        var f=adminStoreFlow();for(String type:List.of("order","tracking"))assertThrows(RuntimeException.class,()->f.service().status(type,Map.of("id",new ObjectId()),true,f.admin()));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).countDocuments());
    }
    @Test void ecommerceAdminCouponEditCannotOverwriteAConcurrentReservationIncrement()throws Exception{
        var f=adminStoreFlow();Map<String,Object> body=new java.util.HashMap<>(Map.of("code","SAVE","discountType","FLAT","discountValue",2,"consultantScope","SPECIFIC_CONSULTANTS"));Map<?,?> created=(Map<?,?>)f.service().upsert("coupon",true,body,Map.of(),f.admin());ObjectId id=new ObjectId(created.get("_id").toString());mongo.getCollection("ecommerce_coupons").updateOne(new Document("_id",id),new Document("$set",new Document("usedCount",5).append("reservedCount",2)));body.put("id",id);body.put("usedCount",0);body.put("reservedCount",0);var pool=Executors.newFixedThreadPool(2);CountDownLatch ready=new CountDownLatch(2),go=new CountDownLatch(1);try{Future<?> edit=pool.submit(()->{ready.countDown();try{assertTrue(go.await(10,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}f.service().upsert("coupon",false,body,Map.of(),f.admin());});Future<?> reserve=pool.submit(()->{ready.countDown();try{assertTrue(go.await(10,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}mongo.getCollection("ecommerce_coupons").updateOne(new Document("_id",id),new Document("$inc",new Document("reservedCount",1)));});assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();edit.get(30,TimeUnit.SECONDS);reserve.get(30,TimeUnit.SECONDS);Document row=mongo.getCollection("ecommerce_coupons").find(new Document("_id",id)).first();assertEquals(5,((Number)row.get("usedCount")).intValue());assertEquals(3,((Number)row.get("reservedCount")).intValue());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());}finally{go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void ecommerceAdminOrderListRetainsNativeVersionAcrossCreditReverseAndRecredit(){
        var h=historyFinance();var f=adminStoreFlow();f.service().adminList(Map.of("type","order"),f.admin());mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",h.order()),new Document("$set",new Document("orderStatus","RTO")));f.service().adminList(Map.of("type","order"),f.admin());assertEquals(100.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",h.consultant())).first().get("wallet")).doubleValue());mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",h.order()),new Document("$set",new Document("orderStatus","PLACED")));f.service().adminList(Map.of("type","order"),f.admin());assertEquals(112.25,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",h.consultant())).first().get("wallet")).doubleValue());assertEquals(3,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(2,((Number)mongo.getCollection("ecommerce_orders").find(new Document("_id",h.order())).first().get("javaEcommerceCreditGeneration")).intValue());
    }
    private record AdminStoreFlow(com.vedicmeet.appserver.ecommerce.EcommerceAdminService service,com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.Admin admin,com.vedicmeet.appserver.media.MediaUploadService media){}
    private AdminStoreFlow adminStoreFlow(){
        var models=new com.vedicmeet.appserver.ecommerce.EcommerceAdminModels("https://media.example.invalid/");var orders=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceAdminStore(mongo,models,new com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore(mongo,null,orders)),com.vedicmeet.appserver.ecommerce.EcommerceAdminStore.class);for(String type:List.of("category","product","coupon"))mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceAdminModels.collection(type)).createIndex(new Document("coupon".equals(type)?"code":"slug",1),new com.mongodb.client.model.IndexOptions().unique(true));ObjectId admin=new ObjectId();mongo.getCollection(Collections.ADMINS).insertOne(new Document("_id",admin).append("status",true).append("isDeleted",false));var media=mock(com.vedicmeet.appserver.media.MediaUploadService.class);var owner=mock(com.vedicmeet.appserver.ecommerce.EcommerceHistoryService.class);return new AdminStoreFlow(new com.vedicmeet.appserver.ecommerce.EcommerceAdminService(store,models,orders,media,owner,true,true,"java",java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC)),new com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.Admin(admin,"admin",null),media);
    }

    @Test void ecommerceEventInsertUsesNativeBsonAndSourceMinimizedDefaults(){
        var flow=eventFlow();flow.activation();var result=flow.track(Map.of(),null,"qa-device","android");Document stored=mongo.getCollection("ecommerce_events").find().first();assertNotNull(stored);assertInstanceOf(ObjectId.class,stored.get("_id"));assertInstanceOf(Date.class,stored.get("createdAt"));assertNull(stored.get("userId"));assertFalse(stored.containsKey("metadata"));assertEquals("qa-device",stored.get("deviceId"));assertEquals("event",result.get("eventType"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceEventGuestCannotForgeIdentityOrStoreNestedCredentialMetadata(){
        var flow=eventFlow();flow.track(Map.of("userId",new ObjectId().toHexString(),"metadata",Map.of("access_token","synthetic-private","nested",List.of(Map.of("api-key","synthetic-private","safe",1)))),null,null,null);Document row=mongo.getCollection("ecommerce_events").find().first();assertNull(row.get("userId"));assertFalse(row.toJson().contains("synthetic-private"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void ecommerceEventSeparateRequestsRemainSeparateAndIdentityIsBson(){
        var flow=eventFlow();ObjectId user=new ObjectId(),product=new ObjectId();for(int i=0;i<2;i++)flow.track(Map.of("eventType","view","productId",product.toHexString()),user,null,null);assertEquals(2,mongo.getCollection("ecommerce_events").countDocuments(new Document("userId",user).append("productId",product)));assertEquals(0,mongo.getCollection(Collections.USERS).countDocuments());
    }
    @Test void ecommerceEventIndexActivationNeverCreatesMissingIndexes(){
        var flow=eventFlow();mongo.getCollection("ecommerce_events").dropIndex("eventType_1_createdAt_-1");assertThrows(RuntimeException.class,flow::activation);assertEquals(0,mongo.getCollection("ecommerce_events").countDocuments());assertFalse(mongo.getCollection("ecommerce_events").listIndexes().into(new ArrayList<>()).stream().anyMatch(i->"eventType_1_createdAt_-1".equals(i.get("name"))));
    }
    private com.vedicmeet.appserver.ecommerce.EcommerceEventService eventFlow(){
        for(String key:List.of("userId","eventType","productId"))mongo.getCollection("ecommerce_events").createIndex(new Document(key,1).append("createdAt",-1));var store=new com.vedicmeet.appserver.ecommerce.EcommerceEventStore(mongo);return new com.vedicmeet.appserver.ecommerce.EcommerceEventService(store,new com.vedicmeet.appserver.ecommerce.EcommerceAdminModels(""),true,true,"java",java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC));
    }

    @Test void ecommerceShipmentFourOperationsPersistBsonHistoryAndCompletedCommands(){
        var f=shippingFlow("LEGACY_SYNC");for(var op:com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.values())f.service().execute(op,Map.of("id",f.base().order()),"key-"+op,f.base().admin());Document order=cancelOrder(f.base());assertEquals(4,((List<?>)order.get("statusHistory")).size());assertEquals(4,((Number)order.get("__v")).intValue());assertFalse(order.containsKey(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.POINTER));assertEquals(4,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).countDocuments(new Document("phase","COMPLETED")));Map<?,?> entry=(Map<?,?>)((List<?>)order.get("statusHistory")).get(0);assertInstanceOf(Date.class,entry.get("createdAt"));assertInstanceOf(Date.class,entry.get("updatedAt"));assertEquals(0,cancelBalance(f.base()));
    }
    @Test void ecommerceShipmentKeyedRetryCannotRepeatHistoryOrExternalMutation(){
        var f=shippingFlow("LEGACY_SYNC");shippingIds(f);for(int i=0;i<2;i++)f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.AWB,Map.of("id",f.base().order()),"same",f.base().admin());assertEquals(1,((List<?>)cancelOrder(f.base()).get("statusHistory")).size());verify(f.gateway(),times(1)).dispatch(any(),any(),any());
    }
    @Test void ecommerceShipmentApprovedAtomicModeCancelsRefundsAndReceiptsInOneTransaction(){
        var f=shippingFlow("ATOMIC_ALL");shippingIds(f);shippingCancelled(f);for(int i=0;i<2;i++)f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.SYNC,Map.of("id",f.base().order()),"cancel",f.base().admin());Document order=cancelOrder(f.base());assertEquals(100,cancelBalance(f.base()));assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(true,order.get("walletRefunded"));assertEquals("SHIPROCKET",order.get("cancelSource"));assertNull(order.get("cancelledBy"));assertEquals(1,((List<?>)order.get("statusHistory")).size());
    }
    @Test void ecommerceShipmentFailedRefundLedgerRollsBackOrderWalletAndCompletion(){
        var f=shippingFlow("ATOMIC_ALL");shippingIds(f);shippingCancelled(f);factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("transactionType",new Document("$ne",0))));assertThrows(RuntimeException.class,()->f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.SYNC,Map.of("id",f.base().order()),"cancel",f.base().admin()));assertEquals(0,cancelBalance(f.base()));assertEquals("PLACED",cancelOrder(f.base()).get("orderStatus"));assertEquals(0,((List<?>)cancelOrder(f.base()).get("statusHistory")).size());assertEquals("VERIFIED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).find().first().get("phase"));assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceShipmentExplicitLegacyModePreservesSourceSyncNoRefund(){
        var f=shippingFlow("LEGACY_SYNC");shippingIds(f);shippingCancelled(f);f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.SYNC,Map.of("id",f.base().order()),"cancel",f.base().admin());assertEquals("CANCELLED",cancelOrder(f.base()).get("orderStatus"));assertEquals(false,cancelOrder(f.base()).get("walletRefunded"));assertEquals(0,cancelBalance(f.base()));assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void ecommerceShipmentAndCancellationSerializeOnTheOrderAcrossDifferentAdmins()throws Exception{
        var f=shippingFlow("LEGACY_SYNC");ObjectId other=new ObjectId();mongo.getCollection(Collections.ADMINS).insertOne(new Document("_id",other).append("status",true));var actor=new com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.Admin(other,"admin",null);var start=new java.util.concurrent.CountDownLatch(1);var executor=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{var a=executor.submit(()->{try{start.await();f.base().store().prepare(f.base().order(),"reason",f.base().admin(),catalogNow());return true;}catch(Exception rejected){return false;}});var b=executor.submit(()->{try{start.await();f.store().prepare(f.base().order(),"SHIPMENT:race",com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.input(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.CREATE,Map.of()),actor,catalogNow());return true;}catch(Exception rejected){return false;}});start.countDown();assertTrue(a.get(20,TimeUnit.SECONDS)^b.get(20,TimeUnit.SECONDS));assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).countDocuments()+mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).countDocuments());assertEquals(0,cancelBalance(f.base()));}finally{executor.shutdownNow();}
    }
    @Test void ecommerceShipmentConcurrentAdmissionsHaveOneActivePointerAndCommand()throws Exception{
        var f=shippingFlow("LEGACY_SYNC");ObjectId other=new ObjectId();mongo.getCollection(Collections.ADMINS).insertOne(new Document("_id",other).append("status",true));var start=new java.util.concurrent.CountDownLatch(1);var executor=java.util.concurrent.Executors.newFixedThreadPool(2);try{var tasks=new ArrayList<java.util.concurrent.Future<?>>();for(int i=0;i<2;i++){int index=i;tasks.add(executor.submit(()->{try{start.await();f.store().prepare(f.base().order(),"SHIPMENT:"+index,com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.input(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.CREATE,Map.of()),index==0?f.base().admin():new com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.Admin(other,"admin",null),catalogNow());}catch(Exception rejected){}}));}start.countDown();for(var task:tasks)task.get(20,TimeUnit.SECONDS);assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).countDocuments());assertNotNull(cancelOrder(f.base()).get(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.POINTER));}finally{executor.shutdownNow();}
    }
    @Test void ecommerceShipmentLostNativeLeaseCannotDispatchOrComplete(){
        var f=shippingFlow("LEGACY_SYNC");shippingIds(f);f.store().prepare(f.base().order(),"SHIPMENT:lease",com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.input(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.AWB,Map.of()),f.base().admin(),catalogNow());Document job=f.store().claim(catalogNow());mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).updateOne(new Document("_id",job.get("_id")),new Document("$set",new Document("leaseToken","stolen")));assertThrows(RuntimeException.class,()->f.store().dispatch(job.getString("_id"),catalogNow(),job));assertThrows(RuntimeException.class,()->f.store().complete(job.getString("_id"),com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.RefundMode.LEGACY_SYNC,catalogNow(),job));assertEquals(0,((List<?>)cancelOrder(f.base()).get("statusHistory")).size());
    }
    @Test void ecommerceShipmentUnknownPostIsRecoveredByReadWithoutRepeatingMutation(){
        var f=shippingFlow("LEGACY_SYNC");shippingIds(f);doThrow(new IllegalStateException("synthetic unknown transport outcome")).when(f.gateway()).dispatch(any(),any(),any());assertThrows(RuntimeException.class,()->f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.AWB,Map.of("id",f.base().order()),"recover",f.base().admin()));f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.AWB,Map.of("id",f.base().order()),"recover",f.base().admin());verify(f.gateway(),times(1)).dispatch(any(),any(),any());assertEquals(1,((List<?>)cancelOrder(f.base()).get("statusHistory")).size());
    }
    @Test void ecommerceShipmentNativeShareCreditAndKeyedRetryAreAtomic(){
        var f=shippingFlow("ATOMIC_ALL");shippingIds(f);ObjectId consultant=shippingShare(f);for(int i=0;i<2;i++)f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.SYNC,Map.of("id",f.base().order()),"credit",f.base().admin());assertEquals(12,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",consultant)).first().get("wallet")).doubleValue());assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,cancelBalance(f.base()));
    }
    @Test void ecommerceShipmentCancellationReversesShareAndRefundsOnceWithPreSaveLabel(){
        var f=shippingFlow("ATOMIC_ALL");shippingIds(f);ObjectId consultant=shippingShare(f);f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.SYNC,Map.of("id",f.base().order()),"credit",f.base().admin());shippingCancelled(f);for(int i=0;i<2;i++)f.service().execute(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.SYNC,Map.of("id",f.base().order()),"cancel",f.base().admin());assertEquals(0,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",consultant)).first().get("wallet")).doubleValue());assertEquals(100,cancelBalance(f.base()));assertEquals(4,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());Document reversal=mongo.getCollection(Collections.WALLET_TRANSACTIONS).find(new Document("meta.source","ecommerce_coupon_cancel")).first();assertTrue(reversal.getString("walletDeductReason").contains("SHIPPED"));
    }
    @Test void ecommerceAdminCancellationAlsoPersistsRealMongooseChildTimestamps(){var f=cancelFlow();f.service().cancel(Map.of("id",f.order()),f.admin());Map<?,?> entry=(Map<?,?>)((List<?>)cancelOrder(f).get("statusHistory")).get(0);assertInstanceOf(Date.class,entry.get("createdAt"));assertInstanceOf(Date.class,entry.get("updatedAt"));}
    private record ShippingFlow(CancelFlow base,com.vedicmeet.appserver.ecommerce.EcommerceShipmentStore store,com.vedicmeet.appserver.ecommerce.EcommerceShipmentService service,com.vedicmeet.appserver.ecommerce.EcommerceShipmentGateway gateway){}
    private ShippingFlow shippingFlow(String mode){
        var base=cancelFlow();String name=com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION;mongo.createCollection(name);mongo.getCollection(name).createIndex(new Document("phase",1).append("nextAttemptAt",1));var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceShipmentStore(mongo,models,new com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore(mongo,null,models),base.store()),com.vedicmeet.appserver.ecommerce.EcommerceShipmentStore.class);var gateway=mock(com.vedicmeet.appserver.ecommerce.EcommerceShipmentGateway.class);
        doAnswer(i->{Document command=i.getArgument(0),order=i.getArgument(1);return new Document("order_id",1001).append("shipment_id",2001).append("channel_order_id",com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.channel(order));}).when(gateway).dispatch(any(),any(),any());
        doAnswer(i->{Document command=i.getArgument(0),order=i.getArgument(1);String status=switch(command.getString("operation")){case "PICKUP"->"PICKUP_SCHEDULED";case "SYNC"->"IN_TRANSIT";default->"AWB_ASSIGNED";};return shippingProof(order,status);}).when(gateway).inspect(any(),any());
        var service=new com.vedicmeet.appserver.ecommerce.EcommerceShipmentService(store,gateway,models,mock(com.vedicmeet.appserver.ecommerce.EcommerceHistoryService.class),true,true,true,"java",mode,java.time.Clock.fixed(catalogNow().toInstant(),java.time.ZoneOffset.UTC));service.activation();return new ShippingFlow(base,store,service,gateway);
    }
    private void shippingIds(ShippingFlow f){mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.base().order()),new Document("$set",new Document("shiprocketOrderId","1001").append("shiprocketShipmentId","2001").append("awbCode","QA-AWB")));}
    private ObjectId shippingShare(ShippingFlow f){ObjectId id=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",id).append("wallet",0));mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.base().order()),new Document("$set",new Document("consultantId",id).append("consultantShareAmount",12).append("consultantShareHeld",true)));return id;}
    private void shippingCancelled(ShippingFlow f){doAnswer(i->shippingProof(i.getArgument(1),"CANCELLED")).when(f.gateway()).inspect(any(),any());}
    private com.vedicmeet.appserver.ecommerce.EcommerceShipmentGateway.Proof shippingProof(Document order,String status){Document tracking=new Document("status",status).append("shipmentId","2001").append("awb","QA-AWB").append("pickupConfirmed","PICKUP_SCHEDULED".equals(status)).append("parentCancellationConfirmed","CANCELLED".equals(status));return new com.vedicmeet.appserver.ecommerce.EcommerceShipmentGateway.Proof("VERIFIED","1001","2001",com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.channel(order),"QA-AWB",tracking,new Document("synthetic",true),catalogNow());}

    @Test void shippingNoticeDurableDuplicateReceiptHasOneNativeIdentity(){var f=noticeFlow();Document body=noticeBody(f),a=acceptNotice(f,body),b=acceptNotice(f,body);assertEquals(a.get("_id"),b.get("_id"));assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION).countDocuments());assertEquals(0,cancelBalance(f.shipping().base()));}
    @Test void shippingNoticeCompletesHistoryAndReceiptInOneNativeTransaction(){var f=noticeFlow();Document job=reserveNotice(f,noticeBody(f));f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"IN_TRANSIT"),catalogNow());Document order=cancelOrder(f.shipping().base());assertEquals("SHIPPED",order.get("orderStatus"));assertNull(order.get(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.POINTER));assertEquals("COMPLETED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION).find().first().get("phase"));Map<?,?> entry=(Map<?,?>)((List<?>)order.get("statusHistory")).get(0);assertInstanceOf(Date.class,entry.get("createdAt"));assertInstanceOf(Date.class,entry.get("updatedAt"));}
    @Test void shippingNoticeCancellationRefundAndLedgerAreAtomicAndNotRepeated(){var f=noticeFlow();Document job=reserveNotice(f,noticeBody(f).append("current_status","CANCELLED"));f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"CANCELLED"),catalogNow());assertEquals(100,cancelBalance(f.shipping().base()));assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertThrows(RuntimeException.class,()->f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"CANCELLED"),catalogNow()));assertEquals(100,cancelBalance(f.shipping().base()));assertEquals(true,cancelOrder(f.shipping().base()).get("walletRefunded"));}
    @Test void shippingNoticeFailedRefundLedgerRollsBackWalletOrderReceiptAndHistory(){var f=noticeFlow();Document job=reserveNotice(f,noticeBody(f).append("current_status","CANCELLED"));factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("transactionType",new Document("$ne",0))));assertThrows(RuntimeException.class,()->f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"CANCELLED"),catalogNow()));assertEquals(0,cancelBalance(f.shipping().base()));assertEquals("PLACED",cancelOrder(f.shipping().base()).get("orderStatus"));assertEquals(0,((List<?>)cancelOrder(f.shipping().base()).get("statusHistory")).size());assertEquals("BOUND",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION).find().first().get("phase"));assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());}
    @Test void shippingNoticeLostLeaseCannotWriteOrReleaseOrder(){var f=noticeFlow();Document job=reserveNotice(f,noticeBody(f));mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION).updateOne(new Document("_id",job.get("_id")),new Document("$set",new Document("leaseToken","stolen")));assertThrows(RuntimeException.class,()->f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"IN_TRANSIT"),catalogNow()));assertEquals("PLACED",cancelOrder(f.shipping().base()).get("orderStatus"));assertEquals(job.get("_id"),cancelOrder(f.shipping().base()).get(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.POINTER));}
    @Test void shippingNoticeCanFinishMatchingPendingAdminCancellationWithoutForgingAnAdmin(){var f=noticeFlow();f.shipping().base().store().prepare(f.shipping().base().order(),"admin intent",f.shipping().base().admin(),catalogNow());Document job=reserveNotice(f,noticeBody(f).append("current_status","CANCELLED"));f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"CANCELLED"),catalogNow());Document command=mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.COMMANDS).find().first();assertEquals("COMPLETED",command.get("phase"));assertEquals(f.shipping().base().admin().id(),command.get("adminId"));assertEquals("SHIPROCKET",cancelOrder(f.shipping().base()).get("cancelSource"));assertNull(cancelOrder(f.shipping().base()).get("cancelledBy"));assertEquals(100,cancelBalance(f.shipping().base()));}
    @Test void shippingNoticeConflictingIdsCannotClaimOrWriteNativeOrder(){var f=noticeFlow();Document body=noticeBody(f).append("sr_order_id",9999),receipt=acceptNotice(f,body),job=f.store().claim(receipt.getString("_id"),catalogNow());assertThrows(RuntimeException.class,()->f.store().reserve(job,catalogNow()));assertNull(cancelOrder(f.shipping().base()).get(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.POINTER));assertEquals(0,cancelBalance(f.shipping().base()));}
    @Test void shippingNoticeResolvesAdvancedUnknownCreateWithoutRepeatingAProviderPost(){var f=noticeFlow();verify(f.shipping().gateway()).requireReady();verifyNoMoreInteractions(f.shipping().gateway());clearInvocations(f.shipping().gateway());mongo.getCollection("ecommerce_orders").updateOne(new Document("_id",f.shipping().base().order()),new Document("$unset",new Document("shiprocketOrderId","").append("shiprocketShipmentId","").append("awbCode","")));f.shipping().store().prepare(f.shipping().base().order(),"SHIPMENT:notice",com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.input(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.CREATE,Map.of()),f.shipping().base().admin(),catalogNow());mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).updateOne(new Document("_id","SHIPMENT:notice"),new Document("$set",new Document("phase","UNKNOWN").append("dispatchAt",new Date(catalogNow().getTime()-180000)).append("ack",new Document("order_id",1001).append("shipment_id",2001))));Document body=noticeBody(f).append("current_status","DELIVERED"),job=reserveNotice(f,body);assertEquals("AWAITING_PROVIDER_NOTICE",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).find().first().get("phase"));f.store().complete(job,shippingProof(cancelOrder(f.shipping().base()),"DELIVERED"),catalogNow());assertEquals("COMPLETED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).find().first().get("phase"));assertEquals("DELIVERED",cancelOrder(f.shipping().base()).get("orderStatus"));assertEquals("1001",cancelOrder(f.shipping().base()).get("shiprocketOrderId"));verifyNoInteractions(f.shipping().gateway());}
    @Test void shippingNoticeNativeConcurrentReservationsHaveExactlyOneOrderOwner()throws Exception{var f=noticeFlow();Document a=acceptNotice(f,noticeBody(f).append("event","a")),b=acceptNotice(f,noticeBody(f).append("event","b"));Document ja=f.store().claim(a.getString("_id"),catalogNow()),jb=f.store().claim(b.getString("_id"),catalogNow());var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{List<Future<Boolean>> jobs=new ArrayList<>();for(Document job:List.of(ja,jb))jobs.add(pool.submit(()->{start.await();try{f.store().reserve(job,catalogNow());return true;}catch(RuntimeException rejected){return false;}}));start.countDown();int won=0;for(var job:jobs)if(job.get(20,TimeUnit.SECONDS))won++;assertEquals(1,won);assertEquals(1,mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION).countDocuments(new Document("phase","BOUND")));assertEquals(0,cancelBalance(f.shipping().base()));}finally{pool.shutdownNow();}}
    @Test void shippingNoticeRetirementPreservesAuditAndReleasesOnlyUndispatchedPointer(){var f=shippingFlow("LEGACY_SYNC");f.store().prepare(f.base().order(),"SHIPMENT:retire",com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.input(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.Operation.CREATE,Map.of()),f.base().admin(),catalogNow());f.store().retireReady("SHIPMENT:retire",f.base().admin(),catalogNow());assertEquals("RETIRED",mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.COLLECTION).find().first().get("phase"));assertNull(cancelOrder(f.base()).get(com.vedicmeet.appserver.ecommerce.EcommerceShipmentCommand.POINTER));assertEquals(0,cancelBalance(f.base()));}
    @Test void shippingNoticeDuplicateHttpClaimCannotBypassTheNativeRecoveryDeadline(){var f=noticeFlow();Document receipt=acceptNotice(f,noticeBody(f)),job=f.store().claim(receipt.getString("_id"),catalogNow());f.store().defer(job,catalogNow(),null);assertNull(f.store().claim(receipt.getString("_id"),new Date(catalogNow().getTime()+29999)));assertNotNull(f.store().claim(receipt.getString("_id"),new Date(catalogNow().getTime()+30000)));assertEquals(2,((Number)mongo.getCollection(com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION).find().first().get("attempts")).intValue());}
    private record NoticeFlow(ShippingFlow shipping,com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticeStore store){}
    private NoticeFlow noticeFlow(){var f=shippingFlow("LEGACY_SYNC");shippingIds(f);String name=com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.COLLECTION;mongo.createCollection(name);mongo.getCollection(name).createIndex(new Document("phase",1).append("nextAttemptAt",1));var models=new com.vedicmeet.appserver.ecommerce.EcommerceOrderModels();var store=transactional(new com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticeStore(mongo,models,new com.vedicmeet.appserver.ecommerce.EcommerceOrderFinanceStore(mongo,null,models),f.base().store()),com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticeStore.class);store.verify();return new NoticeFlow(f,store);}
    private Document noticeBody(NoticeFlow f){return new Document("order_id",cancelOrder(f.shipping().base()).get("orderNo")).append("sr_order_id",1001).append("shipment_id",2001).append("awb","QA-AWB").append("current_status","IN_TRANSIT");}
    private Document acceptNotice(NoticeFlow f,Document body){Document safe=com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.clean(body);return f.store().accept(safe,com.vedicmeet.appserver.ecommerce.EcommerceShippingNoticePlan.identities(safe),"x-api-key","synthetic-key",catalogNow());}
    private Document reserveNotice(NoticeFlow f,Document body){Document receipt=acceptNotice(f,body),job=f.store().claim(receipt.getString("_id"),catalogNow());f.store().reserve(job,catalogNow());return job;}

    @Test void bookingCommitBothLeaseWritesPrecedeNativeWaitlistAndJobs(){var f=bookingCommitFlow();doAnswer(i->{for(String key:List.of("user:"+f.user(),"consultant:"+f.consultant()))assertEquals(1,((Number)mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id",key)).first().get("bookingCommitFence")).intValue());return i.callRealMethod();}).when(f.outbox()).enqueue(anyString(),eq("CALL_INITIATE"),any());Document result=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();assertEquals("waiting",result.get("status"));assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(3,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).countDocuments(new Document("token",new Document("$exists",true))));assertEquals(1,mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).countDocuments(new Document("purpose",BookingIntakeOrder.ORIGIN_POLICY)));}
    @Test void bookingCommitExpiryAtExactDeadlineRejectsBeforeNativeInsertion(){var f=bookingCommitFlow();doAnswer(i->{f.clock().at=f.clock().at.plusSeconds(120);return Map.of("success",true,"data","synthetic-thread");}).when(f.chat()).createThread(anyMap());assertEquals("BOOKING_LEASE_LOST_RETRY",assertThrows(IllegalStateException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"chat"))).getMessage());assertEquals(0,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());}
    @Test void bookingCommitOldOwnerCannotWriteAfterBothClaimsAreReclaimed(){var f=bookingCommitFlow();var a=bookingAuthority(f);f.clock().at=f.clock().at.plusSeconds(120);var b=bookingAuthority(f);Document row=bookingRow(f);var quote=bookingQuote(f);assertThrows(IllegalStateException.class,()->f.store().persist(row,quote,null,true,"User","Consultant",a));f.store().release(a.userLease());f.store().release(a.consultantLease());assertEquals(b.userLease().token(),mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id",b.userLease().key())).first().get("token"));f.store().persist(row,quote,null,true,"User","Consultant",b);assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(3,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());}
    @Test void bookingCommitConcurrentDuplicateTransactionsCannotInsertTwoWaitlists()throws Exception{var f=bookingCommitFlow();var authority=bookingAuthority(f);var quote=bookingQuote(f);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{List<Future<Boolean>> work=new ArrayList<>();for(int i=0;i<2;i++)work.add(pool.submit(()->{start.await();try{f.store().persist(bookingRow(f),quote,null,true,"User","Consultant",authority);return true;}catch(RuntimeException rejected){return false;}}));start.countDown();int committed=0;for(var job:work)if(job.get(20,TimeUnit.SECONDS))committed++;assertEquals(1,committed);assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(3,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());}finally{pool.shutdownNow();}}
    @Test void bookingCommitDifferentUsersShareOneConsultantQueueFence()throws Exception{var f=bookingCommitFlow();var first=bookingAuthority(f);ObjectId secondUser=new ObjectId();Document next=bookingUser(f);next.put("_id",secondUser);mongo.getCollection(Collections.USERS).insertOne(next);var secondLease=f.store().acquire("user:"+secondUser,java.time.Duration.ofMinutes(2));var second=BookingCommitAuthority.capture(secondLease,first.consultantLease(),next,bookingConsultant(f));var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{List<Future<?>> work=new ArrayList<>();for(var authority:List.of(first,second)){Document row=bookingRow(f);row.put("user_id",authority.userInputs().get("_id"));work.add(pool.submit(()->{try{start.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}for(int attempt=0;;attempt++)try{f.store().persist(row,bookingQuote(f),null,true,"User","Consultant",authority);break;}catch(RuntimeException failed){boolean aborted=false;for(Throwable cause=failed;cause!=null;cause=cause.getCause())if(cause instanceof com.mongodb.MongoException m)aborted|=m.hasErrorLabel("TransientTransactionError");if(!aborted||attempt>=4)throw failed;}}));}start.countDown();for(var job:work)job.get(30,TimeUnit.SECONDS);assertEquals(2,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_INITIATE")));assertEquals(2,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","BOOKING_POST_PROCESSING")));}finally{pool.shutdownNow();}}
    @Test void bookingCommitPartlyAcceptedUserCannotBookAgain(){var f=bookingCommitFlow();mongo.getCollection(Collections.WAITLISTS).insertOne(bookingRow(f).append("status","partially_accepted"));assertEquals("You are already in waitlist!",assertThrows(IllegalStateException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"chat"))).getMessage());verifyNoInteractions(f.chat());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());}
    @Test void bookingCommitPartlyAcceptedQueueDoesNotStartASecondCall(){var f=bookingCommitFlow();mongo.getCollection(Collections.WAITLISTS).insertOne(bookingRow(f).append("user_id",new ObjectId().toHexString()).append("status","partially_accepted"));Document result=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();assertEquals(false,result.get("isConsultantJustReadyToConnect"));assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","CALL_INITIATE")));assertEquals(1,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type","BOOKING_POST_PROCESSING")));}
    @Test void bookingCommitWalletChangeDuringChatCannotPersistStaleDuration(){var f=bookingCommitFlow();doAnswer(i->{mongo.getCollection(Collections.USERS).updateOne(new Document("_id",f.user()),new Document("$set",new Document("wallet",1)));return Map.of("success",true,"data","synthetic-thread");}).when(f.chat()).createThread(anyMap());assertEquals("BOOKING_INPUTS_CHANGED_RETRY",assertThrows(IllegalStateException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"chat"))).getMessage());assertEquals(0,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());}
    @Test void bookingCommitNewConsultantRateCannotSilentlyReplaceQuotedPrice(){var f=bookingCommitFlow();doAnswer(i->{mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",f.consultant()),new Document("$set",new Document("price.default",99)));return Map.of("success",true,"data","synthetic-thread");}).when(f.chat()).createThread(anyMap());assertEquals("BOOKING_INPUTS_CHANGED_RETRY",assertThrows(IllegalStateException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"chat"))).getMessage());assertEquals(0,mongo.getCollection(Collections.WAITLISTS).countDocuments());}
    @Test void bookingCommitScheduledLedgerFailureRollsBackWalletSlotAndWaitlist(){var f=bookingCommitFlow();factory.getMongoDatabase().runCommand(new Document("collMod",Collections.WALLET_TRANSACTIONS).append("validator",new Document("transactionFor",new Document("$ne","session_book"))));var failure=assertThrows(RuntimeException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"session-book")));assertMongoValidationFailure(failure);assertEquals(200,((Number)bookingUser(f).get("wallet")).doubleValue());assertEquals(0,mongo.getCollection(Collections.CONSULTANT_SLOTS_BOOKS).countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());}
    @Test void bookingCommitLaterOutboxFailureAlsoRollsBackEarlierJobAndBothClaimFences(){var f=bookingCommitFlow();var authority=bookingAuthority(f);doThrow(new IllegalStateException("synthetic second outbox failure")).when(f.outbox()).enqueue(anyString(),eq("BOOKING_POST_PROCESSING"),any());assertEquals("synthetic second outbox failure",assertThrows(IllegalStateException.class,()->f.store().persist(bookingRow(f),bookingQuote(f),null,true,"User","Consultant",authority)).getMessage());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());assertEquals(0,mongo.getCollection(Collections.WAITLISTS).countDocuments());for(Document claim:mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find())assertFalse(claim.containsKey("bookingCommitFence"));}
    @Test void bookingCommitRepeatedCompletedRequestFindsExistingWaitlistNotAnotherDebitOrThread(){var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));assertEquals("You are already in waitlist!",assertThrows(IllegalStateException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"chat"))).getMessage());verify(f.chat(),times(1)).createThread(anyMap());assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(3,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());assertEquals(200,((Number)bookingUser(f).get("wallet")).doubleValue());}
    private static class BookingClock extends java.time.Clock{java.time.Instant at=java.time.Instant.parse("2026-11-16T15:00:00Z");public java.time.ZoneId getZone(){return java.time.ZoneOffset.UTC;}public java.time.Clock withZone(java.time.ZoneId zone){return this;}public java.time.Instant instant(){return at;}}
    private record BookingFlow(SessionBookingStore store,SessionBookingService service,CallIntegrationOutboxService outbox,ChatServerClient chat,ObjectId user,ObjectId consultant,BookingClock clock){}
    private BookingFlow bookingCommitFlow(){ObjectId user=new ObjectId(),consultant=new ObjectId();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",user).append("wallet",200).append("subscription","none").append("status",true).append("isDeleted",false).append("name","Synthetic User"));mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",consultant).append("status",true).append("isDeleted",false).append("isAdminVerify",true).append("accountName","Synthetic Consultant").append("price",new Document("default",10).append("platformShare",60)).append("sessionsStatus",new Document("isChatLive",true).append("isVoiceLive",true)));var clock=new BookingClock();var outbox=spy(new CallIntegrationOutboxService(mongo));var pricing=new SessionBookingPricingService(mock(SessionOfferStore.class));var store=transactional(new MongoSessionBookingStore(mongo,pricing,outbox,clock),SessionBookingStore.class);var chat=mock(ChatServerClient.class);when(chat.createThread(anyMap())).thenReturn(Map.of("success",true,"data","000000000000000000000003"));when(chat.feedFirstMessageForm(anyMap())).thenReturn(Map.of("success",true,"data","000000000000000000000005"));return new BookingFlow(store,new SessionBookingService(store,pricing,chat,"",mock(SessionBookingSafetyGuard.class)),outbox,chat,user,consultant,clock);}
    private Document bookingUser(BookingFlow f){return mongo.getCollection(Collections.USERS).find(new Document("_id",f.user())).first();}
    private Document bookingConsultant(BookingFlow f){return mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",f.consultant())).first();}
    private BookingCommitAuthority bookingAuthority(BookingFlow f){return BookingCommitAuthority.capture(f.store().acquire("user:"+f.user(),java.time.Duration.ofMinutes(2)),f.store().acquire("consultant:"+f.consultant(),java.time.Duration.ofMinutes(2)),bookingUser(f),bookingConsultant(f));}
    private SessionBookingPricingService.Quote bookingQuote(BookingFlow f){return new SessionBookingPricingService(mock(SessionOfferStore.class)).quote("chat",bookingUser(f),bookingConsultant(f),true,"");}
    private Document bookingRow(BookingFlow f){return row(f.user(),f.consultant(),"waiting").append("used_for","private_call").append("threadId","synthetic-thread").append("session_info",new Document("mode","chat").append("requestedMode","chat"));}
    private Map<String,Object> bookingRequest(BookingFlow f,String mode){return Map.of("sessionMeta",new Document("consultantId",f.consultant().toHexString()).append("mode",mode).append("slotDay","MONDAY").append("slotTime",new Document("from","23:45").append("to","00:00")));}

    @Test void bookingIntakeIsPresentAfterCommitWithoutAnInlineAppend(){var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));Document job=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("type",BookingChatFormDeliveryService.TYPE)).first();assertNotNull(job);assertEquals("PENDING",job.get("status"));assertEquals(1,job.get("payload",Document.class).get("deliveryVersion"));verify(f.chat(),never()).feedFirstMessageForm(anyMap());}
    @Test void bookingIntakeInsertionFailureRollsBackScheduledDebitSlotLedgerAndWaitlist(){var f=bookingCommitFlow();factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne",BookingChatFormDeliveryService.TYPE))));var failure=assertThrows(RuntimeException.class,()->f.service().book(bookingUser(f),bookingRequest(f,"session-book")));assertMongoValidationFailure(failure);verify(f.outbox()).enqueue(anyString(),eq(BookingChatFormDeliveryService.TYPE),any());assertEquals(200,((Number)bookingUser(f).get("wallet")).doubleValue());for(String collection:List.of(Collections.WAITLISTS,Collections.CONSULTANT_SLOTS_BOOKS,Collections.WALLET_TRANSACTIONS,Collections.JAVA_INTEGRATION_OUTBOX))assertEquals(0,mongo.getCollection(collection).countDocuments());}
    @Test void bookingIntakeNativeAckIsDurableAndRetryDoesNotAppendAgain(){var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));var job=bookingIntakeClaim();var delivery=bookingIntakeDelivery(f);delivery.deliver(job);delivery.deliver(job);verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());Document saved=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertEquals("ACKED",saved.get("work",Document.class).get("bookingChat",Document.class).get("state"));assertFalse(saved.get("payload",Document.class).containsKey("form"));f.outbox().markCompleted(job);assertEquals("COMPLETED",mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first().get("status"));}
    @Test void bookingIntakeNativeUnknownDispatchDoesNotReplayRemoteAppend(){var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));var job=bookingIntakeClaim();doThrow(new IllegalStateException("synthetic transport loss")).when(f.chat()).feedFirstMessageForm(anyMap());var delivery=bookingIntakeDelivery(f);assertThrows(BookingChatFormDeliveryService.ReviewRequired.class,()->delivery.deliver(job));assertThrows(BookingChatFormDeliveryService.ReviewRequired.class,()->delivery.deliver(job));verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());assertEquals("REVIEW",mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first().get("work",Document.class).get("bookingChat",Document.class).get("state"));}
    @Test void bookingIntakeNativeLeaseReplacementCannotBeAcknowledgedByOldSender(){var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));var job=bookingIntakeClaim();doAnswer(i->{mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",job.id()),new Document("$set",new Document("claimToken","replacement")));return Map.of("success",true,"data","000000000000000000000005");}).when(f.chat()).feedFirstMessageForm(anyMap());assertThrows(BookingChatFormDeliveryService.ReviewRequired.class,()->bookingIntakeDelivery(f).deliver(job));Document row=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertEquals("replacement",row.get("claimToken"));assertEquals("DISPATCHING",row.get("work",Document.class).get("bookingChat",Document.class).get("state"));assertEquals("RUNNING",row.get("status"));}
    @Test void bookingIntakeNativeConcurrentConsumersCannotAuthorizeTwoPosts()throws Exception{var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));var job=bookingIntakeClaim();var service=bookingIntakeDelivery(f);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);try{List<Future<?>> tasks=new ArrayList<>();for(int i=0;i<2;i++)tasks.add(pool.submit(()->{try{start.await();service.deliver(job);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new AssertionError(interrupted);}catch(BookingChatFormDeliveryService.ReviewRequired rejected){}}));start.countDown();for(var task:tasks)task.get(20,TimeUnit.SECONDS);verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());}finally{pool.shutdownNow();}}
    @Test void bookingIntakeNativePauseKeepsOriginalAttemptBudgetAndClaimFence(){var f=bookingCommitFlow();f.service().book(bookingUser(f),bookingRequest(f,"chat"));var job=bookingIntakeClaim();assertThrows(BookingChatFormDeliveryService.Paused.class,()->new BookingChatFormDeliveryService(mongo,f.outbox(),f.chat(),false,true,true,"java").deliver(job));f.outbox().deferBookingForm(job);Document row=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertEquals("PENDING",row.get("status"));assertEquals(0,((Number)row.get("attempts")).intValue());assertFalse(row.containsKey("claimToken"));assertThrows(IllegalStateException.class,()->f.outbox().deferBookingForm(job));verify(f.chat(),never()).feedFirstMessageForm(anyMap());}
    private BookingChatFormDeliveryService bookingIntakeDelivery(BookingFlow f){when(f.chat().isReady()).thenReturn(true);return new BookingChatFormDeliveryService(mongo,f.outbox(),f.chat(),true,true,true,"java");}
    private CallIntegrationOutboxService.ClaimedJob bookingIntakeClaim(){Document row=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).findOneAndUpdate(new Document("type",BookingChatFormDeliveryService.TYPE).append("status","PENDING"),new Document("$set",new Document("status","RUNNING").append("claimToken","synthetic-intake-claim")).append("$inc",new Document("attempts",1)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));assertNotNull(row);return new CallIntegrationOutboxService.ClaimedJob(row.getString("_id"),row.getString("type"),row.get("payload",Document.class),((Number)row.get("attempts")).intValue(),List.of(),row);}

    @Test void intakeOrderPendingCannotCommitAnOpeningOrMutateItsWaitlist(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();assertThrows(BookingIntakeOrder.Waiting.class,()->intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row)));assertEquals("waiting",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("type",CallOpeningPreparationStore.TYPE)));assertEquals(200,((Number)bookingUser(f).get("wallet")).doubleValue());}
    @Test void intakeOrderReturnedFalseBodyCanOpenWithoutClaimingFormDelivery(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var job=bookingIntakeClaim();when(f.chat().feedFirstMessageForm(anyMap())).thenReturn(Map.of("success",false));assertThrows(BookingChatFormDeliveryService.ReviewRequired.class,()->bookingIntakeDelivery(f).deliver(job));f.outbox().retryOrFail(job,new IllegalStateException("BOOKING_CHAT_REVIEW_REQUIRED"),1);intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row));Document form=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertEquals("FAILED",form.get("status"));assertEquals("REVIEW",form.get("work",Document.class).get("bookingChat",Document.class).get("state"));assertEquals(1,((Number)form.get("bookingAdmissionFence")).intValue());assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    @Test void intakeOrderUnknownTransportCannotOpenOrRepost(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var job=bookingIntakeClaim();when(f.chat().feedFirstMessageForm(anyMap())).thenThrow(new IllegalStateException("synthetic transport failure"));assertThrows(BookingChatFormDeliveryService.ReviewRequired.class,()->bookingIntakeDelivery(f).deliver(job));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row)));verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());assertEquals("waiting",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    @Test void intakeOrderOpeningFailureRollsBackReceiptFenceAndParentClaim(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var formJob=bookingIntakeClaim();bookingIntakeDelivery(f).deliver(formJob);factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne",CallOpeningPreparationStore.TYPE))));var failure=assertThrows(RuntimeException.class,()->intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row)));assertMongoValidationFailure(failure);Document form=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",formJob.id())).first();assertFalse(form.containsKey("bookingAdmissionFence"));assertEquals("waiting",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments(new Document("status","FENCE")));}
    @Test void intakeOrderMissingFormCannotBeBypassedByOriginalCallJob(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).deleteOne(new Document("type",BookingChatFormDeliveryService.TYPE));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row)));assertEquals("waiting",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    @Test void intakeOrderExactPriorAckRemainsCompatible(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var form=bookingIntakeClaim();bookingIntakeDelivery(f).deliver(form);mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",form.id()),new Document("$unset",new Document("work.bookingChat.httpReturned","").append("work.bookingChat.httpReturnedAt","")));intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row));assertEquals("initiated",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    @Test void intakeOrderAdmissionRepeatsProofBeforeRuntimeCanBegin(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var form=bookingIntakeClaim();bookingIntakeDelivery(f).deliver(form);intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row));Document open=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).findOneAndUpdate(new Document("type",CallOpeningPreparationStore.TYPE),new Document("$set",new Document("status","RUNNING").append("claimToken","synthetic-open")),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",form.id()),new Document("$unset",new Document("work.bookingChat","")));var job=new CallIntegrationOutboxService.ClaimedJob(open.getString("_id"),open.getString("type"),open.get("payload",Document.class),1,List.of(),open);var admissions=transactional(new CallOpeningAdmissionStore(mongo,f.outbox()),CallOpeningAdmissionStore.class);assertThrows(BookingIntakeOrder.Waiting.class,()->admissions.begin(job));Document current=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertFalse(current.containsKey("executionVersion"));assertFalse(mongo.getCollection(Collections.WAITLISTS).find().first().get("session_info",Document.class).get("opening",Document.class).containsKey("admissionId"));}
    @Test void intakeOrderExactlyExpiredPendingWorkIsReviewNotAHiddenInfiniteWait(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("type",BookingChatFormDeliveryService.TYPE),new Document("$set",new Document("createdAt",new Date(System.currentTimeMillis()-BookingIntakeOrder.MAX_WAIT_MILLIS))));assertEquals("BOOKING_INTAKE_WAIT_EXPIRED",assertThrows(BookingIntakeOrder.ReviewRequired.class,()->intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row))).getMessage());assertEquals("waiting",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    private CallOpeningPreparationStore intakeOrderedOpening(){return transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class);}
    @Test void intakeOrderLostAllOutboxJobsStillFailsClosedAgainstDurableOrigin(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).deleteMany(new Document());assertEquals(1,mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).countDocuments(new Document("purpose",BookingIntakeOrder.ORIGIN_POLICY)));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->intakeOrderedOpening().prepareReady(intakeOpenRequest(f,row)));assertEquals("waiting",mongo.getCollection(Collections.WAITLISTS).find().first().get("status"));}
    private CallOpeningPreparationStore.Request intakeOpenRequest(BookingFlow f,Document row){return new CallOpeningPreparationStore.Request(row.getObjectId("_id").toHexString(),f.user().toHexString(),f.consultant().toHexString(),"user","chat","app",false);}

    @Test void scheduledModeOpensThroughNativeAdmissionWithoutChangingStoredMediaOrWallet(){
        var job=openingModeJob(false);var outbox=new CallIntegrationOutboxService(mongo);
        var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        var runtime=new AtomicCallOpeningRepository(redis);
        try{assertEquals(AtomicCallOpeningRepository.Kind.CREATED,runtime.admit(proof).kind());
            var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);assertTrue(rings.pending(job,proof));
            Document cache=mongo.getCollection(Collections.CALL_INITIATED).find().first();assertEquals("session",cache.get("userPayload",Document.class).get("callMode"));
            assertEquals("false",cache.get("userPayload",Document.class).get("autoAccept"));assertEquals("false",cache.get("consultantPayload",Document.class).get("autoAccept"));
            var clock=rings.schedule(job,proof);assertEquals(60000,clock.dueAt().getTime()-clock.intent().getDate("scheduledAt").getTime());
            Document parent=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",new ObjectId(proof.roomId()))).first();assertEquals("chat",parent.get("session_info",Document.class).get("mode"));
            assertEquals(100,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",new ObjectId(proof.userId()))).first().get("wallet")).doubleValue());
        }finally{redis.delete(List.of(proof.roomId(),"lock:consultant-call:"+proof.consultantId(),AtomicCallOpeningRepository.runtimeProofKey(proof)));}
    }
    @Test void exotelStoredChatOpensNativeProviderReservationOnceWithoutCallingProvider(){
        var job=openingModeJob(true);var outbox=new CallIntegrationOutboxService(mongo);var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        var carrier=transactional(new ExotelConsultationStore(mongo,outbox),ExotelConsultationStore.class);
        assertTrue(carrier.reserve(proof.roomId(),proof.userId(),proof.consultantId(),proof.attemptId()).acquired());assertFalse(carrier.reserve(proof.roomId(),proof.userId(),proof.consultantId(),proof.attemptId()).acquired());
        assertEquals(1,mongo.getCollection(Collections.JAVA_EXOTEL_SUBMISSIONS).countDocuments());
        var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);assertTrue(rings.pending(job,proof));
        assertEquals("chat",mongo.getCollection(Collections.CALL_INITIATED).find().first().get("userPayload",Document.class).get("callMode"));
        var clock=rings.schedule(job,proof);assertEquals(30000,clock.dueAt().getTime()-clock.intent().getDate("scheduledAt").getTime());
    }
    @Test void modeMutationBeforeNativeAdmissionCannotCommitAnyOpeningCheckpoint(){
        var job=openingModeJob(true);mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",new ObjectId(job.payload().getString("roomId"))),new Document("$set",new Document("session_info.callModeCourier","livekit")));
        var admissions=transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->admissions.begin(job));
        Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id",job.id())).first();assertFalse(work.containsKey("executionVersion"));assertFalse(work.containsKey("work"));
        assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_CALL_TIMERS).countDocuments());
    }
    @Test void modeMutationAfterNativeAdmissionCannotCreatePendingOrClock(){
        var job=openingModeJob(false);var outbox=new CallIntegrationOutboxService(mongo);var admissions=transactional(new CallOpeningAdmissionStore(mongo,outbox),CallOpeningAdmissionStore.class);var proof=admissions.begin(job);
        mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",new ObjectId(proof.roomId())),new Document("$set",new Document("session_info.requestedMode","audio")));
        var rings=transactional(new CallOpeningRingStore(mongo,admissions,outbox),CallOpeningRingStore.class);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->rings.pending(job,proof));assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->rings.schedule(job,proof));
        assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_CALL_TIMERS).countDocuments());
    }
    @Test void exotelOpeningOutboxFailureRollsBackModeBoundParentAndPartyFences(){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedOpeningMode(user,cons,true);
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("type",new Document("$ne",CallOpeningPreparationStore.TYPE))));
        var request=new CallOpeningPreparationStore.Request(row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),"user","audio","exotel",false);
        var failure=assertThrows(RuntimeException.class,()->transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class).prepareReady(request));
        assertMongoValidationFailure(failure);
        Document saved=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",row.get("_id"))).first();assertEquals("waiting",saved.get("status"));assertEquals("chat",saved.get("session_info",Document.class).get("mode"));assertFalse(saved.get("session_info",Document.class).containsKey("opening"));assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void oldPreparationPolicyCannotBeNativeAdmissionAuthority(){
        var job=openingModeJob(false);mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",job.id()),new Document("$set",new Document("plan.policy","call-opening-preparation-v2")));
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->transactional(new CallOpeningAdmissionStore(mongo,new CallIntegrationOutboxService(mongo)),CallOpeningAdmissionStore.class).begin(job));
        assertEquals(0,mongo.getCollection(Collections.CALL_INITIATED).countDocuments());
    }
    private CallIntegrationOutboxService.ClaimedJob openingModeJob(boolean pstn){
        ObjectId user=new ObjectId(),cons=new ObjectId();Document row=seedOpeningMode(user,cons,pstn);
        var request=new CallOpeningPreparationStore.Request(row.getObjectId("_id").toHexString(),user.toHexString(),cons.toHexString(),pstn?"user":"system",pstn?"audio":"session",pstn?"exotel":"app",false);
        transactional(new CallOpeningPreparationStore(mongo),CallOpeningPreparationStore.class).prepareReady(request);return new CallIntegrationOutboxService(mongo).claimNextDue();
    }
    private Document seedOpeningMode(ObjectId user,ObjectId cons,boolean pstn){
        Document row=seedOpening(user,cons);mongo.getCollection(Collections.WAITLISTS).updateOne(new Document("_id",row.get("_id")),new Document("$set",new Document("used_for",pstn?"private_call":"session").append("session_info.mode","chat").append("session_info.requestedMode",pstn?"audio":"session-book").append("session_info.callModeCourier",pstn?"exotel":null)));
        mongo.getCollection(Collections.USERS).updateOne(new Document("_id",user),new Document("$set",new Document("details",new Document("phone","9000000001").append("phonePrefix","91"))));
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",cons),new Document("$set",new Document("details",new Document("phone","9000000002").append("phonePrefix","91"))));return row;
    }

    @Test void bookingHttpResponseNativeCompletionUsesOnlyOriginalFormAndDoesNotBookAgain(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var response=nativeBookingResponse(f);
        response.complete(row,f.user().toHexString());response.complete(row,f.user().toHexString());verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
        assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(3,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals("COMPLETED",mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("type",BookingChatFormDeliveryService.TYPE)).first().get("status"));
        assertEquals("HELD",mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("type","CALL_INITIATE")).first().get("status"));
    }
    @Test void bookingHttpResponseNativeFalseBodyCanReleaseHttpWhileFormSaveRemainsReview(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();when(f.chat().feedFirstMessageForm(anyMap())).thenReturn(Map.of("success",false));var response=nativeBookingResponse(f);
        response.complete(row,f.user().toHexString());response.complete(row,f.user().toHexString());Document work=mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("type",BookingChatFormDeliveryService.TYPE)).first();
        assertEquals("FAILED",work.get("status"));assertEquals("REVIEW",work.get("work",Document.class).get("bookingChat",Document.class).get("state"));assertTrue(work.get("work",Document.class).get("bookingChat",Document.class).getBoolean("httpReturned"));verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
    }
    @Test void bookingHttpResponseNativeFailureRetainsExactlyOneScheduledDebitSlotAndLedger(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"session-book")).data();double after=((Number)bookingUser(f).get("wallet")).doubleValue();assertTrue(after<200);
        when(f.chat().feedFirstMessageForm(anyMap())).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE_DETAIL"));var response=nativeBookingResponse(f);
        assertThrows(BookingHttpResponseService.Failure.class,()->response.complete(row,f.user().toHexString()));assertThrows(BookingHttpResponseService.Failure.class,()->response.complete(row,f.user().toHexString()));
        assertEquals(after,((Number)bookingUser(f).get("wallet")).doubleValue());assertEquals(1,mongo.getCollection(Collections.CONSULTANT_SLOTS_BOOKS).countDocuments());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
    }
    @Test void nativeTargetedIntakeClaimCannotConsumeAnOlderUnrelatedJob(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();Document form=nativeBookingForm(row);
        f.outbox().enqueue("older-unrelated","UNRELATED",new Document());mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id","older-unrelated"),new Document("$set",new Document("nextAttemptAt",new Date(1))));
        var claim=f.outbox().claimBookingForm(row.getObjectId("_id").toHexString(),form.get("payload",Document.class),form.getDate("createdAt"));assertEquals(form.get("_id"),claim.id());assertEquals("PENDING",mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id","older-unrelated")).first().get("status"));
    }
    @Test void nativeForegroundIntakeClaimsHaveOneWinnerAcrossTwoThreads()throws Exception{
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();Document form=nativeBookingForm(row);var start=new CyclicBarrier(2);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return f.outbox().claimBookingForm(row.getObjectId("_id").toHexString(),form.get("payload",Document.class),form.getDate("createdAt"));});var b=pool.submit(()->{start.await();return f.outbox().claimBookingForm(row.getObjectId("_id").toHexString(),form.get("payload",Document.class),form.getDate("createdAt"));});assertNotEquals(a.get(5,TimeUnit.SECONDS)==null,b.get(5,TimeUnit.SECONDS)==null);assertEquals(1,((Number)nativeBookingForm(row).get("attempts")).intValue());}finally{pool.shutdownNow();}
    }
    @Test void nativeFormReviewCheckpointCannotOverwriteANewerClaim(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();Document form=nativeBookingForm(row);var claim=f.outbox().claimBookingForm(row.getObjectId("_id").toHexString(),form.get("payload",Document.class),form.getDate("createdAt"));
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",claim.id()),new Document("$set",new Document("claimToken","new-native-worker")));assertThrows(IllegalStateException.class,()->f.outbox().retainBookingFormReview(claim));assertEquals("RUNNING",nativeBookingForm(row).get("status"));assertEquals("new-native-worker",nativeBookingForm(row).get("claimToken"));
    }
    @Test void nativeBookingHttpResponseCannotBypassMissingOriginAuthority(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).deleteOne(new Document("_id","BOOKING_INTAKE:"+row.get("_id")));
        assertThrows(BookingHttpResponseService.Failure.class,()->nativeBookingResponse(f).complete(row,f.user().toHexString()));verify(f.chat(),never()).feedFirstMessageForm(anyMap());assertEquals("PENDING",nativeBookingForm(row).get("status"));
    }
    @Test void nativeBookingResponseCannotRunNetworkInsideAMongoTransaction(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();var response=nativeBookingResponse(f);
        new org.springframework.transaction.support.TransactionTemplate(new MongoTransactionManager(factory)).execute(status->{assertEquals("BOOKING_RESPONSE_TRANSACTION_FORBIDDEN",assertThrows(BookingHttpResponseService.Failure.class,()->response.complete(row,f.user().toHexString())).getMessage());return null;});verify(f.chat(),never()).feedFirstMessageForm(anyMap());assertEquals("PENDING",nativeBookingForm(row).get("status"));
    }
    @Test void nativeUnknownDispatchCannotBeReclaimedByForegroundAfterProcessRestart(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();Document form=nativeBookingForm(row);
        mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",form.get("_id")),new Document("$set",new Document("work.bookingChat",new Document("state","DISPATCHING").append("dispatchId","00000000-0000-4000-8000-000000000001"))));
        assertNull(f.outbox().claimBookingForm(row.getObjectId("_id").toHexString(),form.get("payload",Document.class),form.getDate("createdAt")));assertThrows(BookingHttpResponseService.Failure.class,()->nativeBookingResponse(f).complete(row,f.user().toHexString()));verify(f.chat(),never()).feedFirstMessageForm(anyMap());
    }
    private BookingHttpResponseService nativeBookingResponse(BookingFlow f){return new BookingHttpResponseService(mongo,f.outbox(),bookingIntakeDelivery(f));}
    @Test void nativeRejectedHttpReturnCheckpointDoesNotTurnIntoMutableInMemoryProof(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("work.bookingChat.httpReturned",new Document("$exists",false))));
        assertThrows(BookingHttpResponseService.Failure.class,()->nativeBookingResponse(f).complete(row,f.user().toHexString()));
        Document marker=nativeBookingForm(row).get("work",Document.class).get("bookingChat",Document.class);assertFalse(marker.containsKey("httpReturned"));assertEquals("REVIEW",marker.get("state"));verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
        assertThrows(BookingHttpResponseService.Failure.class,()->nativeBookingResponse(f).complete(row,f.user().toHexString()));verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
    }
    private Document nativeBookingForm(Document row){return mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id","BOOKING_CHAT_FORM:"+row.get("_id"))).first();}

    @Test void bookingCommitNativePublicationOriginAndHeldCallAreInTheOriginalTransaction(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();Document origin=nativeResponseOrigin(row),call=nativeResponseCall(row);
        assertEquals(BookingResponsePublication.POLICY,origin.get("responsePolicy"));assertEquals("AWAITING_HTTP_RESPONSE",origin.get("responseState"));assertEquals("HELD",call.get("status"));assertEquals(origin.get("responseId"),call.get("payload",Document.class).get("responseId"));assertFalse(origin.containsKey("responseReceipt"));
    }
    @Test void nativeResponsePublicationCommitsReceiptAndCallTogetherAndReplaysWithoutNewTimestamp(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());var service=nativeResponsePublication(f);var ticket=service.prepare(row,f.user().toHexString());assertEquals("HELD",nativeResponseCall(row).get("status"));service.publish(ticket);
        Document receipt=nativeResponseOrigin(row).get("responseReceipt",Document.class);assertEquals("PENDING",nativeResponseCall(row).get("status"));service.publish(ticket);assertEquals(receipt,nativeResponseOrigin(row).get("responseReceipt"));BookingResponsePublication.requirePublished(mongo,nativeResponseCall(row).get("payload",Document.class));
    }
    @Test void failedNativeResponseOriginWriteRollsBackIntakeFenceAndKeepsCallHeld(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());var service=nativeResponsePublication(f);var ticket=service.prepare(row,f.user().toHexString());
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_BOOKING_CLAIMS).append("validator",new Document("responseState",new Document("$ne","PUBLISHED"))));var failure=assertThrows(RuntimeException.class,()->service.publish(ticket));assertMongoValidationFailure(failure);assertEquals("AWAITING_HTTP_RESPONSE",nativeResponseOrigin(row).get("responseState"));assertFalse(nativeResponseOrigin(row).containsKey("responseReceipt"));assertEquals("HELD",nativeResponseCall(row).get("status"));assertFalse(nativeBookingForm(row).containsKey("responsePublicationFence"));
    }
    @Test void failedNativeHeldToPendingWriteCannotLeaveAPublishedOrigin(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());var service=nativeResponsePublication(f);var ticket=service.prepare(row,f.user().toHexString());
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX).append("validator",new Document("$or",List.of(new Document("type",new Document("$ne","CALL_INITIATE")),new Document("status",new Document("$ne","PENDING"))))));var failure=assertThrows(RuntimeException.class,()->service.publish(ticket));assertMongoValidationFailure(failure);assertEquals("AWAITING_HTTP_RESPONSE",nativeResponseOrigin(row).get("responseState"));assertFalse(nativeResponseOrigin(row).containsKey("responseReceipt"));assertFalse(nativeBookingForm(row).containsKey("responsePublicationFence"));assertEquals("HELD",nativeResponseCall(row).get("status"));
    }
    @Test void nativeBackgroundClaimCannotPickTheInitialHeldCall(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());var post=f.outbox().claimNextDue();assertEquals("BOOKING_POST_PROCESSING",post.type());f.outbox().markCompleted(post);assertNull(f.outbox().claimNextDue());assertEquals("HELD",nativeResponseCall(row).get("status"));assertEquals(0,((Number)nativeResponseCall(row).get("attempts")).intValue());}
    @Test void nativeForcedRunnableBookingJobCannotBypassUnpublishedAuthority(){
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());Document call=nativeResponseCall(row);mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",call.get("_id")),new Document("$set",new Document("status","RUNNING").append("claimToken","synthetic-bypass")));
        var raw=nativeResponseCall(row);var job=new CallIntegrationOutboxService.ClaimedJob(raw.getString("_id"),"CALL_INITIATE",raw.get("payload",Document.class),1,List.of(),raw);var calls=mock(CallLifecycleService.class);var integration=new BookingIntegrationService(mongo,f.outbox(),calls,mock(PushNotificationService.class),bookingIntakeDelivery(f));assertThrows(BookingIntakeOrder.ReviewRequired.class,()->integration.initiate(job));verifyNoInteractions(calls);
    }
    @Test void nativeConcurrentPublicationsKeepOneOriginalReceipt()throws Exception{
        var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());var service=nativeResponsePublication(f);var ticket=service.prepare(row,f.user().toHexString());var pool=Executors.newFixedThreadPool(2);var start=new CyclicBarrier(2);
        try{java.util.concurrent.Callable<Boolean> publish=()->{start.await();try{service.publish(ticket);return true;}catch(RuntimeException conflict){boolean valid=conflict instanceof BookingIntakeOrder.ReviewRequired;for(Throwable c=conflict;c!=null;c=c.getCause())if(c instanceof com.mongodb.MongoException m&&(m.hasErrorLabel("TransientTransactionError")||m.getCode()==112))valid=true;assertTrue(valid);return false;}};var a=pool.submit(publish);var b=pool.submit(publish);assertTrue(a.get(5,TimeUnit.SECONDS)|b.get(5,TimeUnit.SECONDS));Document receipt=nativeResponseOrigin(row).get("responseReceipt",Document.class);assertNotNull(receipt);assertEquals("PENDING",nativeResponseCall(row).get("status"));service.publish(ticket);assertEquals(receipt,nativeResponseOrigin(row).get("responseReceipt"));}finally{pool.shutdownNow();}
    }
    @Test void nativeQueuedScheduledBookingHasNoInitialCallToPublish(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"session-book")).data();double balance=((Number)bookingUser(f).get("wallet")).doubleValue();nativeBookingResponse(f).complete(row,f.user().toHexString());assertNull(nativeResponsePublication(f).prepare(row,f.user().toHexString()));assertEquals("NOT_APPLICABLE",nativeResponseOrigin(row).get("responseState"));assertNull(nativeResponseCall(row));assertEquals(balance,((Number)bookingUser(f).get("wallet")).doubleValue());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());}
    @Test void nativeLostIntakeProofAfterTicketDoesNotAuthorizePublication(){var f=bookingCommitFlow();Document row=f.service().book(bookingUser(f),bookingRequest(f,"chat")).data();nativeBookingResponse(f).complete(row,f.user().toHexString());var service=nativeResponsePublication(f);var ticket=service.prepare(row,f.user().toHexString());mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).updateOne(new Document("_id",nativeBookingForm(row).get("_id")),new Document("$unset",new Document("work.bookingChat","")));assertThrows(RuntimeException.class,()->service.publish(ticket));assertEquals("HELD",nativeResponseCall(row).get("status"));assertFalse(nativeResponseOrigin(row).containsKey("responseReceipt"));}
    @Test void nativeControllerAndConfiguredWriterPublishOnlyAfterTheResponseIsWritten()throws Exception{
        var f=bookingCommitFlow();when(f.chat().isReady()).thenReturn(true);var publication=nativeResponsePublication(f);var principal=new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","user","phone","7000000001","phonePrefix","91"));var users=mock(com.vedicmeet.appserver.security.AuthUserService.class);when(users.load(principal)).thenReturn(bookingUser(f));
        var controller=new UserSessionController(mock(UserSessionReadService.class),users,f.service(),nativeBookingResponse(f),publication,mock(UserSessionCouponService.class),mock(UserFixedSessionBookingService.class),mock(UserSessionCommandService.class),true,false,false,true,true,true,true);
        var result=controller.book(principal,bookingRequest(f,"chat"));assertEquals(200,result.getStatusCode().value());assertInstanceOf(BookingResponseEnvelope.class,result.getBody());Document row=mongo.getCollection(Collections.WAITLISTS).find().first();assertEquals("HELD",nativeResponseCall(row).get("status"));
        var builder=new org.springframework.http.converter.json.Jackson2ObjectMapperBuilder();new com.vedicmeet.appserver.config.JacksonConfig().mongoJsonCustomizer().customize(builder);var converter=new BookingResponseMessageConverter(new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(builder.build()),publication);var response=new org.springframework.mock.http.MockHttpOutputMessage();converter.write(result.getBody(),org.springframework.http.MediaType.APPLICATION_JSON,response);assertTrue(new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getBodyAsBytes()).get("success").asBoolean());assertEquals("PENDING",nativeResponseCall(row).get("status"));assertEquals("PUBLISHED",nativeResponseOrigin(row).get("responseState"));verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
    }
    @Test void bookingWireNativeClientFinishesBeforeRealMongoPublicationCommits()throws Exception{
        nativeBookingWire(false);
    }
    @Test void bookingWireNativePublicationFailureKeepsSentBodyAndRollsBackAuthority()throws Exception{
        nativeBookingWire(true);
    }
    /** Only this fixture's principal lookup is synthetic; MVC/framing and Mongo publication are real. */
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @org.springframework.web.servlet.config.annotation.EnableWebMvc
    @org.springframework.context.annotation.Import({BookingResponseWebConfig.class,BookingResponseConverterInstaller.class})
    public static class NativeBookingWireWeb implements org.springframework.web.servlet.config.annotation.WebMvcConfigurer {
        private final com.vedicmeet.appserver.security.AuthPrincipal principal;
        public NativeBookingWireWeb(com.vedicmeet.appserver.security.AuthPrincipal principal){this.principal=principal;}
        @Override public void configureMessageConverters(List<org.springframework.http.converter.HttpMessageConverter<?>> converters){
            var builder=new org.springframework.http.converter.json.Jackson2ObjectMapperBuilder();
            new com.vedicmeet.appserver.config.JacksonConfig().mongoJsonCustomizer().customize(builder);
            converters.add(new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(builder.build()));
        }
        @Override public void addArgumentResolvers(List<org.springframework.web.method.support.HandlerMethodArgumentResolver> resolvers){
            resolvers.add(new com.vedicmeet.appserver.security.CurrentUserArgumentResolver());
        }
        @Override public void addInterceptors(org.springframework.web.servlet.config.annotation.InterceptorRegistry registry){
            registry.addInterceptor(new org.springframework.web.servlet.HandlerInterceptor(){
                @Override public boolean preHandle(jakarta.servlet.http.HttpServletRequest req,jakarta.servlet.http.HttpServletResponse res,Object handler){
                    req.setAttribute(com.vedicmeet.appserver.security.JwtAuthFilter.PRINCIPAL_ATTR,principal);return true;
                }
            });
        }
    }
    private static final class NativeBlockedPublication extends BookingResponsePublication {
        final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),finished=new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicReference<RuntimeException> failure=new java.util.concurrent.atomic.AtomicReference<>();
        private final BookingResponsePublication transactionalDelegate;
        NativeBlockedPublication(MongoTemplate mongo,BookingChatFormDeliveryService forms,BookingResponsePublication delegate){
            super(mongo,forms);this.transactionalDelegate=delegate;
        }
        @Override public void publish(Ticket ticket){
            try{
                assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
                entered.countDown();
                if(!release.await(20,TimeUnit.SECONDS))throw new IllegalStateException("SYNTHETIC_PUBLICATION_RELEASE_TIMEOUT");
                transactionalDelegate.publish(ticket);
            }catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException("SYNTHETIC_PUBLICATION_INTERRUPTED");}
            catch(RuntimeException error){failure.set(error);throw error;}
            finally{finished.countDown();}
        }
    }
    private void nativeBookingWire(boolean rejectPublication)throws Exception{
        var f=bookingCommitFlow();when(f.chat().isReady()).thenReturn(true);
        if(rejectPublication)factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_BOOKING_CLAIMS)
                .append("validator",new Document("responseState",new Document("$ne","PUBLISHED"))));
        var forms=bookingIntakeDelivery(f);
        var delegate=transactional(new BookingResponsePublication(mongo,forms),BookingResponsePublication.class);
        var blocked=new NativeBlockedPublication(mongo,forms,delegate);
        var principal=new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","user","phone","7000000001","phonePrefix","91"));
        var users=mock(com.vedicmeet.appserver.security.AuthUserService.class);when(users.load(principal)).thenReturn(bookingUser(f));
        var controller=new UserSessionController(mock(UserSessionReadService.class),users,f.service(),nativeBookingResponse(f),blocked,
                mock(UserSessionCouponService.class),mock(UserFixedSessionBookingService.class),mock(UserSessionCommandService.class),true,false,false,true,true,true,true);
        var application=new org.springframework.web.context.support.AnnotationConfigWebApplicationContext();
        application.addBeanFactoryPostProcessor(beans->{beans.registerSingleton("publication",blocked);beans.registerSingleton("wirePrincipal",principal);beans.registerSingleton("bookingController",controller);});
        application.register(NativeBookingWireWeb.class);
        // New private fixture directory only. Retained for audit; no pre-existing webapp/service is used.
        var temporary=java.nio.file.Files.createTempDirectory("vm-native-booking-wire-");
        var server=new org.apache.catalina.startup.Tomcat();server.setBaseDir(temporary.toString());server.setPort(0);
        server.getConnector().setProperty("address","127.0.0.1");
        var context=server.addContext("",temporary.toString());context.setParentClassLoader(getClass().getClassLoader());
        ((org.apache.tomcat.util.scan.StandardJarScanner)context.getJarScanner()).setScanClassPath(false);
        var servlet=org.apache.catalina.startup.Tomcat.addServlet(context,"native-booking",new org.springframework.web.servlet.DispatcherServlet(application));
        servlet.setLoadOnStartup(1);context.addServletMappingDecoded("/","native-booking");
        CompletableFuture<java.net.http.HttpResponse<String>> response=null;
        try{
            server.start();
            var client=java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).version(java.net.http.HttpClient.Version.HTTP_1_1).build();
            String body=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(bookingRequest(f,"chat"));
            var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+server.getConnector().getLocalPort()+"/v2/v1/user/session/book"))
                    .timeout(java.time.Duration.ofSeconds(20)).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
            response=client.sendAsync(request,java.net.http.HttpResponse.BodyHandlers.ofString());
            assertTrue(blocked.entered.await(10,TimeUnit.SECONDS),"Real MVC never reached response publication");
            assertEquals(1,blocked.release.getCount(),"Publication must still be blocked when client finishes reading");
            var actual=response.get(3,TimeUnit.SECONDS);assertEquals(200,actual.statusCode());
            var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(actual.body());assertTrue(json.path("success").asBoolean());assertEquals(2,json.size());
            Document row=mongo.getCollection(Collections.WAITLISTS).find().first();assertNotNull(row);
            assertEquals(row.getObjectId("_id").toHexString(),json.path("data").path("_id").asText());assertEquals("waiting",json.path("data").path("status").asText());
            assertFalse(actual.body().contains("responseId"));assertFalse(actual.body().contains("ticket"));
            assertEquals("HELD",nativeResponseCall(row).get("status"));assertEquals("AWAITING_HTTP_RESPONSE",nativeResponseOrigin(row).get("responseState"));
            blocked.release.countDown();assertTrue(blocked.finished.await(10,TimeUnit.SECONDS),"Real Mongo publication never completed");
            if(rejectPublication){
                assertNotNull(blocked.failure.get());assertMongoValidationFailure(blocked.failure.get());
                assertEquals("HELD",nativeResponseCall(row).get("status"));assertEquals("AWAITING_HTTP_RESPONSE",nativeResponseOrigin(row).get("responseState"));
                assertFalse(nativeResponseOrigin(row).containsKey("responseReceipt"));assertFalse(nativeBookingForm(row).containsKey("responsePublicationFence"));
                assertEquals(actual.body(),response.get().body(),"Post-response failure must not append another body");
            }else{
                assertNull(blocked.failure.get());assertEquals("PUBLISHED",nativeResponseOrigin(row).get("responseState"));assertEquals("PENDING",nativeResponseCall(row).get("status"));
                assertNotNull(nativeResponseOrigin(row).get("responseReceipt"));assertEquals(1,((Number)nativeBookingForm(row).get("responsePublicationFence")).intValue());
            }
            assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments());assertEquals(200,((Number)bookingUser(f).get("wallet")).doubleValue());
            assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());verify(f.chat(),times(1)).feedFirstMessageForm(anyMap());
        }finally{
            blocked.release.countDown();
            if(response!=null){try{response.get(5,TimeUnit.SECONDS);}catch(Exception ignored){response.cancel(true);}}
            try{if(blocked.entered.getCount()==0)assertTrue(blocked.finished.await(10,TimeUnit.SECONDS));}
            finally{try{server.stop();}finally{server.destroy();application.close();}}
        }
    }
    private BookingResponsePublication nativeResponsePublication(BookingFlow f){return transactional(new BookingResponsePublication(mongo,bookingIntakeDelivery(f)),BookingResponsePublication.class);}
    private Document nativeResponseOrigin(Document row){return mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS).find(new Document("_id","BOOKING_INTAKE:"+row.get("_id"))).first();}
    private Document nativeResponseCall(Document row){return mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).find(new Document("_id","CALL_INITIATE:"+row.get("_id"))).first();}

    @Test void discoveryNativeCallAvailabilityPrecedesModeRankAndBusyIsProgressOnly() {
        ObjectId first=discoveryConsultant("first",true,false,1,50);
        ObjectId second=discoveryConsultant("second",true,false,2,100);
        ObjectId unranked=discoveryConsultant("unranked",true,false,0,0);
        ObjectId busy=discoveryConsultant("busy",true,false,1,500);
        ObjectId offline=discoveryConsultant("offline",false,true,1,1000);
        mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("consultant_id",busy.toHexString()).append("status","progress"));
        mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("consultant_id",second.toHexString()).append("status","completed"));
        Map<String,Object> result=new com.vedicmeet.appserver.discovery.ConsultantListService(mongo).consultantList(Map.of("ConsultType","CALL"),null);
        assertEquals(List.of(first,second,unranked,busy,offline),discoveryIds(result));
        assertEquals(5,((Number)result.get("total")).intValue());
        @SuppressWarnings("unchecked") List<Document> rows=(List<Document>)result.get("list");
        assertEquals(true,rows.get(3).get("isBusy"));assertEquals(false,rows.get(1).get("isBusy"));
        assertEquals(Set.of("list","total","userMembership"),result.keySet());
    }
    @Test void discoveryNativeChatRankingUsesChatWeeklyTimeBeforeLanguageAndProblems() {
        ObjectId a=discoveryConsultant("longer",false,true,5,1);
        ObjectId b=discoveryConsultant("shorter",true,true,1,500);
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",a),new Document("$set",new Document("serviceModes.chat",1).append("WeeklyChatOnline",100).append("language",List.of("English"))));
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",b),new Document("$set",new Document("serviceModes.chat",1).append("WeeklyChatOnline",1).append("language",List.of("Hindi")).append("expertise",List.of("Love"))));
        Map<String,Object> result=new com.vedicmeet.appserver.discovery.ConsultantListService(mongo).consultantList(Map.of("ConsultType"," chat ","language","hi","problems","love"),null);
        assertEquals(List.of(a,b),discoveryIds(result));
    }
    @Test void discoveryNativeReviewsAreApprovedAndPageScopedWithDecimalExtras() {
        ObjectId a=discoveryConsultant("visible",true,true,1,1);
        ObjectId b=discoveryConsultant("other",true,true,2,1);
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",a),new Document("$set",new Document("extras.group","vip").append("totalReviewsOfConsultant",9999)));
        mongo.getCollection(Collections.SEED_MASTERS).insertOne(new Document("for","consultantMasterSettings").append("data",new Document("AddReviews",new Document("vip","12.5"))));
        mongo.getCollection(Collections.REVIEW_AND_RATINGS).insertMany(List.of(new Document("consultantId",a).append("status",true),new Document("consultantId",a).append("status",false),new Document("consultantId",b).append("status",true)));
        Map<String,Object> result=new com.vedicmeet.appserver.discovery.ConsultantListService(mongo).consultantList(Map.of("ConsultType","CALL","limit","1"),null);
        assertEquals(List.of(a),discoveryIds(result));
        @SuppressWarnings("unchecked") List<Document> rows=(List<Document>)result.get("list");
        assertEquals(13.5,((Number)rows.get(0).get("totalReviewsOfConsultant")).doubleValue());
        assertEquals(2,((Number)result.get("total")).intValue());
    }
    @Test void discoveryNativeOnlineFilterAndPagePrefixMatchPinnedPipeline() {
        ObjectId a=discoveryConsultant("a",true,true,1,1),b=discoveryConsultant("b",true,true,2,1);
        discoveryConsultant("offline",true,false,3,1);
        Map<String,Object> result=new com.vedicmeet.appserver.discovery.ConsultantListService(mongo).consultantList(Map.of("ConsultType","CALL","filter",Map.of("isOnline",true),"boostType","CHAT","page","2pages","limit","1.7"),null);
        assertEquals(List.of(b),discoveryIds(result));assertNotEquals(a,b);
        assertEquals(2,((Number)result.get("total")).intValue());
    }
    @Test void discoveryNativeInvalidPaginationIsNotSilentlyReplacedWithDefaults() {
        discoveryConsultant("a",true,true,1,1);
        assertThrows(RuntimeException.class,()->new com.vedicmeet.appserver.discovery.ConsultantListService(mongo).consultantList(Map.of("limit",0),null));
        assertThrows(RuntimeException.class,()->new com.vedicmeet.appserver.discovery.ConsultantListService(mongo).consultantList(Map.of("page","bad"),null));
    }
    private ObjectId discoveryConsultant(String name,boolean voice,boolean chat,int rank,int weekly) {
        ObjectId id=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",id).append("accountName",name)
            .append("status",true).append("isDeleted",false).append("isAdminVerify",true)
            .append("sessionsStatus",new Document("isVoiceLive",voice).append("isChatLive",chat))
            .append("serviceModes",new Document("audio",rank).append("chat",rank))
            .append("WeeklyCallOnline",weekly).append("language",List.of("English")));
        return id;
    }
    @SuppressWarnings("unchecked") private List<Object> discoveryIds(Map<String,Object> result) {
        return ((List<Document>)result.get("list")).stream().map(row->row.get("_id")).toList();
    }

    @Test void statisticsNativeDailyUsesSecondThirdCallsAndConversionCallDate() {
        var window=ConsultantStatisticsPlan.window(ConsultantStatisticsPlan.Period.DAILY,java.time.Instant.parse("2026-11-17T03:00:00Z"));
        ObjectId a=new ObjectId(),b=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertMany(List.of(new Document("_id",a).append("newCustomerCount",7).append("wallet",123),new Document("_id",b).append("newCustomerCount",8)));
        long start=window.start().getTime();mongo.getCollection(Collections.WAITLISTS).insertMany(List.of(
            statisticCall(a,"repeat-user",start-86400000,"private_call",60),statisticCall(a,"repeat-user",start+3600000,"private_call",60),statisticCall(a,"repeat-user",start+7200000,"private_call",60),
            statisticCall(a,"converted-user",start-7200000,"query",0),statisticCall(a,"converted-user",start-3600000,"query",0),statisticCall(a,"converted-user",start+1800000,"private_call",60),
            statisticCall(a,"tomorrow-user",start+10800000,"query",0),statisticCall(a,"tomorrow-user",start+93600000,"private_call",60)));
        var raw=new ConsultantStatisticsStore(mongo,30);var rows=raw.waitlistRows(window);var plan=ConsultantStatisticsPlan.operations(window.period(),rows,List.of());
        transactional(raw,ConsultantStatisticsStore.class).publish(window,plan,new Date());
        Document actual=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",a)).first();
        assertEquals(1,((Number)actual.get("newCustomerCount")).intValue());assertEquals(1,((Number)actual.get("repeatCustomerCount")).intValue());assertEquals(1,((Number)actual.get("queryConversionCount")).intValue());assertEquals(123,actual.get("wallet"));
        assertEquals(0,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",b)).first().get("newCustomerCount"));
    }
    @Test void statisticsNativeWeeklyPreservesLoyalThresholdBusyUnitsAndOnlineOrWindow() {
        var window=ConsultantStatisticsPlan.window(ConsultantStatisticsPlan.Period.WEEKLY,java.time.Instant.parse("2026-11-23T03:00:00Z"));long start=window.start().getTime();ObjectId a=new ObjectId(),b=new ObjectId();
        mongo.getCollection(Collections.CONSULTANTS).insertMany(List.of(new Document("_id",a),new Document("_id",b)));
        List<Document> calls=new ArrayList<>();for(int i=0;i<5;i++)calls.add(statisticCall(a,"five-calls",start+i*3600000L,"private_call",60));for(int i=0;i<4;i++)calls.add(statisticCall(a,"four-calls",start+(i+6)*3600000L,"private_call",120));mongo.getCollection(Collections.WAITLISTS).insertMany(calls);
        mongo.getCollection(Collections.ONLINE_RECORDS).insertMany(List.of(
            new Document("consultantId",a).append("type","CHAT").append("createdAt",new Date(start+1000)).append("startTime",new Date(start-86400000)).append("durationMinutes",4),
            new Document("consultantId",a).append("type","CALL").append("createdAt",new Date(start-86400000)).append("startTime",new Date(start+1000)).append("durationMinutes",6),
            new Document("consultantId",a).append("type","CHAT").append("createdAt",new Date(start-86400000)).append("startTime",new Date(start-86400000)).append("durationMinutes",100),
            new Document("consultantId",a).append("type","APP").append("createdAt",new Date(start+1000)).append("durationMinutes",100),
            new Document("consultantId",b).append("type","CHAT").append("createdAt",new Date(start+1000)).append("durationMinutes",2.345)));
        var raw=new ConsultantStatisticsStore(mongo,30);var plan=ConsultantStatisticsPlan.operations(window.period(),raw.waitlistRows(window),raw.onlineRows(window));transactional(raw,ConsultantStatisticsStore.class).publish(window,plan,new Date());
        Document actual=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",a)).first();assertEquals(1,((Number)actual.get("loyalCustomerCount")).intValue());assertEquals(13,((Number)actual.get("busyTimeMinutes")).doubleValue());assertEquals(4,((Number)actual.get("WeeklyChatOnline")).doubleValue());assertEquals(6,((Number)actual.get("WeeklyCallOnline")).doubleValue());
        assertEquals(2.35,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",b)).first().get("WeeklyChatOnline")).doubleValue());
    }
    @Test void statisticsNativeBulkFailureRollsBackResetAndPeriodFence() {
        var window=ConsultantStatisticsPlan.window(ConsultantStatisticsPlan.Period.DAILY,java.time.Instant.parse("2026-11-17T03:00:00Z"));ObjectId a=new ObjectId(),b=new ObjectId();Date prior=new Date(window.end().getTime()-86400000);
        mongo.getCollection(Collections.CONSULTANTS).insertMany(List.of(new Document("_id",a).append("newCustomerCount",7),new Document("_id",b).append("newCustomerCount",8)));
        mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS).insertOne(new Document("_id","DAILY").append("windowEnd",prior).append("revision",5));
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.CONSULTANTS).append("validator",new Document("$or",List.of(new Document("_id",new Document("$ne",a)),new Document("newCustomerCount",new Document("$lte",1))))));
        var plan=ConsultantStatisticsPlan.operations(window.period(),List.of(new Document("consultant_id",a.toHexString()).append("New_Customer",9)),List.of());
        var store=transactional(new ConsultantStatisticsStore(mongo,30),ConsultantStatisticsStore.class);assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->store.publish(window,plan,new Date())));
        assertEquals(7,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",a)).first().get("newCustomerCount"));assertEquals(8,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",b)).first().get("newCustomerCount"));
        Document fence=mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS).find(new Document("_id","DAILY")).first();assertEquals(prior,fence.get("windowEnd"));assertEquals(5,fence.get("revision"));
    }
    @Test void statisticsNativeOldPeriodCannotEraseTheNewerPublishedValues() {
        var newer=ConsultantStatisticsPlan.window(ConsultantStatisticsPlan.Period.DAILY,java.time.Instant.parse("2026-11-17T03:00:00Z"));var older=ConsultantStatisticsPlan.window(ConsultantStatisticsPlan.Period.DAILY,java.time.Instant.parse("2026-11-16T03:00:00Z"));ObjectId a=new ObjectId();
        mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",a).append("newCustomerCount",8));mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS).insertOne(new Document("_id","DAILY").append("windowEnd",newer.end()));
        var store=transactional(new ConsultantStatisticsStore(mongo,30),ConsultantStatisticsStore.class);
        assertThrows(ConsultantStatisticsStore.SupersededWindow.class,()->store.publish(older,ConsultantStatisticsPlan.operations(older.period(),List.of(),List.of()),new Date()));
        assertEquals(8,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",a)).first().get("newCustomerCount"));assertEquals(newer.end(),mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS).find(new Document("_id","DAILY")).first().get("windowEnd"));
    }
    @Test void statisticsNativeSamePeriodRepeatRecomputesWithoutDoublingCounters() {
        var window=ConsultantStatisticsPlan.window(ConsultantStatisticsPlan.Period.DAILY,java.time.Instant.parse("2026-11-17T03:00:00Z"));ObjectId a=new ObjectId();mongo.getCollection(Collections.CONSULTANTS).insertOne(new Document("_id",a).append("WeeklyChatOnline",99));
        var store=transactional(new ConsultantStatisticsStore(mongo,30),ConsultantStatisticsStore.class);var plan=ConsultantStatisticsPlan.operations(window.period(),List.of(new Document("consultant_id",a.toHexString()).append("New_Customer",2)),List.of());store.publish(window,plan,new Date());store.publish(window,plan,new Date());
        Document row=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",a)).first();assertEquals(2,row.get("newCustomerCount"));assertEquals(99,row.get("WeeklyChatOnline"));assertEquals(2,mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS).find(new Document("_id","DAILY")).first().get("revision"));
    }
    private Document statisticCall(ObjectId consultant,String user,long createdAt,String usedFor,int seconds) {
        return new Document("consultant_id",consultant.toHexString()).append("user_id",user).append("status","completed").append("used_for",usedFor).append("createdAt",new Date(createdAt)).append("onCompletion",new Document("callDurationInSeconds",seconds));
    }

    @Test void availabilityLateOutboxFailureRollsBackStatusTrackingAndCounters() {
        ObjectId id=onlineActor(new Document("isChatLive",false));
        var broken=mock(CallIntegrationOutboxService.class);
        doThrow(new IllegalStateException("synthetic-outbox-failure")).when(broken).enqueue(anyString(),anyString(),any());
        var preferences=atomicAvailabilityPreferences(broken);
        assertThrows(RuntimeException.class,()->preferences.updateSessionStatus(new Document("_id",id),"isChatLive",true,null));
        assertAvailabilityRolledBack(id);
    }

    @Test void availabilityTrackingInsertFailureRollsBackStatusInsteadOfReportingPartialSuccess() {
        ObjectId id=onlineActor(new Document("isChatLive",false));
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.ONLINE_RECORDS)
                .append("validator",new Document("type",new Document("$ne","ANY"))));
        var preferences=atomicAvailabilityPreferences(new CallIntegrationOutboxService(mongo));
        var failure=assertThrows(com.vedicmeet.appserver.consultant.ConsultantOnlineTimeService.TrackingFailure.class,
                ()->preferences.updateSessionStatus(new Document("_id",id),"isChatLive",true,null));
        assertEquals("Internal server error",failure.getMessage());assertNativeValidatorOrigin(failure);
        assertAvailabilityRolledBack(id);
    }

    @Test void availabilityRealOutboxInsertRejectionRollsBackPreviouslyWrittenOnlineRows() {
        ObjectId id=onlineActor(new Document("isChatLive",false));
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.JAVA_INTEGRATION_OUTBOX)
                .append("validator",new Document("type",new Document("$ne","CONSULTANT_AVAILABILITY_CHANGED"))));
        var preferences=atomicAvailabilityPreferences(new CallIntegrationOutboxService(mongo));
        assertNativeValidatorOrigin(assertThrows(RuntimeException.class,()->preferences.updateSessionStatus(new Document("_id",id),"isChatLive",true,null)));
        assertAvailabilityRolledBack(id);
    }

    @Test void availabilityReconciliationCannotUseStaleTrueSnapshotToReopenOfflineRecords() {
        ObjectId id=onlineActor(new Document("isChatLive",false));
        onlineDashboardStore().reconcileAvailability(id,new Document("isChatLive",true),new Date());
        assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());
        assertEquals(false,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first()
                .get("sessionsStatus",Document.class).get("isChatLive"));
    }

    @Test void availabilitySameStateRetriesKeepOneOpenModeAndOneDailyCount() {
        ObjectId id=onlineActor(new Document("isChatLive",false));
        var preferences=atomicAvailabilityPreferences(new CallIntegrationOutboxService(mongo));
        for(int i=0;i<3;i++)preferences.updateSessionStatus(new Document("_id",id),"isChatLive",true,null);
        assertEquals(2,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
        Document daily=mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first();
        assertEquals(1,((Number)daily.get("chatSessionCount")).intValue());
        assertEquals(1,((Number)daily.get("anySessionCount")).intValue());
        // A new HTTP operation is not an idempotency-key retry: each retains its own notification job.
        assertEquals(3,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test void availabilityToggleAndDashboardShareOneConsultantWriteFence() throws Exception {
        ObjectId id=onlineActor(new Document("isChatLive",false));
        var preferences=atomicAvailabilityPreferences(new CallIntegrationOutboxService(mongo));
        var tracking=onlineDashboardStore();var pool=Executors.newFixedThreadPool(4);
        CountDownLatch ready=new CountDownLatch(4),go=new CountDownLatch(1);List<Future<Boolean>> futures=new ArrayList<>();
        try {
            for(int i=0;i<4;i++){final boolean toggle=(i&1)==0;futures.add(pool.submit(()->{
                ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));
                try {if(toggle)preferences.updateSessionStatus(new Document("_id",id),"isChatLive",true,null);
                    else tracking.dashboard(id,"today",new Date());return true;}
                catch(RuntimeException failure){Throwable cause=failure;
                    while(cause!=null&&!(cause instanceof com.mongodb.MongoException))cause=cause.getCause();
                    assertNotNull(cause,"Only actual Mongo transaction conflicts may reject a racing operation");
                    var conflict=(com.mongodb.MongoException)cause;
                    assertTrue(conflict.hasErrorLabel("TransientTransactionError")||conflict.getCode()==112||conflict.getCode()==251);
                    return false;}
            }));}
            assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();int committed=0;
            for(var future:futures)if(future.get(30,TimeUnit.SECONDS))committed++;
            assertTrue(committed>0);
            preferences.updateSessionStatus(new Document("_id",id),"isChatLive",true,null);
            tracking.dashboard(id,"today",new Date());
            for(String type:List.of("CHAT","ANY"))assertEquals(1,mongo.getCollection(Collections.ONLINE_RECORDS)
                    .countDocuments(new Document("consultantId",id).append("type",type).append("endTime",null)));
            Document daily=mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).find().first();
            assertEquals(1,((Number)daily.get("chatSessionCount")).intValue());
            assertEquals(1,((Number)daily.get("anySessionCount")).intValue());
        } finally {go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }

    private com.vedicmeet.appserver.consultant.ConsultantPreferenceService atomicAvailabilityPreferences(CallIntegrationOutboxService outbox) {
        var online=new com.vedicmeet.appserver.consultant.ConsultantOnlineTimeService(onlineDashboardStore(),true,true,true,true,"java");
        return transactional(new com.vedicmeet.appserver.consultant.ConsultantPreferenceService(mongo,outbox,online),
                com.vedicmeet.appserver.consultant.ConsultantPreferenceService.class);
    }
    private void assertAvailabilityRolledBack(ObjectId id) {
        Document actor=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first();
        assertEquals(false,actor.get("sessionsStatus",Document.class).get("isChatLive"));
        assertEquals(0,((Number)actor.get("__v")).intValue());
        assertEquals(0,mongo.getCollection(Collections.ONLINE_RECORDS).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test void mobileWalletNativeKeepsPrecisionAndNullRankWithoutWritingMoney() {
        ObjectId id=onlineActor(null);java.time.Clock clock=java.time.Clock.fixed(java.time.Instant.parse("2026-11-17T12:34:56.789Z"),java.time.ZoneOffset.UTC);
        mongo.getCollection(Collections.CONSULTANTS).updateOne(new Document("_id",id),new Document("$set",new Document("wallet",123)));
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(walletOverviewLedger(id,"42.675",Date.from(clock.instant())));
        Document before=mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first();
        var result=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,clock).wallet(new Document("_id",id),Map.of("filterBy","today"));
        assertEquals(42.675,((Number)result.get("availableBalance")).doubleValue());assertTrue(result.containsKey("myRanking"));assertNull(result.get("myRanking"));
        assertEquals("1.07",result.get("paymentGatewayCharge"));assertEquals("4.16",result.get("tdsCharge"));
        assertEquals(before,mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",id)).first());
        assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void mobileWalletNativeRankingUsesTheSourceActiveConsultantLookup() {
        ObjectId id=onlineActor(null),other=onlineActor(null);java.time.Clock clock=java.time.Clock.fixed(java.time.Instant.parse("2026-11-17T12:00:00Z"),java.time.ZoneOffset.UTC);
        mongo.getCollection(Collections.CONSULTANTS).updateMany(new Document("_id",new Document("$in",List.of(id,other))),new Document("$set",new Document("isActive",true)));
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertMany(List.of(walletOverviewLedger(id,"42.675",Date.from(clock.instant())),walletOverviewLedger(other,"100",Date.from(clock.instant()))));
        var result=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,clock).wallet(new Document("_id",id),Map.of("filterBy","today"));
        assertEquals(2,result.get("myRanking"));assertEquals(42.675,((Number)result.get("availableBalance")).doubleValue());
        assertEquals(2,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void mobileWalletNativeTodayStartsAtTheExactIstMidnightBoundary() {
        ObjectId id=onlineActor(null);java.time.Clock clock=java.time.Clock.fixed(java.time.Instant.parse("2026-09-07T18:30:00Z"),java.time.ZoneOffset.UTC);
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertMany(List.of(
                walletOverviewLedger(id,"100",new Date(clock.millis()-1)),walletOverviewLedger(id,"42.675",new Date(clock.millis()))));
        var result=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,clock).wallet(new Document("_id",id),Map.of("filterBy","today"));
        assertEquals(42.675,((Number)result.get("availableBalance")).doubleValue());
        assertEquals(142.675,((Number)result.get("lifeTimeEarning")).doubleValue());
    }
    @Test void mobileWalletNativeMalformedStoredCoinsFailInsteadOfBecomingZero() {
        ObjectId id=onlineActor(null);java.time.Clock clock=java.time.Clock.fixed(java.time.Instant.parse("2026-11-17T12:00:00Z"),java.time.ZoneOffset.UTC);
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(walletOverviewLedger(id,"invalid-test-coin",Date.from(clock.instant())));
        var service=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,clock);
        assertThrows(RuntimeException.class,()->service.wallet(new Document("_id",id),Map.of("filterBy","today")));
        assertEquals("invalid-test-coin",mongo.getCollection(Collections.WALLET_TRANSACTIONS).find().first().get("coins"));
        assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    private Document walletOverviewLedger(ObjectId consultant,Object coins,Date createdAt) {
        return new Document("consultantId",consultant).append("userType","cons").append("isConsTransfer",false)
                .append("transactionType",0).append("coins",coins).append("createdAt",createdAt).append("transactionFor","consult");
    }

    @Test void mobileWalletHistoryNativeKeepsStrictBucketsAndOnlySourceFilteredRows() {
        ObjectId actor=onlineActor(null),other=onlineActor(null);java.time.Clock clock=java.time.Clock.fixed(java.time.Instant.parse("2026-11-17T12:00:00Z"),java.time.ZoneOffset.UTC);
        var ledger=mongo.getCollection(Collections.WALLET_TRANSACTIONS);
        ledger.insertMany(List.of(
                walletOverviewLedger(actor,"2.675",Date.from(clock.instant())).append("meta",new Document("mode","chat").append("orderId","A")),
                walletOverviewLedger(other,"1000",Date.from(clock.instant())).append("meta",new Document("mode","chat")),
                walletOverviewLedger(actor,"1000",Date.from(clock.instant())).append("userType","user").append("meta",new Document("mode","chat")),
                walletOverviewLedger(actor,"1000",Date.from(clock.instant())).append("isConsTransfer",true).append("meta",new Document("mode","chat")),
                walletOverviewLedger(actor,"1000",Date.from(clock.instant())).append("transactionType",0.5).append("meta",new Document("mode","chat")),
                walletOverviewLedger(actor,"1000",Date.from(clock.instant())).append("transactionFor","WALLET_REFUND"),
                walletOverviewLedger(actor,"5",Date.from(clock.instant())).append("transactionType",1).append("transactionFor","PAYOUT")));
        var before=ledger.find().into(new ArrayList<>());
        var result=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,clock).walletHistory(new Document("_id",actor),null);
        Map<?,?> month=(Map<?,?>)((List<?>)result.get("monthlyData")).get(0);
        assertEquals(2.67,((Number)month.get("chatEarning")).doubleValue());assertEquals(5d,((Number)month.get("walletDeduct")).doubleValue());
        assertEquals(0d,((Number)month.get("walletRefund")).doubleValue());assertEquals(before,ledger.find().into(new ArrayList<>()));
        assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test void mobileWalletHistoryNativeKeepsStringZeroRatesAndIstDayBoundaries() {
        ObjectId actor=onlineActor(null);java.time.Clock clock=java.time.Clock.fixed(java.time.Instant.parse("2026-11-17T12:00:00Z"),java.time.ZoneOffset.UTC);
        mongo.getCollection(Collections.MASTERS).insertOne(new Document("payment",new Document("PG","0").append("TDS","0")));
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertMany(List.of(
                walletOverviewLedger(actor,"100",Date.from(java.time.Instant.parse("2026-11-09T18:30:00Z"))).append("meta",new Document("mode","chat").append("orderId",0)),
                walletOverviewLedger(actor,"20",Date.from(java.time.Instant.parse("2026-11-09T18:29:59.999Z"))).append("meta",new Document("mode","chat").append("orderId","A"))));
        var result=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,clock).walletHistoryQuery(new Document("_id",actor),Map.of("month","2026-11-extra"));
        Map<?,?> month=(Map<?,?>)((List<?>)result.get("monthlyData")).get(0);List<?> days=(List<?>)result.get("dayWiseData");
        assertEquals(120d,((Number)month.get("finalPayable")).doubleValue());assertEquals(0d,((Number)month.get("pgCharge")).doubleValue());assertEquals(1,month.get("ordersCount"));
        assertEquals("2026-11-10",((Map<?,?>)days.get(0)).get("date"));assertEquals("2026-11-09",((Map<?,?>)days.get(1)).get("date"));
    }
    @Test void mobilePayoutHistoryNativeUsesRuntimeZoneAndPreservesOriginalDocument() {
        ObjectId actor=onlineActor(null);var payouts=mongo.getCollection(Collections.CONSULTANT_PAYOUTS);
        payouts.insertOne(new Document("consultantId",actor).append("payOutDate",Date.from(java.time.Instant.parse("2026-06-01T00:00:00Z"))).append("__sortableDate","test-only-temporary"));
        java.time.Instant now=java.time.Instant.parse("2026-11-30T18:30:00Z");
        var utc=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,java.time.Clock.fixed(now,java.time.ZoneOffset.UTC));
        var ist=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,java.time.Clock.fixed(now,java.time.ZoneId.of("Asia/Kolkata")));
        List<?> utcRows=(List<?>)utc.payoutHistory(new Document("_id",actor)).get("list");assertEquals(1,utcRows.size());
        assertFalse(((Document)utcRows.get(0)).containsKey("__sortableDate"));assertTrue(payouts.find().first().containsKey("__sortableDate"));
        assertTrue(((List<?>)ist.payoutHistory(new Document("_id",actor)).get("list")).isEmpty());
    }
    @Test void mobilePayoutHistoryNativeKeepsFalsyFallbackAndWithinDayOrdering() {
        ObjectId actor=onlineActor(null);var payouts=mongo.getCollection(Collections.CONSULTANT_PAYOUTS);
        payouts.insertMany(List.of(
                new Document("consultantId",actor).append("name","early").append("payOutDate",Date.from(java.time.Instant.parse("2026-11-17T01:00:00Z"))),
                new Document("consultantId",actor).append("name","late").append("payOutDate",Date.from(java.time.Instant.parse("2026-11-17T12:00:00Z"))),
                new Document("consultantId",actor).append("name","fallback").append("payOutDate",0).append("settlementPeriod",new Document("endDate",Date.from(java.time.Instant.parse("2026-11-10T00:00:00Z"))))));
        var result=new com.vedicmeet.appserver.consultant.ConsultantWalletReadService(mongo,java.time.Clock.fixed(java.time.Instant.parse("2026-11-17T12:34:56Z"),java.time.ZoneOffset.UTC)).payoutHistory(new Document("_id",actor));
        assertEquals(List.of("late","early","fallback"),((List<?>)result.get("list")).stream().map(row->((Document)row).get("name")).toList());
        assertEquals(3,payouts.countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    @Test void rechargeInitialNativeKeepsSchemaTypesAndExactBinaryGstRounding() {
        ObjectId actor=new ObjectId();
        seedRechargeInitialNative();
        var crypto=mock(com.vedicmeet.appserver.crypto.CryptoService.class);
        var gateway=mock(com.vedicmeet.appserver.payment.RechargePaymentServiceClient.class);
        when(crypto.encrypt(any())).thenReturn("synthetic-cipher");
        var service=transactional(new com.vedicmeet.appserver.payment.PaymentOrderService(mongo,gateway,crypto,
                new com.fasterxml.jackson.databind.ObjectMapper()),com.vedicmeet.appserver.payment.PaymentOrderService.class);
        assertEquals("synthetic-cipher",service.initiate(Map.of("paidAmount","50.25","coins","50.25"),new Document("_id",actor)));
        Document row=mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).find(new Document("userId",actor)).first();
        assertNotNull(row);assertInstanceOf(String.class,row.get("coins"));assertEquals("50.25",row.get("coins"));
        assertEquals("59.29",row.get("paidAmount"));assertEquals(9.04,((Number)row.get("finalGst")).doubleValue());
        assertEquals(50.25,((Number)row.get("rechargeAmount")).doubleValue());assertEquals("18",row.get("gst"));
        assertFalse(row.containsKey("id"));assertEquals(true,row.get("status"));
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.TRANSACTIONS).countDocuments());verifyNoInteractions(gateway);
    }
    @Test void rechargeInitialNativeEncryptionFailureRollsBackReplacementSnapshot() {
        ObjectId actor=new ObjectId(),old=new ObjectId();seedRechargeInitialNative();
        Document original=new Document("_id",old).append("userId",actor).append("paidAmount","100.00").append("coins","100");
        mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).insertOne(original);
        var crypto=mock(com.vedicmeet.appserver.crypto.CryptoService.class);
        when(crypto.encrypt(any())).thenThrow(new IllegalStateException("SYNTHETIC_ENCRYPTION_FAILURE"));
        var service=transactional(new com.vedicmeet.appserver.payment.PaymentOrderService(mongo,
                mock(com.vedicmeet.appserver.payment.RechargePaymentServiceClient.class),crypto,
                new com.fasterxml.jackson.databind.ObjectMapper()),com.vedicmeet.appserver.payment.PaymentOrderService.class);
        assertThrows(IllegalStateException.class,()->service.initiate(Map.of("paidAmount","50.25"),new Document("_id",actor)));
        assertEquals(1,mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).countDocuments());
        assertEquals(original,mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).find(new Document("_id",old)).first());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void rechargeCreateNativeStoresNumericBsonButEncryptsOriginalProjection() {
        ObjectId actor=new ObjectId(),initialId=new ObjectId();
        mongo.createCollection(Collections.SAVE_INITIAL_PAYMENTS);
        mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).insertOne(new Document("_id",initialId).append("userId",actor)
                .append("paidAmount","118.49").append("coins","138.49").append("gst","18").append("sgst","9").append("igst","18"));
        var crypto=mock(com.vedicmeet.appserver.crypto.CryptoService.class);
        var gateway=mock(com.vedicmeet.appserver.payment.RechargePaymentServiceClient.class);
        when(crypto.encrypt(any())).thenReturn("synthetic-cipher");
        when(gateway.createOrder("118.49","INR",actor.toHexString())).thenReturn(Map.of("id","order_NATIVE_TEST",
                "amount",11849,"currency","INR","created_at",1794916800L));
        var service=new com.vedicmeet.appserver.payment.PaymentOrderService(mongo,gateway,crypto,new com.fasterxml.jackson.databind.ObjectMapper());
        Map<String,Object> request=new java.util.LinkedHashMap<>(Map.of("orderInitiateId",initialId.toHexString(),"paidAmount","118.49",
                "coins","138.49","gst","18","sgst","9","igst","18","currency","INR","baseAmount","100.42"));
        assertEquals("synthetic-cipher",service.create(request,new Document("_id",actor)));
        Document row=mongo.getCollection(Collections.TRANSACTIONS).find(new Document("orderId","order_NATIVE_TEST")).first();
        assertNotNull(row);for(String field:List.of("paidAmount","coins","baseAmount"))assertInstanceOf(Number.class,row.get(field));
        assertEquals(118.49,((Number)row.get("paidAmount")).doubleValue());assertEquals(138.49,((Number)row.get("coins")).doubleValue());
        assertEquals(new Date(1794916800L),row.get("orderCreatedDate"));assertEquals(0,row.get("metaEventRetryCount"));
        assertEquals(false,row.get("metaEventFired"));assertEquals(false,row.get("eventQueuedFired"));
        var encrypted=org.mockito.ArgumentCaptor.forClass(Object.class);verify(crypto).encrypt(encrypted.capture());
        var response=(Document)encrypted.getValue();assertEquals("118.49",response.get("paidAmount"));assertEquals("138.49",response.get("coins"));
        assertEquals(1794916800L,response.get("orderCreatedDate"));assertFalse(response.containsKey("_id"));
        assertEquals(0,mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS).countDocuments());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    private void seedRechargeInitialNative() {
        mongo.createCollection(Collections.SAVE_INITIAL_PAYMENTS);
        mongo.getCollection(Collections.MASTERS).insertOne(new Document("payment",new Document("commission",30).append("GST",18).append("SGST",9).append("IGST",18)));
        mongo.getCollection(Collections.SEED_MASTERS).insertOne(new Document("for","userMasterSettings").append("data",new Document("isGstInclusive",false)));
    }

    @Test
    void liveKitRecordingPersistsSourceMetadataAndPercentEncodingWithoutWalletOrCallStateChanges() {
        var id=new ObjectId();var actor=new Document("_id",new ObjectId());
        var row=new Document("_id",id).append("consultant_id",actor.getObjectId("_id").toHexString())
                .append("status","pending").append("session_info",new Document("duration",7));
        mongo.getCollection(Collections.WAITLISTS).insertOne(row);
        var provider=mock(com.vedicmeet.appserver.media.LiveKitProvider.class);
        var file=livekit.LivekitEgress.EncodedFileOutput.newBuilder().setFilepath("recordings/request.ogg")
                .setS3(livekit.LivekitEgress.S3Upload.newBuilder().setAccessKey("synthetic-private-access")
                        .setSecret("synthetic-private-secret").setSessionToken("synthetic-private-token")
                        .setBucket("test-bucket").setRegion("ap-south-1")).build();
        var raw=livekit.LivekitEgress.EgressInfo.newBuilder().setEgressId("EG_TEST").setRoomName("room-test")
                .setRoomComposite(livekit.LivekitEgress.RoomCompositeEgressRequest.newBuilder().addFileOutputs(file))
                .addFileResults(livekit.LivekitEgress.FileInfo.newBuilder().setLocation("s3://test-bucket/recordings/file%20name.ogg")
                        .setDuration(9007199254740993L).setSize(9007199254740994L)).build();
        var safe=com.vedicmeet.appserver.media.LiveKitEgressProjection.document(raw);
        when(provider.activeRecordings("room-test")).thenReturn(List.of());
        when(provider.startRecording("room-test",id.toHexString(),false)).thenReturn(safe);
        var service=new com.vedicmeet.appserver.consultant.ConsultantRecordingService(mongo,provider,
                new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1"));
        long before=System.currentTimeMillis();
        var response=service.startRoute(actor,Map.of("roomName","room-test","waitlistId",id.toHexString()));
        long after=System.currentTimeMillis();assertEquals(200,response.status());assertEquals(true,response.body().get("success"));
        var written=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",id)).first();assertNotNull(written);
        String url="https://test-bucket.s3.ap-south-1.amazonaws.com/recordings/file%2520name.ogg";
        assertEquals("EG_TEST",written.getString("egressId"));assertEquals("active",written.getString("egressStatus"));
        assertEquals(url,written.getString("recordingUrl"));assertEquals(List.of(url),written.getList("recordingUrls",String.class));
        var recording=written.getList("recordings",Document.class);assertEquals(1,recording.size());
        assertTrue(recording.get(0).getDate("startedAt").getTime()>=before&&recording.get(0).getDate("startedAt").getTime()<=after);
        assertEquals("pending",written.getString("status"));assertEquals(new Document("duration",7),written.get("session_info"));
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        var publicS3=safe.get("roomComposite",Document.class).getList("fileOutputs",Document.class).get(0).get("s3",Document.class);
        assertFalse(publicS3.containsKey("accessKey"));assertFalse(publicS3.containsKey("secret"));assertFalse(publicS3.containsKey("sessionToken"));
        assertEquals("9007199254740993",safe.getList("fileResults",Document.class).get(0).get("duration"));
    }

    @Test
    void liveKitAlreadyCompletedStopRetainsUrlAndRepeatedStopDoesNotDuplicateRecordingMetadata() {
        var id=new ObjectId();var actor=new Document("_id",new ObjectId());String url="https://recordings.test.invalid/final.ogg";
        var row=new Document("_id",id).append("status","progressing").append("egressId","EG_TEST")
                .append("egressStatus","active").append("recordingUrl",url).append("recordingUrls",List.of(url))
                .append("recordings",List.of(new Document("egressId","EG_TEST").append("url",url)));
        mongo.getCollection(Collections.WAITLISTS).insertOne(row);
        var provider=mock(com.vedicmeet.appserver.media.LiveKitProvider.class);
        when(provider.stopRecording("EG_TEST")).thenReturn(new Document("egressId","EG_TEST").append("status","EGRESS_COMPLETE"));
        var service=new com.vedicmeet.appserver.consultant.ConsultantRecordingService(mongo,provider,
                new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1"));
        var input=Map.<String,Object>of("waitlistId",id.toHexString(),"egressId","EG_TEST");
        var response=service.stopRoute(actor,input);assertEquals(200,response.status());assertEquals(true,response.body().get("success"));
        var once=mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",id)).first();assertNotNull(once);
        assertFalse(once.containsKey("egressId"));assertEquals("ending",once.getString("egressStatus"));
        assertEquals("progressing",once.getString("status"));assertEquals(url,once.getString("recordingUrl"));
        assertEquals(List.of(url),once.getList("recordingUrls",String.class));assertEquals(1,once.getList("recordings",Document.class).size());
        var repeat=service.stopRoute(actor,input);assertEquals("Recording already stopped",repeat.body().get("message"));
        assertEquals(once,mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",id)).first());
        verify(provider,times(1)).stopRecording("EG_TEST");verify(provider,never()).activeRecordings(anyString());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test
    void offerFacetSeparatesStringFailureIdsPrivatePhoneCountsAndLatestDeviceCounts() {
        var actor=offerActorNative(301);String id=actor.getObjectId("_id").toHexString();
        var now=java.time.Instant.parse("2026-11-18T06:30:00Z");var rows=new ArrayList<Document>();
        rows.add(offerWaitlistNative(id,"completed","private_call","9000000001","synthetic-last-uuid",now.minusSeconds(3600)));
        rows.add(offerWaitlistNative(id,"completed","session","9000000001","synthetic-last-uuid",now.minusSeconds(10*86400)));
        rows.add(offerWaitlistNative(id,"completed","private_call","9000000001","synthetic-old-uuid",now.minusSeconds(40*86400)));
        rows.add(offerWaitlistNative("other","completed","private_call","9000000002","synthetic-last-uuid",now.minusSeconds(3600)));
        rows.add(offerWaitlistNative(id,"completed","private_call","9000000001","synthetic-last-uuid",now.plusSeconds(3600)));
        for(String state:List.of("missed","cancelled","waiting","canceled"))rows.add(offerWaitlistNative(id,state,"private_call","9000000001","synthetic-last-uuid",now.minusSeconds(3600)));
        rows.add(offerWaitlistNative(actor.get("_id"),"missed","private_call","9000000001","synthetic-last-uuid",now.minusSeconds(3600)));
        rows.add(offerWaitlistNative("other","missed","private_call","9000000001","synthetic-last-uuid",now.minusSeconds(3600)));
        rows.add(offerWaitlistNative(id,"waiting","private_call","9000000001","synthetic-last-uuid",now.minusSeconds(25*3600)));
        mongo.getCollection(Collections.WAITLISTS).insertMany(rows);
        var service=new com.vedicmeet.appserver.offer.UserSegmentService(mongo,java.time.Clock.fixed(now,java.time.ZoneOffset.UTC));
        var stats=service.getWaitlistConsultationStats(actor,Date.from(now));
        var expected=new Document("consultationCount",3).append("consultationCountByDevice",3).append("totalConsultations",4)
                .append("todayConsultations",2).append("last7dConsultations",2).append("last14dConsultations",3)
                .append("last21dConsultations",3).append("last30dConsultations",3).append("failedIn24h",3);
        assertEquals(expected,stats);assertEquals(rows.size(),mongo.getCollection(Collections.WAITLISTS).countDocuments());
    }

    @Test
    void offerSegmentsReadRealTopupAndStringFailureRowsWithoutMutatingWalletOrWaitlists() {
        var actor=offerActorNative(301);String id=actor.getObjectId("_id").toHexString();var now=java.time.Instant.parse("2026-11-18T06:30:00Z");
        mongo.getCollection(Collections.WALLET_TRANSACTIONS).insertOne(new Document("userId",actor.get("_id")).append("transactionFor","topup")
                .append("userType","user").append("transactionType",0).append("coins",101).append("createdAt",Date.from(now)));
        mongo.getCollection(Collections.WAITLISTS).insertMany(List.of(offerWaitlistNative(id,"missed","private_call","9000000001","synthetic-last-uuid",now),
                offerWaitlistNative(id,"waiting","private_call","9000000001","synthetic-last-uuid",now)));
        var service=new com.vedicmeet.appserver.offer.UserSegmentService(mongo,java.time.Clock.fixed(now,java.time.ZoneOffset.UTC));
        assertEquals(List.of("RECHARGE_NO_CONSULT_SAME_DAY","RECHARGE_NEVER_CONSULTED","RECHARGE_100RS_NO_CONSULT_SAME_DAY","WALLET_200_PLUS","MULTIPLE_FAILED_24H"),service.getUserSegments(id));
        assertEquals(actor,mongo.getCollection(Collections.USERS).find(new Document("_id",actor.get("_id"))).first());
        assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(2,mongo.getCollection(Collections.WAITLISTS).countDocuments());
        assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments(new Document("status","missed")));
        assertEquals(1,mongo.getCollection(Collections.WAITLISTS).countDocuments(new Document("status","waiting")));
    }

    @Test
    void eligibleOfferMongoJoinsUseFailureSegmentAndActualSourceDailyWindowParsing() {
        var actor=offerActorNative(301);String id=actor.getObjectId("_id").toHexString();var now=java.time.Instant.parse("2026-11-18T06:30:00Z");
        mongo.getCollection(Collections.WAITLISTS).insertMany(List.of(offerWaitlistNative(id,"missed","private_call","9000000001","synthetic-last-uuid",now),
                offerWaitlistNative(id,"waiting","private_call","9000000001","synthetic-last-uuid",now)));
        var ruleId=new ObjectId();var variantId=new ObjectId();
        mongo.getCollection(Collections.OFFER_RULES).insertOne(new Document("_id",ruleId).append("name","failed-retry").append("isActive",true)
                .append("validity",new Document("startAt",Date.from(now.minusSeconds(86400))).append("endAt",Date.from(now.plusSeconds(86400))))
                .append("trigger",new Document("min",0).append("max",100)).append("variants",List.of(variantId))
                .append("userSegments",List.of("MULTIPLE_FAILED_24H")).append("targetUsers",List.of()).append("display",new Document("priority",1))
                .append("timeWindow",new Document("enabled",true).append("start","10.0:00").append("end","14:00")));
        mongo.getCollection(Collections.OFFER_VARIANTS).insertOne(new Document("_id",variantId).append("isActive",true).append("type","PER_MINUTE").append("price",5));
        var noon=java.time.Clock.fixed(now,java.time.ZoneOffset.UTC);var segments=new com.vedicmeet.appserver.offer.UserSegmentService(mongo,noon);
        var out=new com.vedicmeet.appserver.offer.OfferEngineService(mongo,segments,noon).getEligibleOffers(id);
        assertEquals(1,out.size());assertEquals(ruleId,out.get(0).get("_id"));
        var night=java.time.Clock.fixed(java.time.Instant.parse("2026-11-18T15:30:00Z"),java.time.ZoneOffset.UTC);
        assertTrue(new com.vedicmeet.appserver.offer.OfferEngineService(mongo,new com.vedicmeet.appserver.offer.UserSegmentService(mongo,night),night).getEligibleOffers(id).isEmpty());
        assertEquals(301,mongo.getCollection(Collections.USERS).find(new Document("_id",actor.get("_id"))).first().get("wallet"));
        assertEquals(0,mongo.getCollection(Collections.USER_OFFER_STATES).countDocuments());
    }

    @Test
    void activeManualCouponNativeAggregationIncludesFixedPricingModesAndDefaults() throws Exception {
        var actor=offerActorNative(302);var couponId=new ObjectId();var now=java.time.Instant.parse("2026-11-18T06:30:00Z");
        mongo.getCollection(Collections.V2_COUPONS).insertOne(new Document("_id",couponId).append("isActive",true)
                .append("code","SYNTHETIC").append("type","GENERAL").append("appliesOn","CONSULTATION").append("discountPercent",20)
                .append("pricingType","FIXED").append("fixedPrice",3).append("applicableModes",List.of("CHAT")).append("duration",60));
        var state=new Document("_id",new ObjectId()).append("userId",actor.get("_id")).append("couponId",couponId)
                .append("couponCode","SYNTHETIC").append("isActive",true).append("isExhausted",false).append("timesUsed",0);
        mongo.getCollection(Collections.USER_COUPON_STATES).insertOne(state);
        var service=transactional(new com.vedicmeet.appserver.offer.OfferConsumeService(mongo,mock(com.vedicmeet.appserver.offer.OfferLockService.class),
                mock(com.vedicmeet.appserver.offer.UserSegmentService.class),mock(com.vedicmeet.appserver.admin.AdminCouponsV2Service.class),java.time.Clock.fixed(now,java.time.ZoneOffset.UTC)),com.vedicmeet.appserver.offer.OfferConsumeService.class);
        // Execute the already captured actual Node aggregate on the same native database, not a reimplemented oracle.
        // v2-coupon.model.js requires validFrom/validTo and supplies usageLimit:null; raw inserts bypass Mongoose.
        var sourcePipeline=new ArrayList<Document>();
        try(var stream=getClass().getResourceAsStream("/active-offer-node-735a12d.json")){
            assertNotNull(stream);var fixture=new com.fasterxml.jackson.databind.ObjectMapper().readTree(stream);
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixture.path("sourceCommit").asText());
            for(var sample:fixture.path("cases"))if("active-coupon".equals(sample.path("name").asText())){
                for(var query:sample.path("queries"))if("user_coupon_states".equals(query.path("collection").asText())){
                    for(var stage:query.path("pipeline"))sourcePipeline.add(Document.parse(stage.toString()
                            .replace(fixture.path("actor").asText(),actor.getObjectId("_id").toHexString())));
                }
            }
        }
        assertEquals(7,sourcePipeline.size());
        assertNull(mongo.getCollection(Collections.USER_COUPON_STATES).aggregate(sourcePipeline).first(),"Node also rejects this incomplete raw fixture");
        assertNull(service.getActiveOffer(actor.getObjectId("_id").toHexString()));
        mongo.getCollection(Collections.V2_COUPONS).updateOne(new Document("_id",couponId),new Document("$set",
                new Document("validFrom",Date.from(now.minusSeconds(60))).append("validTo",Date.from(now.plusSeconds(60))).append("usageLimit",null)));
        var result=(Map<?,?>)service.getActiveOffer(actor.getObjectId("_id").toHexString());var offer=(Document)result.get("offer");
        assertEquals(mongo.getCollection(Collections.USER_COUPON_STATES).aggregate(sourcePipeline).first(),result);
        assertEquals("COUPON",result.get("type"));assertEquals("FIXED",offer.get("pricingType"));assertEquals(3,offer.get("fixedPrice"));
        assertEquals(List.of("CHAT"),offer.get("applicableModes"));assertEquals(60,offer.get("duration"));assertNull(offer.get("consultantId"));
        mongo.getCollection(Collections.V2_COUPONS).updateOne(new Document("_id",couponId),new Document("$unset",new Document("pricingType","").append("applicableModes","")));
        var defaulted=(Document)((Map<?,?>)service.getActiveOffer(actor.getObjectId("_id").toHexString())).get("offer");
        assertEquals("PER_MINUTE",defaulted.get("pricingType"));assertEquals(List.of(),defaulted.get("applicableModes"));
        assertEquals(mongo.getCollection(Collections.USER_COUPON_STATES).aggregate(sourcePipeline).first(),service.getActiveOffer(actor.getObjectId("_id").toHexString()));
        for(var bounds:List.of(
                new Document("validFrom",Date.from(now)).append("validTo",Date.from(now)).append("usageLimit",null),
                new Document("validFrom",Date.from(now.minusSeconds(60))).append("validTo",Date.from(now.minusSeconds(1))).append("usageLimit",null),
                new Document("validFrom",Date.from(now.plusSeconds(1))).append("validTo",Date.from(now.plusSeconds(60))).append("usageLimit",null),
                new Document("validFrom",Date.from(now.minusSeconds(60))).append("validTo",Date.from(now.plusSeconds(60))).append("usageLimit",0),
                new Document("validFrom",Date.from(now.minusSeconds(60))).append("validTo",Date.from(now.plusSeconds(60))).append("usageLimit",1))){
            mongo.getCollection(Collections.V2_COUPONS).updateOne(new Document("_id",couponId),new Document("$set",bounds));
            var source=mongo.getCollection(Collections.USER_COUPON_STATES).aggregate(sourcePipeline).first();
            boolean valid=Date.from(now).compareTo(bounds.getDate("validFrom"))>=0&&Date.from(now).compareTo(bounds.getDate("validTo"))<=0
                    &&!Integer.valueOf(0).equals(bounds.get("usageLimit"));
            assertEquals(valid,source!=null,"Expected validity boundary from Node business rules: "+bounds);
            assertEquals(source,service.getActiveOffer(actor.getObjectId("_id").toHexString()));
        }
        assertEquals(state,mongo.getCollection(Collections.USER_COUPON_STATES).find(new Document("_id",state.get("_id"))).first());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    @Test
    void activeSystemNativeAggregationReturnsAllActiveRuleVariantsNotOnlyStateVariant() {
        var actor=offerActorNative(303);var rule=new ObjectId();var first=new ObjectId();var second=new ObjectId();var inactive=new ObjectId();
        var now=java.time.Instant.parse("2026-11-18T06:30:00Z");
        mongo.getCollection(Collections.OFFER_VARIANTS).insertMany(List.of(new Document("_id",first).append("isActive",true).append("price",5),
                new Document("_id",second).append("isActive",true).append("price",7),new Document("_id",inactive).append("isActive",false).append("price",1)));
        mongo.getCollection(Collections.OFFER_RULES).insertOne(new Document("_id",rule).append("isActive",true).append("description","full-rule")
                .append("variants",List.of(first,second,inactive)).append("trigger",new Document("min",0).append("max",5))
                .append("frequency",new Document("maxUseCount",3)));
        var state=new Document("_id",new ObjectId()).append("userId",actor.get("_id")).append("offerRuleId",rule).append("variantId",first)
                .append("isActive",true).append("isExhausted",false).append("timesUsed",0);
        mongo.getCollection(Collections.USER_OFFER_STATES).insertOne(state);
        var service=transactional(new com.vedicmeet.appserver.offer.OfferConsumeService(mongo,mock(com.vedicmeet.appserver.offer.OfferLockService.class),
                mock(com.vedicmeet.appserver.offer.UserSegmentService.class),mock(com.vedicmeet.appserver.admin.AdminCouponsV2Service.class),java.time.Clock.fixed(now,java.time.ZoneOffset.UTC)),com.vedicmeet.appserver.offer.OfferConsumeService.class);
        var result=(Map<?,?>)service.getActiveOffer(actor.getObjectId("_id").toHexString());var selected=(Document)result.get("offer");
        assertEquals("ACTIVE",result.get("type"));assertEquals("full-rule",selected.get("description"));
        assertEquals(Set.of(first,second),selected.getList("variants",Document.class).stream().map(v->v.getObjectId("_id")).collect(java.util.stream.Collectors.toSet()));
        assertEquals(state,mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("_id",state.get("_id"))).first());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }

    private Document offerActorNative(int wallet) {
        var user=new Document("_id",new ObjectId()).append("details",new Document("phone","9000000001")).append("wallet",wallet)
                .append("createdAt",Date.from(java.time.Instant.parse("2026-01-01T00:00:00Z")))
                .append("device",new Document("uuid",List.of("synthetic-old-uuid","synthetic-last-uuid")));
        mongo.getCollection(Collections.USERS).insertOne(user);return user;
    }
    private Document offerWaitlistNative(Object user,String status,String usedFor,String phone,String device,java.time.Instant created) {
        return new Document("_id",new ObjectId()).append("user_id",user).append("status",status).append("used_for",usedFor)
                .append("request_form",new Document("phoneNumber",phone)).append("deviceUsedToken",device).append("createdAt",Date.from(created));
    }

    @Test
    void discountRemovalNativeCancelsSelectedOfferAndAllCouponsWithoutChangingUsage() {
        var user=new ObjectId();var other=new ObjectId();var rule=new ObjectId();var unrelated=new ObjectId();
        var selected=new Document("_id",new ObjectId()).append("userId",user).append("offerRuleId",rule).append("isActive",true).append("timesUsed",2).append("isExhausted",false);
        var retained=new Document("_id",new ObjectId()).append("userId",user).append("offerRuleId",unrelated).append("isActive",true).append("timesUsed",3);
        mongo.getCollection(Collections.USER_OFFER_STATES).insertMany(List.of(selected,retained));
        var coupon=new Document("_id",new ObjectId()).append("userId",user).append("isActive",true).append("timesUsed",4).append("isExhausted",true);
        var otherCoupon=new Document("_id",new ObjectId()).append("userId",other).append("isActive",true).append("timesUsed",5);
        mongo.getCollection(Collections.USER_COUPON_STATES).insertMany(List.of(coupon,otherCoupon));
        var store=transactional(new com.vedicmeet.appserver.offer.OfferCancellationStore(mongo),com.vedicmeet.appserver.offer.OfferCancellationStore.class);
        assertTrue(store.cancel(user.toHexString(),rule.toHexString(),null));assertFalse(store.cancel(user.toHexString(),rule.toHexString(),null));
        var updated=mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("_id",selected.get("_id"))).first();
        assertEquals(false,updated.get("isActive"));assertEquals(2,updated.get("timesUsed"));assertEquals(false,updated.get("isExhausted"));
        assertEquals(retained,mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("_id",retained.get("_id"))).first());
        var changedCoupon=mongo.getCollection(Collections.USER_COUPON_STATES).find(new Document("_id",coupon.get("_id"))).first();
        assertEquals(false,changedCoupon.get("isActive"));assertEquals(4,changedCoupon.get("timesUsed"));assertEquals(true,changedCoupon.get("isExhausted"));
        assertEquals(otherCoupon,mongo.getCollection(Collections.USER_COUPON_STATES).find(new Document("_id",otherCoupon.get("_id"))).first());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test
    void discountRemovalNativeSecondWriteFailureRollsBackFirstCollection() {
        var user=new ObjectId();var original=new Document("_id",new ObjectId()).append("userId",user).append("isActive",true).append("timesUsed",2);
        mongo.getCollection(Collections.USER_OFFER_STATES).insertOne(original);
        var isolated=spy(mongo);com.mongodb.client.MongoCollection<Document> failing=mock(com.mongodb.client.MongoCollection.class);
        doReturn(failing).when(isolated).getCollection(Collections.USER_COUPON_STATES);
        when(failing.updateMany(any(org.bson.conversions.Bson.class),any(org.bson.conversions.Bson.class))).thenThrow(new IllegalStateException("synthetic-second-write"));
        var store=transactional(new com.vedicmeet.appserver.offer.OfferCancellationStore(isolated),com.vedicmeet.appserver.offer.OfferCancellationStore.class);
        assertThrows(IllegalStateException.class,()->store.cancel(user.toHexString(),null,null));
        assertEquals(original,mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("_id",original.get("_id"))).first());
    }
    @Test
    void waitlistCancellationNativePreservesEarlierOfferAndCouponUsage() {
        var user=new ObjectId();var rule=new ObjectId();var variant=new ObjectId();var room=new ObjectId();
        var offer=new Document("_id",new ObjectId()).append("userId",user).append("offerRuleId",rule).append("variantId",variant).append("timesUsed",2).append("isExhausted",true).append("isActive",false);
        var coupon=new Document("_id",new ObjectId()).append("userId",user).append("timesUsed",3).append("isActive",false).append("isExhausted",true);
        mongo.getCollection(Collections.USER_OFFER_STATES).insertOne(offer);mongo.getCollection(Collections.USER_COUPON_STATES).insertOne(coupon);
        mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id",room).append("user_id",user.toHexString()).append("consultant_id",new ObjectId().toHexString())
                .append("status","waiting").append("used_for","private_call").append("coupon",new Document("offerId",rule).append("variantId",variant)));
        var store=discountCancellationNative(new CallIntegrationOutboxService(mongo));
        assertNotNull(store.cancelWaitlist(room.toHexString(),user.toHexString(),"left"));assertNull(store.cancelWaitlist(room.toHexString(),user.toHexString(),"duplicate"));
        assertEquals(offer,mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("_id",offer.get("_id"))).first());
        assertEquals(coupon,mongo.getCollection(Collections.USER_COUPON_STATES).find(new Document("_id",coupon.get("_id"))).first());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(2,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    @Test
    void scheduledCancellationNativeConcurrentClaimsCanIssueOnlyOneRefund() throws Exception {
        var user=new ObjectId();var room=new ObjectId();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",user).append("wallet",50));
        mongo.getCollection(Collections.WAITLISTS).insertOne(discountScheduledNative(room,user));
        var store=discountCancellationNative(new CallIntegrationOutboxService(mongo));var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        Callable<Object> task=()->{ready.countDown();go.await(10,TimeUnit.SECONDS);try{return store.cancelWaitlist(room.toHexString(),user.toHexString(),"left");}catch(RuntimeException failure){return failure;}};
        try{var one=pool.submit(task);var two=pool.submit(task);assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();var results=java.util.Arrays.asList(one.get(20,TimeUnit.SECONDS),two.get(20,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(Document.class::isInstance).count());
            for(var result:results)if(result instanceof RuntimeException failure)assertTrue(knownDiscountAbortNative(failure),"Only a known aborted write conflict is an admissible loser");
        }finally{pool.shutdownNow();}
        assertEquals(70.0,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",user)).first().get("wallet")).doubleValue());
        assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments(new Document("meta.sessionId",room.toHexString())));
        assertNull(store.cancelWaitlist(room.toHexString(),user.toHexString(),"retry"));
    }
    @Test
    void scheduledCancellationNativeOutboxFailureRollsBackWalletLedgerAndStatus() {
        var user=new ObjectId();var room=new ObjectId();var original=discountScheduledNative(room,user);
        mongo.getCollection(Collections.USERS).insertOne(new Document("_id",user).append("wallet",50));mongo.getCollection(Collections.WAITLISTS).insertOne(original);
        var failing=new CallIntegrationOutboxService(mongo){@Override public void enqueue(String id,String type,Document payload){throw new IllegalStateException("synthetic-outbox-failure");}};
        var store=discountCancellationNative(failing);assertThrows(IllegalStateException.class,()->store.cancelWaitlist(room.toHexString(),user.toHexString(),"left"));
        assertEquals(50.0,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",user)).first().get("wallet")).doubleValue());
        assertEquals(original,mongo.getCollection(Collections.WAITLISTS).find(new Document("_id",room)).first());
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }
    private com.vedicmeet.appserver.realtime.MongoAppSocketSessionStore discountCancellationNative(CallIntegrationOutboxService outbox){
        return transactional(new com.vedicmeet.appserver.realtime.MongoAppSocketSessionStore(mongo,mock(com.vedicmeet.appserver.discovery.TimerReadService.class),
                new com.vedicmeet.appserver.config.AppConstants("test-bucket","ap-south-1"),outbox),com.vedicmeet.appserver.realtime.MongoAppSocketSessionStore.class);
    }
    private Document discountScheduledNative(ObjectId room,ObjectId user){
        return new Document("_id",room).append("user_id",user.toHexString()).append("consultant_id",new ObjectId().toHexString()).append("status","waiting").append("used_for","session")
                .append("session_info",new Document("price",4).append("sessionMeta",new Document("sessionTimeInMinutes",5)));
    }
    private boolean knownDiscountAbortNative(Throwable failure){
        for(Throwable current=failure;current!=null;current=current.getCause())if(current instanceof com.mongodb.MongoException mongoFailure
                &&!mongoFailure.hasErrorLabel("UnknownTransactionCommitResult")&&(mongoFailure.hasErrorLabel("TransientTransactionError")||mongoFailure.getCode()==112))return true;
        return false;
    }

    @Test void consumeNativeFreshLimitedMatchesPinnedNode(){consumeNativeSourceCase("fresh-limited");}
    @Test void consumeNativeFreshUnlimitedMatchesPinnedNode(){consumeNativeSourceCase("fresh-unlimited");}
    @Test void consumeNativeExistingLimitedMatchesPinnedNode(){consumeNativeSourceCase("existing-limited");}
    @Test void consumeNativeLimitedVariantChangePreservesExhaustion(){consumeNativeSourceCase("switch-limited-exhausted");}
    @Test void consumeNativeUnlimitedVariantChangeClearsOnlyExhaustion(){consumeNativeSourceCase("switch-unlimited-exhausted");}
    @Test void consumeNativeMissingFieldsKeepStorageAndResponseDefaultsDistinct(){consumeNativeSourceCase("switch-limited-missing");}
    @Test void consumeNativeFirstRechargeExhaustsStorageWithoutRewritingResponse(){consumeNativeSourceCase("first-recharged");}
    @Test void consumeNativeOtherUsersRechargeMarkerCannotExhaustActor(){consumeNativeSourceCase("first-unextended");}
    @Test void consumeNativeRechargeRuleDoesNotRunAfterTwoConsultations(){consumeNativeSourceCase("later-recharged");}
    @Test void consumeNativeExhaustedCurrentVariantRetainsSource410(){consumeNativeSourceCase("exhausted-current");}

    @SuppressWarnings("unchecked") private void consumeNativeSourceCase(String name){
        try(var stream=getClass().getResourceAsStream("/offer-consume-node-735a12d.json")){
            assertNotNull(stream);var root=new com.fasterxml.jackson.databind.ObjectMapper().readTree(stream);
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",root.path("sourceCommit").asText());
            com.fasterxml.jackson.databind.JsonNode selected=null;for(var c:root.path("cases"))if(name.equals(c.path("name").asText()))selected=c;
            assertNotNull(selected);var input=selected;String actor=root.path("actor").asText();
            var sourceOffers=mongo.getCollection("native_source_user_offer_states");var sourceCoupons=mongo.getCollection("native_source_user_coupon_states");
            for(String kind:List.of("Offers","Coupons"))for(var row:input.path("initial"+kind)){
                var doc=Document.parse(row.toString());mongo.getCollection("Offers".equals(kind)?Collections.USER_OFFER_STATES:Collections.USER_COUPON_STATES).insertOne(Document.parse(doc.toJson()));
                ("Offers".equals(kind)?sourceOffers:sourceCoupons).insertOne(doc);
            }
            mongo.getCollection(Collections.USERS).insertOne(new Document("_id",new ObjectId(actor)).append("wallet",301).append("details",new Document("phone","9000000001")));
            mongo.getCollection(Collections.OFFER_RULES).insertOne(Document.parse(input.path("rule").toString()));
            for(int i=0;i<input.path("count").asInt();i++)mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id",new ObjectId())
                    .append("user_id",actor).append("status","completed").append("used_for","private_call").append("request_form",new Document("phoneNumber","9000000001"))
                    .append("logs",input.path("extended").asBoolean()&&i==0?List.of(new Document("callStatus","added_to_wallet")):List.of()));
            if("first-unextended".equals(name))mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id",new ObjectId()).append("user_id",new ObjectId().toHexString())
                    .append("status","completed").append("used_for","private_call").append("request_form",new Document("phoneNumber","9000000002"))
                    .append("logs",List.of(new Document("callStatus","added_to_wallet"))));
            // Replay actual Mongoose-compiled source writes on native Mongo, not the oracle's memory implementation.
            for(var q:input.path("queries"))if(q.path("compiled").asBoolean()){
                String collection=q.path("collection").asText();assertTrue(List.of("user_offer_states","user_coupon_states").contains(collection));
                var target="user_offer_states".equals(collection)?sourceOffers:sourceCoupons;String op=q.path("op").asText();
                var filter=Document.parse(q.path("filter").toString());
                if("findOne".equals(op)){target.find(filter).first();continue;}
                var update=Document.parse(q.path("update").toString());
                switch(op){case "updateMany"->target.updateMany(filter,update);case "updateOne"->target.updateOne(filter,update);
                    case "findOneAndUpdate"->target.findOneAndUpdate(filter,update,new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER).upsert(q.path("options").path("upsert").asBoolean()));
                    default->throw new AssertionError("Unreviewed reference operation");}
            }
            var sourceRows=sourceOffers.find().into(new ArrayList<>());var expectedRows=new ArrayList<Document>();for(var row:input.path("finalOffers"))expectedRows.add(Document.parse(row.toString()));
            assertEquals(expectedRows.stream().map(this::consumeNativeNormal).toList(),sourceRows.stream().map(this::consumeNativeNormal).toList(),"Synthetic source transport must agree with native source replay");
            var error=new java.util.concurrent.atomic.AtomicReference<Integer>();var tracedMongo=spy(mongo);
            doAnswer(c->discountTransactionCollectionNative(Collections.USER_OFFER_STATES,error,null))
                    .when(tracedMongo).getCollection(Collections.USER_OFFER_STATES);
            var locks=mock(com.vedicmeet.appserver.offer.OfferLockService.class);when(locks.acquireLock(anyString(),eq(10L))).thenReturn("SYNTHETIC-LOCK");
            var service=transactional(new com.vedicmeet.appserver.offer.OfferConsumeService(tracedMongo,locks,mock(com.vedicmeet.appserver.offer.UserSegmentService.class),mock(com.vedicmeet.appserver.admin.AdminCouponsV2Service.class)),com.vedicmeet.appserver.offer.OfferConsumeService.class);
            var result=service.consumeOffer(actor,root.path("rule").asText(),root.path("variant").asText());
            assertEquals(consumeNativeNormal(Document.parse(input.path("expected").toString())),consumeNativeNormal(result),"Native Mongo error code: "+error.get());
            assertEquals(sourceRows.stream().map(this::consumeNativeNormal).toList(),mongo.getCollection(Collections.USER_OFFER_STATES).find().into(new ArrayList<>()).stream().map(this::consumeNativeNormal).toList());
            assertEquals(sourceCoupons.find().into(new ArrayList<>()).stream().map(this::consumeNativeNormal).toList(),mongo.getCollection(Collections.USER_COUPON_STATES).find().into(new ArrayList<>()).stream().map(this::consumeNativeNormal).toList());
            assertEquals(301,mongo.getCollection(Collections.USERS).find().first().get("wallet"));assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
            verify(locks).releaseLock("user:"+actor,"SYNTHETIC-LOCK");verify(locks).releaseLock(actor+":"+root.path("rule").asText(),"SYNTHETIC-LOCK");
        }catch(java.io.IOException failure){throw new IllegalStateException(failure);}
    }
    private Object consumeNativeNormal(Object value){
        if(value instanceof Date)return "<bson-date>";
        if(value instanceof Map<?,?> map){var out=new java.util.LinkedHashMap<String,Object>();map.forEach((key,v)->{if(!"_id".equals(key))out.put(String.valueOf(key),consumeNativeNormal(v));});return out;}
        if(value instanceof List<?> list)return list.stream().map(this::consumeNativeNormal).toList();return value;
    }

    @Test void discountConsumeActivationFailureRollsBackPreviousCoupon(){
        var actor=seedDiscountCoordinationNative();var old=new Document("_id",new ObjectId()).append("userId",actor)
                .append("couponCode","PREVIOUS").append("isActive",true).append("timesUsed",2);
        mongo.getCollection(Collections.USER_COUPON_STATES).insertOne(old);
        factory.getMongoDatabase().createCollection(Collections.USER_OFFER_STATES,new CreateCollectionOptions()
                .validationOptions(new ValidationOptions().validator(new Document("isActive",new Document("$ne",true)))));
        var result=discountCoordinationServiceNative(mongo).consumeOffer(actor.toHexString(),DISCOUNT_COORD_RULE.toHexString(),DISCOUNT_COORD_VARIANT.toHexString());
        assertEquals(500,result.get("code"));assertEquals(old,mongo.getCollection(Collections.USER_COUPON_STATES).find().first());
        assertEquals(0,mongo.getCollection(Collections.USER_OFFER_STATES).countDocuments());assertDiscountCoordinationMoneyUntouchedNative(actor);
    }
    @Test void discountManualActivationFailureRollsBackPreviousOffer(){
        var actor=seedDiscountCoordinationNative();var old=new Document("_id",new ObjectId()).append("userId",actor)
                .append("offerRuleId",DISCOUNT_COORD_RULE).append("isActive",true).append("timesUsed",2);
        mongo.getCollection(Collections.USER_OFFER_STATES).insertOne(old);
        factory.getMongoDatabase().createCollection(Collections.USER_COUPON_STATES,new CreateCollectionOptions()
                .validationOptions(new ValidationOptions().validator(new Document("isActive",new Document("$ne",true)))));
        assertThrows(RuntimeException.class,()->discountCoordinationServiceNative(mongo).applyManualCoupon(actor.toHexString(),"COORDINATION",null,null));
        assertEquals(old,mongo.getCollection(Collections.USER_OFFER_STATES).find().first());
        assertEquals(0,mongo.getCollection(Collections.USER_COUPON_STATES).countDocuments());assertDiscountCoordinationMoneyUntouchedNative(actor);
    }
    @Test void discountRechargeExhaustionFailureRollsBackActivationAndDeactivation(){
        var actor=seedDiscountCoordinationNative();var oldOffer=new Document("_id",new ObjectId()).append("userId",actor).append("offerRuleId",DISCOUNT_COORD_RULE)
                .append("variantId",DISCOUNT_COORD_VARIANT).append("isActive",false).append("timesUsed",0).append("isExhausted",false);
        var oldCoupon=new Document("_id",new ObjectId()).append("userId",actor).append("couponCode","PREVIOUS").append("isActive",true);
        mongo.getCollection(Collections.USER_OFFER_STATES).insertOne(oldOffer);mongo.getCollection(Collections.USER_COUPON_STATES).insertOne(oldCoupon);
        mongo.getCollection(Collections.WAITLISTS).insertOne(new Document("_id",new ObjectId()).append("user_id",actor.toHexString()).append("status","completed")
                .append("used_for","private_call").append("request_form",new Document("phoneNumber","9000000001")).append("logs",List.of(new Document("callStatus","added_to_wallet"))));
        factory.getMongoDatabase().runCommand(new Document("collMod",Collections.USER_OFFER_STATES)
                .append("validator",new Document("isExhausted",new Document("$ne",true))));
        var result=discountCoordinationServiceNative(mongo).consumeOffer(actor.toHexString(),DISCOUNT_COORD_RULE.toHexString(),DISCOUNT_COORD_VARIANT.toHexString());
        assertEquals(500,result.get("code"));assertEquals(oldOffer,mongo.getCollection(Collections.USER_OFFER_STATES).find().first());
        assertEquals(oldCoupon,mongo.getCollection(Collections.USER_COUPON_STATES).find().first());assertDiscountCoordinationMoneyUntouchedNative(actor);
    }
    @Test void discountConcurrentConsumeAndManualApplyCannotLeaveTwoActiveFamilies()throws Exception{
        var actor=seedDiscountCoordinationNative();mongo.getCollection("java_discount_write_fences").insertOne(new Document("_id",actor.toHexString()).append("version",0L));
        var paused=new CountDownLatch(1);var release=new CountDownLatch(1);var manualStarted=new CountDownLatch(1);
        var traced=spy(mongo);
        doAnswer(c->discountTransactionCollectionNative(Collections.USER_COUPON_STATES,null,(method,args)->{
            if("updateMany".equals(method.getName())&&"audit-offer-select".equals(Thread.currentThread().getName())){
                paused.countDown();try{if(!release.await(15,TimeUnit.SECONDS))throw new AssertionError("Synthetic selection barrier timed out");}
                catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException(interrupted);}
            }})).when(traced).getCollection(Collections.USER_COUPON_STATES);
        var service=discountCoordinationServiceNative(traced);var pool=Executors.newFixedThreadPool(2);
        try{
            var offer=pool.submit(()->{Thread.currentThread().setName("audit-offer-select");return service.consumeOffer(actor.toHexString(),DISCOUNT_COORD_RULE.toHexString(),DISCOUNT_COORD_VARIANT.toHexString());});
            assertTrue(paused.await(15,TimeUnit.SECONDS),"First writer did not reach controlled barrier");
            var manual=pool.submit(()->{manualStarted.countDown();try{service.applyManualCoupon(actor.toHexString(),"COORDINATION",null,null);return (Throwable)null;}catch(RuntimeException failure){return failure;}});
            assertTrue(manualStarted.await(5,TimeUnit.SECONDS));
            try{manual.get(400,TimeUnit.MILLISECONDS);}catch(TimeoutException waitingForFirstTransaction){/* Locking may wait or abort; neither is a passed assertion. */}
            finally{release.countDown();}
            assertEquals(200,offer.get(15,TimeUnit.SECONDS).get("code"));var loser=manual.get(15,TimeUnit.SECONDS);
            if(loser!=null)assertTrue(knownDiscountAbortNative(loser),"Unexpected second-writer failure: "+loser.getClass().getSimpleName());
            long active=mongo.getCollection(Collections.USER_OFFER_STATES).countDocuments(new Document("userId",actor).append("isActive",true))
                    +mongo.getCollection(Collections.USER_COUPON_STATES).countDocuments(new Document("userId",actor).append("isActive",true));
            assertEquals(1,active,"A user cannot finish with both an active system offer and manual coupon");
            service.applyManualCoupon(actor.toHexString(),"COORDINATION",null,null); // explicit retry after a known aborted transaction
            assertEquals(0,mongo.getCollection(Collections.USER_OFFER_STATES).countDocuments(new Document("userId",actor).append("isActive",true)));
            assertEquals(1,mongo.getCollection(Collections.USER_COUPON_STATES).countDocuments(new Document("userId",actor).append("isActive",true)));
            assertDiscountCoordinationMoneyUntouchedNative(actor);
        }finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(15,TimeUnit.SECONDS));}
    }
    private static final ObjectId DISCOUNT_COORD_RULE=new ObjectId("507f1f77bcf86cd799439092"),DISCOUNT_COORD_VARIANT=new ObjectId("507f1f77bcf86cd799439093");
    @SuppressWarnings("unchecked") private com.mongodb.client.MongoCollection<Document> discountTransactionCollectionNative(String name,
            java.util.concurrent.atomic.AtomicReference<Integer> error,java.util.function.BiConsumer<java.lang.reflect.Method,Object[]> after){
        // Acquire the delegate INSIDE the service transaction. A raw collection cached before it
        // would escape Spring's bound ClientSession and make rollback evidence invalid.
        var actual=mongo.getCollection(name);
        return (com.mongodb.client.MongoCollection<Document>)java.lang.reflect.Proxy.newProxyInstance(com.mongodb.client.MongoCollection.class.getClassLoader(),
                new Class<?>[]{com.mongodb.client.MongoCollection.class},(proxy,method,args)->{
                    final Object value;
                    try{value=method.invoke(actual,args);}catch(java.lang.reflect.InvocationTargetException invocation){
                        var cause=invocation.getCause();if(error!=null&&cause instanceof com.mongodb.MongoException failure)error.set(failure.getCode());throw cause;
                    }
                    if(after!=null)after.accept(method,args);return value;
                });
    }
    @Test void discountFenceDoesNotSerializeUnrelatedActors()throws Exception{
        var first=new ObjectId();var second=new ObjectId();for(var actor:List.of(first,second))mongo.getCollection("java_discount_write_fences").insertOne(new Document("_id",actor.toHexString()).append("version",0L));
        var probe=transactional(new DiscountFenceProbe(mongo),DiscountFenceProbe.class);var entered=new CountDownLatch(2);var release=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var a=pool.submit(()->probe.touchThenAwait(first,entered,release));var b=pool.submit(()->probe.touchThenAwait(second,entered,release));
            assertTrue(entered.await(10,TimeUnit.SECONDS),"Distinct actors must enter without one global fence");release.countDown();a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);
            assertEquals(2,mongo.getCollection("java_discount_write_fences").countDocuments(new Document("version",1L)));
        }finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(15,TimeUnit.SECONDS));}
    }
    @Test void discountFenceCanonicalActorRepresentationsShareOneVersionDocument(){
        var actor=new ObjectId();var probe=transactional(new DiscountFenceProbe(mongo),DiscountFenceProbe.class);
        probe.touch(actor);probe.touch(actor.toHexString().toUpperCase(java.util.Locale.ROOT));
        var row=mongo.getCollection("java_discount_write_fences").find().first();assertNotNull(row);
        assertEquals(actor.toHexString(),row.get("_id"));assertEquals(2L,row.get("version"));assertInstanceOf(Date.class,row.get("createdAt"));assertInstanceOf(Date.class,row.get("updatedAt"));
        assertEquals(1,mongo.getCollection("java_discount_write_fences").countDocuments());assertEquals(0,mongo.getCollection(Collections.USERS).countDocuments());
    }
    @Test void discountFenceMalformedCounterFailsClosedWithoutChangingLegacyState(){
        var probe=transactional(new DiscountFenceProbe(mongo),DiscountFenceProbe.class);
        for(Object bad:List.of(-1L,0,1.5,"1",Long.MAX_VALUE)){
            var actor=new ObjectId();var original=new Document("_id",actor.toHexString()).append("version",bad);
            mongo.getCollection("java_discount_write_fences").insertOne(original);
            assertThrows(RuntimeException.class,()->probe.touch(actor));
            assertEquals(original,mongo.getCollection("java_discount_write_fences").find(new Document("_id",actor.toHexString())).first());
        }
        assertEquals(0,mongo.getCollection(Collections.USER_COUPON_STATES).countDocuments());assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
    }
    @Test void discountFenceVersionRollsBackWithTheBusinessWrite(){
        var actor=new ObjectId();var probe=transactional(new DiscountFenceProbe(mongo),DiscountFenceProbe.class);
        assertEquals("synthetic after-fence failure",assertThrows(IllegalStateException.class,()->probe.touchThenFail(actor)).getMessage());
        assertEquals(0,mongo.getCollection("java_discount_write_fences").countDocuments());assertEquals(0,mongo.getCollection(Collections.USER_COUPON_STATES).countDocuments());
    }
    @Test void discountRechargeCancellationAndSettlementUseTheSameActorFence(){
        var actor=seedDiscountCoordinationNative();var rewardCoupon=new ObjectId();var consultationCoupon=new ObjectId();var influencer=new ObjectId();var transaction=new ObjectId();
        mongo.getCollection(Collections.V2_COUPONS).insertOne(new Document("_id",rewardCoupon).append("code","RECHARGE_COORD").append("type","INFLUENCER").append("appliesOn","RECHARGE")
                .append("discountPercent",10).append("influencerId",influencer).append("isActive",true).append("usageCount",0));
        mongo.getCollection(Collections.V2_COUPONS).insertOne(new Document("_id",consultationCoupon).append("code","CONSULT_COORD").append("type","GENERAL").append("appliesOn","CONSULTATION")
                .append("discountPercent",10).append("isActive",true).append("usageCount",0));
        var wallet=transactional(new WalletService(new MongoWalletStore(mongo,mock(OngoingSessionExtensionService.class))),WalletService.class);
        var rewards=transactional(new com.vedicmeet.appserver.payment.RechargeCouponRewardStore.Mongo(mongo,wallet),com.vedicmeet.appserver.payment.RechargeCouponRewardStore.class);
        var reward=new com.vedicmeet.appserver.payment.RechargeCouponRewardStore.Reward(actor,transaction,rewardCoupon,"RECHARGE_COORD",influencer,100,18,118,10,0,10,118,5,5);
        rewards.record(reward);rewards.record(reward);
        assertEquals(311.0,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",actor)).first().get("wallet")).doubleValue());
        assertEquals(1,mongo.getCollection(Collections.RECHARGE_TRANSACTION_LOGS).countDocuments());assertEquals(1,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        assertFalse(transactional(new com.vedicmeet.appserver.offer.OfferCancellationStore(mongo),com.vedicmeet.appserver.offer.OfferCancellationStore.class).cancel(actor.toHexString(),null,null));
        var cons=new ObjectId();var consultant=new Document("_id",cons).append("wallet",0);mongo.getCollection(Collections.CONSULTANTS).insertOne(consultant);
        var row=row(actor,cons,"progress");row.get("session_info",Document.class).append("callOwner","java").append("callAttemptId","coordination-attempt");
        row.put("timeLap",new Document("startTime",new Date(System.currentTimeMillis()-120000)));
        row.put("coupon",new Document("couponId",consultationCoupon).append("code","CONSULT_COORD"));mongo.getCollection(Collections.WAITLISTS).insertOne(row);
        var user=mongo.getCollection(Collections.USERS).find(new Document("_id",actor)).first();var proof=CallCompletionEvidence.from(row,new Date());
        var store=completionStore();var amounts=new CallCompletionStore.Amounts(20,8,12,0,0,0,"NORMAL",120);var policy=new CallCompletionStore.CompletionPolicy(false,false,null);
        assertTrue(store.claimBoundAndApply(row.getObjectId("_id").toHexString(),actor.toHexString(),cons.toHexString(),"ended","user",amounts,row,user,consultant,policy,proof).claimed());
        assertFalse(store.claimBoundAndApply(row.getObjectId("_id").toHexString(),actor.toHexString(),cons.toHexString(),"ended","user",amounts,row,user,consultant,policy,proof).claimed());
        assertEquals(291.0,((Number)mongo.getCollection(Collections.USERS).find(new Document("_id",actor)).first().get("wallet")).doubleValue());
        assertEquals(12.0,((Number)mongo.getCollection(Collections.CONSULTANTS).find(new Document("_id",cons)).first().get("wallet")).doubleValue());
        assertEquals(3,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());
        for(String code:List.of("RECHARGE_COORD","CONSULT_COORD"))assertEquals(1,mongo.getCollection(Collections.USER_COUPON_STATES).find(new Document("userId",actor).append("couponCode",code)).first().get("timesUsed"));
        assertEquals(4L,mongo.getCollection("java_discount_write_fences").find(new Document("_id",actor.toHexString())).first().get("version"));
        assertFalse(mongo.getCollection(Collections.USERS).find(new Document("_id",actor)).first().containsKey("version"));
    }
    @Test void discountImpressionUnusedConsumeAndStaleCleanupUseTheSameFence(){
        var actor=seedDiscountCoordinationNative();Date now=new Date();mongo.getCollection(Collections.OFFER_RULES).updateOne(new Document("_id",DISCOUNT_COORD_RULE),
                new Document("$set",new Document("validity",new Document("startAt",new Date(now.getTime()-60000)).append("endAt",new Date(now.getTime()+60000)))));
        var service=discountCoordinationServiceNative(mongo);assertEquals(200,service.markOfferShown(actor.toHexString(),DISCOUNT_COORD_RULE.toHexString()).get("code"));
        var selected=new SessionOfferStore.Selection(SessionOfferStore.Kind.SYSTEM_OFFER,actor,null,DISCOUNT_COORD_RULE,DISCOUNT_COORD_VARIANT,null,new Document(),new Document());
        transactional(new MongoSessionOfferStore(mongo),SessionOfferStore.class).consume(selected);
        var state=mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("userId",actor)).first();assertEquals(1,state.get("timesShown"));assertEquals(1,state.get("timesUsed"));
        mongo.getCollection(Collections.USER_OFFER_STATES).updateOne(new Document("_id",state.get("_id")),new Document("$set",new Document("isActive",true).append("isExhausted",true)));
        assertNull(service.getActiveOffer(actor.toHexString()));assertFalse(mongo.getCollection(Collections.USER_OFFER_STATES).find(new Document("_id",state.get("_id"))).first().getBoolean("isActive"));
        assertEquals(3L,mongo.getCollection("java_discount_write_fences").find(new Document("_id",actor.toHexString())).first().get("version"));
        assertDiscountCoordinationMoneyUntouchedNative(actor);
    }
    public static class DiscountFenceProbe {
        private final MongoTemplate mongo;
        public DiscountFenceProbe(MongoTemplate mongo){this.mongo=mongo;}
        @org.springframework.transaction.annotation.Transactional(transactionManager="mongoTransactionManager")
        public void touch(Object actor){com.vedicmeet.appserver.offer.MongoDiscountWriteFence.touch(mongo,actor);}
        @org.springframework.transaction.annotation.Transactional(transactionManager="mongoTransactionManager")
        public void touchThenAwait(Object actor,CountDownLatch entered,CountDownLatch release){
            touch(actor);entered.countDown();try{if(!release.await(15,TimeUnit.SECONDS))throw new AssertionError("Synthetic independent actor barrier timed out");}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException(interrupted);}
        }
        @org.springframework.transaction.annotation.Transactional(transactionManager="mongoTransactionManager")
        public void touchThenFail(Object actor){touch(actor);mongo.getCollection(Collections.USER_COUPON_STATES).insertOne(new Document("userId",actor).append("couponCode","SYNTHETIC"));throw new IllegalStateException("synthetic after-fence failure");}
    }
    private ObjectId seedDiscountCoordinationNative(){
        var actor=new ObjectId();mongo.getCollection(Collections.USERS).insertOne(new Document("_id",actor).append("wallet",301).append("details",new Document("phone","9000000001")));
        mongo.getCollection(Collections.OFFER_RULES).insertOne(new Document("_id",DISCOUNT_COORD_RULE).append("isActive",true).append("trigger",new Document("min",0).append("max",100))
                .append("frequency",new Document("maxUseCount",3)).append("timeWindow",new Document()).append("userSegments",List.of()).append("targetUsers",List.of()));return actor;
    }
    private com.vedicmeet.appserver.offer.OfferConsumeService discountCoordinationServiceNative(MongoTemplate target){
        var locks=mock(com.vedicmeet.appserver.offer.OfferLockService.class);when(locks.acquireLock(anyString(),eq(10L))).thenReturn("SYNTHETIC-LOCK");
        var validation=mock(com.vedicmeet.appserver.admin.AdminCouponsV2Service.class);
        when(validation.validateCouponForConsultation(any(),any(),any(),any())).thenReturn(Map.of("coupon",new Document("_id",new ObjectId("507f1f77bcf86cd799439094")).append("code","COORDINATION")));
        return transactional(new com.vedicmeet.appserver.offer.OfferConsumeService(target,locks,mock(com.vedicmeet.appserver.offer.UserSegmentService.class),validation),com.vedicmeet.appserver.offer.OfferConsumeService.class);
    }
    private void assertDiscountCoordinationMoneyUntouchedNative(ObjectId actor){
        assertEquals(301,mongo.getCollection(Collections.USERS).find(new Document("_id",actor)).first().get("wallet"));
        assertEquals(0,mongo.getCollection(Collections.WALLET_TRANSACTIONS).countDocuments());assertEquals(0,mongo.getCollection(Collections.JAVA_INTEGRATION_OUTBOX).countDocuments());
    }

    private <T> T transactional(Object target, Class<T> type) {
        ProxyFactory proxy = new ProxyFactory(target);
        // Runtime store implements several ports. A class-typed request must use CGLIB, otherwise
        // ProxyFactory chooses a JDK interface proxy and the test fails before exercising Mongo.
        if(!type.isInterface())proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(new MongoTransactionManager(factory), new AnnotationTransactionAttributeSource()));
        return type.cast(proxy.getProxy());
    }
}
