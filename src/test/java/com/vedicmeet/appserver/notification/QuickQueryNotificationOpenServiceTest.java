package com.vedicmeet.appserver.notification;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.consultant.ConsultantSessionAssignmentService;
import com.vedicmeet.appserver.consultant.ConsultantSessionAssignmentService.AssignmentResult;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class QuickQueryNotificationOpenServiceTest {

    private MongoCollection<Document> waitlists;
    private MongoCollection<Document> consultants;
    private MongoCollection<Document> users;
    private ConsultantSessionAssignmentService assignments;
    private PushNotificationService push;
    private ChatServerClient chat;
    private QuickQueryChatGroups groups;
    private QuickQueryNotificationOpenService service;
    private final ObjectId consultantId = new ObjectId();
    private final ObjectId queryId = new ObjectId();
    private final ObjectId userId = new ObjectId();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        waitlists = mock(MongoCollection.class);
        consultants = mock(MongoCollection.class);
        users = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        assignments = mock(ConsultantSessionAssignmentService.class);
        push = mock(PushNotificationService.class);
        chat = mock(ChatServerClient.class);
        groups = new QuickQueryChatGroups();
        service = new QuickQueryNotificationOpenService(mongo, assignments, push, chat, groups);
        find(consultants, new Document("_id", consultantId).append("accountName", "Astro A")
                .append("profileImage", "p.png").append("device", new Document("fcmToken", List.of("tok-c"))));
    }

    @Test
    void routesAreWriteGatedLikeTheirNeighbour() throws Exception {
        assertNotNull(NotificationOpenController.class.getMethod("consultantAcceptingQuery", String.class, String.class)
                .getAnnotation(MigrationWrite.class));
        assertNotNull(NotificationOpenController.class.getMethod("consultantRepliedQuery", String.class, String.class,
                String.class).getAnnotation(MigrationWrite.class));
    }

    @Test
    void acceptNeedsValidQueryAndConsultantIdsAndAlwaysAnswersHttp200() {
        var noQuery = service.accept(consultantId.toHexString(), null);
        assertEquals(200, noQuery.status());
        assertEquals(Map.of("success", false, "message", "Valid waitlistId is required"), noQuery.body());
        var badConsultant = service.accept("nope", queryId.toHexString());
        assertEquals(200, badConsultant.status());
        assertEquals("Valid consultantId is required", badConsultant.body().get("message"));
        verifyNoInteractions(assignments);
    }

    @Test
    void freshAcceptReturnsNodeBodyAndPushesTheQueryChatThreadToTheConsultant() {
        Document waitlist = new Document("_id", queryId).append("request_form",
                new Document("concern", "Career?").append("firstName", "Asha"));
        Document data = new Document("id", queryId.toHexString()).append("consultant_id", consultantId.toHexString())
                .append("waitlist", waitlist);
        when(assignments.acceptQuery(any(Document.class), eq(queryId.toHexString())))
                .thenReturn(new AssignmentResult(true, null, "Query accepted.", data));

        var result = service.accept(consultantId.toHexString(), queryId.toHexString());

        assertEquals(200, result.status());
        assertEquals(true, result.body().get("success"));
        assertEquals("Query accepted.", result.body().get("message"));
        assertEquals(data, result.body().get("data"));
        ArgumentCaptor<Map<String, Object>> pushed = ArgumentCaptor.forClass(Map.class);
        verify(push).send(eq("cons"), eq("tok-c"), eq("Chat test (fallback title)"),
                eq("Chat test (fallback body)"), pushed.capture(), isNull(), eq(false), eq(Map.of()));
        assertEquals("query_chat", pushed.getValue().get("type"));
        assertEquals("Asha", pushed.getValue().get("chatTitle"));
        assertEquals("Career?", pushed.getValue().get("chatBody"));
        assertEquals("Reply", pushed.getValue().get("chatReplyActionTitle"));
        List<?> messages = (List<?>) pushed.getValue().get("chatMessages");
        assertEquals(2, messages.size());
        assertEquals("Vedicmeet", ((Map<?, ?>) messages.get(0)).get("text"));
        assertEquals(2, groups.messages(queryId.toHexString()).size());
    }

    @Test
    void acceptedByAnotherConsultantIsReturnedAsIsWithoutAnyPush() {
        Document data = new Document("waitlist", new Document()).append("acceptedByConsultantName", "Astro B");
        when(assignments.acceptQuery(any(Document.class), any())).thenReturn(new AssignmentResult(false,
                "ALREADY_ACCEPTED_BY_OTHER", "This query has already been accepted by Astro B.", data));

        var result = service.accept(consultantId.toHexString(), queryId.toHexString());

        assertEquals(200, result.status());
        assertEquals(false, result.body().get("success"));
        assertEquals("ALREADY_ACCEPTED_BY_OTHER", result.body().get("code"));
        verifyNoInteractions(push);
    }

    @Test
    void acceptFailureIsHttp200WithTheMessage() {
        when(assignments.acceptQuery(any(Document.class), any())).thenThrow(new IllegalStateException("boom"));
        var result = service.accept(consultantId.toHexString(), queryId.toHexString());
        assertEquals(200, result.status());
        assertEquals(Map.of("success", false, "message", "boom"), result.body());
    }

    @Test
    void replyAtTheMessageLimitRemovesTheThreadAndReturnsHttp400() {
        find(waitlists, query(0, List.of()));
        groups.append(queryId.toHexString(), "earlier", 1L, "You", null);

        var result = service.replied(consultantId.toHexString(), queryId.toHexString(), "hello");

        assertEquals(400, result.status());
        assertEquals(Map.of("success", false, "message", "Message limit reached"), result.body());
        verify(push).send(eq("cons"), eq("tok-c"), eq("Great, Job Done"), eq("Let's move on to next query"),
                eq(Map.of("type", "query_chat_remove", "consultantId", consultantId.toHexString(),
                        "queryId", queryId.toHexString())), isNull(), eq(false), eq(Map.of()));
        verifyNoInteractions(chat);
        assertTrue(groups.messages(queryId.toHexString()).isEmpty());
    }

    @Test
    void firstReplySendsTheMessageCountsItAndRecordsTheResponseTime() {
        long acceptedAt = System.currentTimeMillis() - 42_000;
        find(waitlists, query(5, List.of(new Document("callStatus", "query accepted by consultant")
                .append("timestamp", acceptedAt))));
        find(users, new Document("_id", userId).append("device", new Document("fcmToken", List.of("tok-u"))));
        when(chat.sendMessageUsingRestApi(any())).thenReturn(Map.of("success", true));

        var result = service.replied(consultantId.toHexString(), queryId.toHexString(), "hello");

        assertEquals(200, result.status());
        assertEquals("Query replied successfully", result.body().get("message"));
        Map<?, ?> data = (Map<?, ?>) result.body().get("data");
        assertEquals(1, data.get("totalMessages"));
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(chat).sendMessageUsingRestApi(sent.capture());
        Map<?, ?> message = (Map<?, ?>) sent.getValue().get("message");
        assertEquals("T1", message.get("threadId"));
        assertEquals("hello", message.get("content"));
        assertEquals("message", message.get("type"));
        assertEquals(Map.of("id", consultantId.toHexString(), "name", "Astro A", "profileImg", "p.png"),
                message.get("from"));

        verify(waitlists).updateOne(any(Bson.class), argThat((Bson update) -> update instanceof Document d
                && d.toJson().contains("\"session_info.messageLimit\": -1")
                && d.toJson().contains("session_info.queryChat.consultantSent")
                && d.toJson().contains("session_info.postSessionChat.consultantSent")));
        ArgumentCaptor<Bson> logUpdate = ArgumentCaptor.forClass(Bson.class);
        verify(waitlists).updateOne(argThat((Bson filter) -> filter instanceof Document d
                && d.toJson().contains("consultant first message sent")), logUpdate.capture());
        Document update = (Document) logUpdate.getValue();
        Document log = (Document) ((Document) update.get("$push")).get("logs");
        assertEquals("consultant first message sent", log.getString("callStatus"));
        long seconds = ((Number) log.get("responseTimeSeconds")).longValue();
        assertTrue(seconds >= 41 && seconds <= 50, "seconds " + seconds);
        assertEquals(consultantId.toHexString(), log.getString("consultantId"));
        assertEquals(seconds, ((Document) update.get("$set")).get("session_info.queryChat.firstMessageResponseTimeSeconds"));

        verify(push).send(eq("cons"), eq("tok-c"), eq("Chat update"), eq("hello"), any(), isNull(), eq(false), eq(Map.of()));
        verify(push).send(eq("user"), eq("tok-u"), eq("Chat update"), eq("hello"), any(), isNull(), eq(true), eq(Map.of()));
    }

    @Test
    void laterRepliesOnlyIncrementTheCounters() {
        find(waitlists, query(4, List.of(new Document("callStatus", "consultant first message sent"))));
        find(users, new Document("_id", userId));
        when(chat.sendMessageUsingRestApi(any())).thenReturn(Map.of("success", true));

        service.replied(consultantId.toHexString(), queryId.toHexString(), "again");

        verify(waitlists, org.mockito.Mockito.times(1)).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void unsuccessfulChatServerAnswerDoesNotCountTheReply() {
        find(waitlists, query(4, List.of()));
        find(users, new Document("_id", userId));
        when(chat.sendMessageUsingRestApi(any())).thenReturn(Map.of("success", false));

        var result = service.replied(consultantId.toHexString(), queryId.toHexString(), "again");

        assertEquals(200, result.status());
        verify(waitlists, never()).updateOne(any(Bson.class), any(Bson.class));
    }

    @Test
    void chatServerOutageIsHttp500WithTheNodeBody() {
        find(waitlists, query(4, List.of()));
        when(chat.sendMessageUsingRestApi(any())).thenThrow(new RuntimeException("CHAT_SERVER_CALL_FAILED"));

        var result = service.replied(consultantId.toHexString(), queryId.toHexString(), "x");

        assertEquals(500, result.status());
        assertEquals(false, result.body().get("success"));
        assertEquals("Internal server error", result.body().get("message"));
        assertEquals("CHAT_SERVER_CALL_FAILED", result.body().get("error"));
    }

    @Test
    void chatGroupKeepsOnlyTheLastFiftyMessagesAndDropsEmptyText() {
        for (int i = 0; i < 55; i++) groups.append("q", "m" + i, i, "You", null);
        groups.append("q", "", 99, "You", null);
        List<Map<String, Object>> messages = groups.messages("q");
        assertEquals(50, messages.size());
        assertEquals("m5", messages.get(0).get("text"));
        assertFalse(messages.stream().anyMatch(m -> "".equals(m.get("text"))));
    }

    private Document query(int messageLimit, List<Document> logs) {
        return new Document("_id", queryId).append("threadId", "T1").append("user_id", userId.toHexString())
                .append("consultant_id", consultantId.toHexString()).append("logs", logs)
                .append("session_info", new Document("messageLimit", messageLimit));
    }

    @SuppressWarnings("unchecked")
    private void find(MongoCollection<Document> collection, Document value) {
        FindIterable<Document> iterable = mock(FindIterable.class);
        when(iterable.first()).thenReturn(value);
        when(collection.find(any(Bson.class))).thenReturn(iterable);
    }
}
