package com.vedicmeet.appserver.support;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Faithful-port shape/quirk tests for the PROMPT 5 Cluster B support reads
 * (utils/classes/support.js). The Mongo driver is mocked so the aggregation pipelines
 * are asserted structurally (valid BSON JSON + the exact Node quirks) without a live DB.
 */
class SupportReadsServiceTest {

    private static final String USER_ID = "507f1f77bcf86cd799439011";
    private static final String CONSULTANT_ID = "507f1f77bcf86cd799439012";
    private static final String QUERY_ID = "507f1f77bcf86cd799439013";

    private SupportService service(MongoTemplate mongo) {
        return new SupportService(mongo, new AppConstants("bucket", "ap-south-1"),
                mock(ChatServerClient.class), mock(PushNotificationService.class), mock(MediaUploadService.class),
                new LegacySupportRefundService(mongo,mock(CryptoService.class)));
    }

    // ── supportQueryList (L604) ─────────────────────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void supportQueryListBuildsMatchDeadLookupProjectSortAndCounts() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.CUSTOMER_SUPPORT_QUERIES,
                List.of(new Document("ticketNumber", "T1")));
        when(coll.countDocuments(any(Bson.class))).thenReturn(1L);
        ArgumentCaptor<List> pipe = ArgumentCaptor.forClass(List.class);

        Document user = new Document("_id", new ObjectId(USER_ID));
        Map<String, Object> out = service(mongo).supportQueryList(user, "user");

        verify(coll).aggregate(pipe.capture());
        List<Document> pipeline = pipe.getValue();
        assertEquals(4, pipeline.size());
        Document match = (Document) pipeline.get(0).get("$match");
        assertEquals("user", match.get("userType"));
        assertEquals(new ObjectId(USER_ID), match.get("userId"));
        assertFalse(match.containsKey("consultantId"));
        // FAITHFUL(dead-lookup): customerSuportChat lookup is built but never projected.
        assertEquals("customerSuportChat", ((Document) pipeline.get(1).get("$lookup")).get("as"));
        Document project = (Document) pipeline.get(2).get("$project");
        assertTrue(project.containsKey("isAdminReply"));
        assertEquals(-1, ((Document) pipeline.get(3).get("$sort")).getInteger("createdAt"));
        assertValidJson(pipeline);

        assertEquals(List.of("ticketNumber"), ((Document) ((List<?>) out.get("list")).get(0)).keySet().stream().toList());
        assertEquals(1L, out.get("total"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void supportQueryListUsesConsultantIdForConsultantRole() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.CUSTOMER_SUPPORT_QUERIES, List.of());
        when(coll.countDocuments(any(Bson.class))).thenReturn(0L);
        ArgumentCaptor<List> pipe = ArgumentCaptor.forClass(List.class);

        Document user = new Document("_id", new ObjectId(CONSULTANT_ID));
        service(mongo).supportQueryList(user, "consultant");

        verify(coll).aggregate(pipe.capture());
        Document match = (Document) ((List<Document>) pipe.getValue()).get(0).get("$match");
        assertEquals("cons", match.get("userType"));
        assertEquals(new ObjectId(CONSULTANT_ID), match.get("consultantId"));
        assertFalse(match.containsKey("userId"));
    }

    // ── getSupportNumber (L1823): `masterData?.supportNumber || ""` ─────

    @Test
    void getSupportNumberReturnsValueOrEmptyString() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(coll);

        findFirst(coll, new Document("supportNumber", "1800-123"));
        assertEquals("1800-123", service(mongo).getSupportNumber().get("supportNumber"));

        findFirst(coll, new Document("supportNumber", "")); // falsy -> ""
        assertEquals("", service(mongo).getSupportNumber().get("supportNumber"));

        findFirst(coll, null); // no master -> ""
        assertEquals("", service(mongo).getSupportNumber().get("supportNumber"));
    }

    // ── supportChatList (L870) ──────────────────────────────────────────

    @Test
    void supportChatListThrowsWhenQueryDoesNotExist() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> queries = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES)).thenReturn(queries);
        findFirst(queries, null);

        Map<String, Object> input = new HashMap<>();
        input.put("customerSupportQueryId", QUERY_ID);
        RuntimeException ex = assertThrows(RuntimeException.class, () -> service(mongo).supportChatList(input));
        assertEquals("Query does not exist", ex.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void supportChatListUserBranchSortsDescPagesAndReturnsQueryDetails() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> queries = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES)).thenReturn(queries);
        // first find -> queryExist (userType=user); second find -> queryDetails
        FindIterable<Document> find = mock(FindIterable.class);
        when(queries.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any())).thenReturn(find);
        when(find.first()).thenReturn(new Document("userType", "user"),
                new Document("title", "T").append("description", "D").append("language", "en"));

        MongoCollection<Document> chats = aggregateReturning(mongo, Collections.CUSTOMER_SUPPORT_CHATS,
                List.of(new Document("list", List.of(new Document("message", "hi")))
                        .append("count", List.of(new Document("total", 7)))));
        ArgumentCaptor<List> pipe = ArgumentCaptor.forClass(List.class);

        Map<String, Object> input = new HashMap<>();
        input.put("customerSupportQueryId", QUERY_ID);
        input.put("page", "2");
        input.put("limit", "5");
        Map<String, Object> out = service(mongo).supportChatList(input);

        verify(chats).aggregate(pipe.capture());
        List<Document> pipeline = pipe.getValue();
        assertEquals(Collections.USERS, ((Document) pipeline.get(1).get("$lookup")).get("from")); // user branch
        Document facet = (Document) pipeline.get(pipeline.size() - 1).get("$facet");
        List<Document> listBranch = (List<Document>) facet.get("list");
        assertEquals(-1, ((Document) listBranch.get(0).get("$sort")).getInteger("createdAt")); // from undefined -> DESC
        assertEquals(5, ((Document) listBranch.get(1)).getInteger("$skip"));   // (2-1)*5 = 5
        assertEquals(5, ((Document) listBranch.get(2)).getInteger("$limit"));
        assertValidJson(pipeline);

        assertEquals(7L, out.get("total"));
        assertEquals(1, ((List<?>) out.get("list")).size());
        assertEquals("T", ((Document) out.get("queryDetails")).get("title"));
    }

    // ── readMessagesByConsultant (L1287): read + gated $push write ──────

    @Test
    @SuppressWarnings("unchecked")
    void readMessagesByConsultantRunsFacetThenPushesReadBy() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.CONSULTANCY_QUERIES,
                List.of(new Document("list", List.of(new Document("message", "m")))
                        .append("count", List.of(new Document("total", 3)))));
        ArgumentCaptor<List> pipe = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);

        Map<String, Object> input = new HashMap<>();
        input.put("userId", USER_ID);
        input.put("consultantId", CONSULTANT_ID);
        Document me = new Document("_id", new ObjectId(CONSULTANT_ID));
        Map<String, Object> out = service(mongo).readMessagesByConsultant(input, me);

        verify(coll).aggregate(pipe.capture());
        List<Document> pipeline = pipe.getValue();
        // FAITHFUL(no preserveNull): plain string $unwind of userDetails/consultantDetails.
        assertEquals("$userDetails", pipeline.get(3).get("$unwind"));
        assertEquals("$consultantDetails", pipeline.get(4).get("$unwind"));
        assertValidJson(pipeline);
        assertEquals(3L, out.get("total"));

        verify(coll).updateMany(filter.capture(), update.capture());
        Document q = (Document) filter.getValue();
        assertEquals(new ObjectId(USER_ID), q.get("userId"));
        assertEquals(new ObjectId(CONSULTANT_ID), q.get("consultantId"));
        assertEquals(List.of(new ObjectId(CONSULTANT_ID)), ((Document) q.get("readBy")).get("$nin"));
        Document push = (Document) ((Document) update.getValue()).get("$push");
        assertEquals(new ObjectId(CONSULTANT_ID), push.get("readBy"));
    }

    // ── userConsultantTodayMessageLeft (L1397): count, senderType omitted ──

    @Test
    void todayMessageLeftOmitsSenderTypeAndCountsTodayRange() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANCY_QUERIES)).thenReturn(coll);
        when(coll.countDocuments(any(Bson.class))).thenReturn(4L);
        ArgumentCaptor<Bson> paramsCap = ArgumentCaptor.forClass(Bson.class);

        Map<String, Object> input = new HashMap<>();
        input.put("userId", USER_ID);
        // consultantId absent -> null (Mongoose keeps null)
        long count = service(mongo).userConsultantTodayMessageLeft(input);

        assertEquals(4L, count);
        verify(coll).countDocuments(paramsCap.capture());
        Document params = (Document) paramsCap.getValue();
        assertEquals(new ObjectId(USER_ID), params.get("userId"));
        assertTrue(params.containsKey("consultantId"));
        assertNull(params.get("consultantId")); // FAITHFUL: null stays null
        assertFalse(params.containsKey("senderType")); // FAITHFUL(mongoose-drops-undefined)
        assertTrue(((Document) params.get("createdAt")).containsKey("$gte"));
        assertTrue(((Document) params.get("createdAt")).containsKey("$lt"));
    }

    // ── getConsultantSupportQueries (L1519) ─────────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void consultantSupportQueriesRawMatchConvertGroupAndPassthroughPaging() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = aggregateReturning(mongo, Collections.WAITLISTS,
                List.of(new Document("_id", new ObjectId(USER_ID)), new Document("_id", new ObjectId(CONSULTANT_ID)),
                        new Document("_id", new ObjectId(QUERY_ID))));
        ArgumentCaptor<List> pipe = ArgumentCaptor.forClass(List.class);

        Map<String, Object> input = new HashMap<>();
        input.put("consultantId", CONSULTANT_ID);
        input.put("page", "2");
        input.put("limit", "2");
        Map<String, Object> out = service(mongo).getConsultantSupportQueries(input);

        verify(coll).aggregate(pipe.capture());
        List<Document> pipeline = pipe.getValue();
        Document match = (Document) pipeline.get(0).get("$match");
        // FAITHFUL(raw match): consultant_id stays a String (no ObjectId cast).
        assertInstanceOf(String.class, match.get("consultant_id"));
        assertEquals("completed", match.get("status"));
        assertTrue(((Document) pipeline.get(2).get("$addFields")).containsKey("userObjectId"));
        Document finalMatch = (Document) pipeline.get(6).get("$match");
        assertTrue(((Document) finalMatch.get("_id")).containsKey("$ne"));
        assertTrue(finalMatch.containsKey("user._id"));
        assertValidJson(pipeline);

        assertEquals(3, out.get("total"));
        assertEquals("2", out.get("page"));  // FAITHFUL(passthrough): raw input value
        assertEquals("2", out.get("limit"));
        assertEquals(2, out.get("totalPages")); // Math.ceil(3/2)
    }

    // ── consultQuerysupportChatInit (L1217) = POST /costomer_query_init ──

    @Test
    @SuppressWarnings("unchecked")
    void consultQueryInitThrowsMessageLimitWhenNotInfiniteAndFiveToday() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> queries = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANCY_QUERIES)).thenReturn(queries);
        when(queries.countDocuments(any(Bson.class))).thenReturn(5L);

        Map<String, Object> input = new HashMap<>();
        input.put("userId", USER_ID);
        input.put("consultantId", CONSULTANT_ID);
        input.put("isCallIsActive", null); // consultantId != null -> NOT infinite

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service(mongo).consultQuerysupportChatInit(input, "user", null, null));
        assertEquals("QUERY_MESSEGE_LIMIT", ex.getMessage()); // FAITHFUL: Node typo preserved
        verify(queries, org.mockito.Mockito.never()).insertOne(any(Document.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void consultQueryInitInsertsCastIdsFiresNotificationAndFcmWithModelLiteral() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> queries = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANCY_QUERIES)).thenReturn(queries);
        when(queries.countDocuments(any(Bson.class))).thenReturn(0L);
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        findFirst(consultants, new Document("_id", new ObjectId(CONSULTANT_ID))
                .append("fcmToken", List.of("tok1", "tok2")));
        MongoCollection<Document> notifs = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.NOTIFICATION_RECORDS)).thenReturn(notifs);

        PushNotificationService push = mock(PushNotificationService.class);
        SupportService svc = new SupportService(mongo, new AppConstants("bucket", "ap-south-1"),
                mock(ChatServerClient.class), push, mock(MediaUploadService.class), new LegacySupportRefundService(mongo,mock(CryptoService.class)));

        Map<String, Object> input = new HashMap<>();
        input.put("userId", USER_ID);
        input.put("consultantId", CONSULTANT_ID);
        input.put("message", "hello");

        ArgumentCaptor<Document> inserted = ArgumentCaptor.forClass(Document.class);
        Document result = svc.consultQuerysupportChatInit(input, "user", null, null);

        verify(queries).insertOne(inserted.capture());
        Document stored = inserted.getValue();
        assertEquals(new ObjectId(USER_ID), stored.get("userId"));          // Mongoose-cast
        assertEquals(new ObjectId(CONSULTANT_ID), stored.get("consultantId"));
        assertEquals("user", stored.get("senderType"));                     // stamped
        assertEquals("hello", stored.get("message"));
        org.junit.jupiter.api.Assertions.assertSame(result, stored);        // returns consQueryData

        // FAITHFUL(model-name bug): literal "...user model." to the counterparty ('cons'), per token.
        verify(push).sendNotificationAndCons("cons", "tok1", "You got a new query from user model.");
        verify(push).sendNotificationAndCons("cons", "tok2", "You got a new query from user model.");

        ArgumentCaptor<Document> notif = ArgumentCaptor.forClass(Document.class);
        verify(notifs).insertOne(notif.capture());
        assertEquals(new ObjectId(CONSULTANT_ID), notif.getValue().get("receiverId"));
        assertEquals("You got a new query from user model.", notif.getValue().get("message"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void consultQueryInitBypassesLimitWhenCallActiveMatchesConsultant() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> queries = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANCY_QUERIES)).thenReturn(queries);
        when(queries.countDocuments(any(Bson.class))).thenReturn(50L); // well over 5...
        MongoCollection<Document> consultants = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        findFirst(consultants, null); // no counterparty -> no FCM / notification

        Map<String, Object> input = new HashMap<>();
        input.put("userId", USER_ID);
        input.put("consultantId", CONSULTANT_ID);
        input.put("isCallIsActive", CONSULTANT_ID); // == consultantId -> infinite, limit bypassed

        service(mongo).consultQuerysupportChatInit(input, "user", null, null); // does NOT throw
        verify(queries).insertOne(any(Document.class));
    }

    // ── refundAmountToUser (L1426) = POST /refund/amount (MONEY, gated) ──

    @Test
    void refundThrowsInvalidOrderWhenRequestFromUser() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Map<String, Object> input = new HashMap<>();
        input.put("requestFrom", "user"); // FAITHFUL: never loads consultantData -> throws
        input.put("consultantformrequestId", QUERY_ID);
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service(mongo).refundAmountToUser(input));
        assertEquals("INVALID_ORDER_HISTORY_ID", ex.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void refundThrowsInvalidSupportIdWhenAdminAndSupportMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> support = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES)).thenReturn(support);
        findFirst(support, null);

        Map<String, Object> input = new HashMap<>();
        input.put("requestFrom", "admin");
        input.put("customerSupportId", QUERY_ID);
        input.put("consultantformrequestId", QUERY_ID);
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service(mongo).refundAmountToUser(input));
        assertEquals("INVALID_CUSTOMER_SUPPORT_ID", ex.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void refundThrowsAlreadyRefundedWhenFlagSet() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> forms = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS)).thenReturn(forms);
        findFirst(forms, new Document("_id", new ObjectId(QUERY_ID)).append("isAmountRefunded", true));

        Map<String, Object> input = new HashMap<>();
        input.put("requestFrom", "consultant");
        input.put("consultantformrequestId", QUERY_ID);
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service(mongo).refundAmountToUser(input));
        assertEquals("AMOUNT_ALREADY_REFUNDED", ex.getMessage());
    }

    @Test
    void refundDelegatesToSourceFailureServiceWithoutInventingFinancialWrites() {
        MongoTemplate mongo=mock(MongoTemplate.class);
        LegacySupportRefundService refund=mock(LegacySupportRefundService.class);
        when(refund.refund(any())).thenThrow(new IllegalStateException("dataEncryption is not defined"));
        SupportService service=new SupportService(mongo,new AppConstants("bucket","ap-south-1"),mock(ChatServerClient.class),
                mock(PushNotificationService.class),mock(MediaUploadService.class),refund);
        Map<String,Object> input=Map.of("requestFrom","consultant","consultantformrequestId",QUERY_ID,"refundReason","duplicate");
        assertEquals("dataEncryption is not defined",assertThrows(IllegalStateException.class,()->service.refundAmountToUser(input)).getMessage());
        verify(refund).refund(input);org.mockito.Mockito.verifyNoInteractions(mongo);
    }

    // ── helpers (mirror OfferAnalyticsServiceTest) ──────────────────────

    private void assertValidJson(List<Document> pipeline) {
        for (Document stage : pipeline) {
            assertNotNull(Document.parse(stage.toJson())); // strict BSON JSON round-trip
        }
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> aggregateReturning(MongoTemplate mongo, String name, List<Document> rows) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(coll.aggregate(anyList())).thenReturn(aggregate);
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        return coll;
    }

    @SuppressWarnings("unchecked")
    private void findFirst(MongoCollection<Document> coll, Document first) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.projection(any())).thenReturn(find);
        when(find.first()).thenReturn(first);
    }
}
