package com.vedicmeet.appserver.remedystudio;

import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RemedyThreadServiceTest {
    RemedyTestSupport t;
    RemedyStudioStore store;
    ChatServerClient chat = mock(ChatServerClient.class);
    RemedyThreadService service;

    ObjectId userId = new ObjectId();
    ObjectId consultantId = new ObjectId();

    @BeforeEach
    void setup() {
        t = new RemedyTestSupport();
        store = t.store;
        service = new RemedyThreadService(store, chat, false);
    }

    @Test
    void htmlInUserSuppliedNamesIsEscapedBeforeItIsStoredInAChatMessage() {
        assertEquals("&lt;script&gt;alert(1)&lt;/script&gt; &amp; co", RemedyThreadService.escapeHtml("<script>alert(1)</script> & co"));
    }

    @Test
    void initialFormFallsBackToTheUsersProfileWhenNoIntakeFormExists() {
        when(store.findOne(eq("waitlists"), any(), any(), any())).thenReturn(null);
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("name", "Asha Rao").append("details",
                new Document("gender", "F").append("birthTime", "10:15").append("birthPlace", "Pune")
                        .append("language", "Hindi").append("dob", "1990-04-05")));
        Document order = new Document("title", "Rudra Puja").append("devoteeDetails",
                new Document("devoteeName", "Devotee Name Kumar").append("dateOfBirth", "1988-01-02").append("place", "Delhi")
                        .append("sankalp", "Peace"));
        Document form = service.resolveInitialRemedyFormData(userId, consultantId, null, null, order);
        assertEquals("Devotee", form.get("firstName"));
        assertEquals("Name Kumar", form.get("lastName"));
        assertEquals("1988-01-02", form.get("dateOfBirth"));
        assertEquals("Delhi", form.get("placeOfBirth"));
        assertEquals("Peace", form.get("concern"));
        assertEquals("F", form.get("gender"));
        assertEquals("Hindi", form.get("language"));
    }

    @Test
    void initialFormUsesTheLatestRealIntakeFormWhenOneExists() {
        when(store.findOne(eq("waitlists"), any(), any(), any())).thenReturn(new Document("request_form",
                new Document("firstName", "Meera").append("concern", "Career")));
        Document form = service.resolveInitialRemedyFormData(userId, consultantId, null, null, null);
        assertEquals("Meera", form.get("firstName"));
        assertEquals("", form.get("lastName"));
        assertEquals("Career", form.get("concern"));
        assertEquals("", form.get("language"));
    }

    @Test
    void remedyThreadsStayMongoOnlyWhileOutboundIsOff() {
        assertNull(service.sendChatMessage(Map.of("message", Map.of())));
        verify(chat, never()).sendMessageUsingRestApi(any());
    }

    @Test
    void orderWithAnExistingThreadIsReturnedAndTaggedAsRemedy() {
        ObjectId threadId = new ObjectId();
        Document order = new Document("_id", new ObjectId()).append("userId", userId).append("performerConsultantId", consultantId)
                .append("threadId", threadId);
        when(store.byId(eq("threads"), any(), any())).thenReturn(new Document("_id", threadId).append("threadType", "private")
                .append("remedyInitialFeedDone", true));
        assertEquals(threadId.toHexString(), service.assignRemedyThreadToOrder(order));
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        verify(t.col("threads")).updateOne(any(Bson.class), update.capture());
        assertTrue(((Document) update.getValue()).toJson().contains("remedy"));
    }

    @Test
    void orderWithoutAPerformerOrOwnerGetsNoThread() {
        assertEquals("", service.assignRemedyThreadToOrder(null));
        assertEquals("", service.assignRemedyThreadToOrder(new Document("_id", new ObjectId()).append("userId", userId)));
        verify(t.col("threads"), never()).insertOne(any(Document.class));
    }

    @Test
    void newPairGetsAMongoThreadWhenNoRemedyThreadOrPriorOrderExists() {
        when(store.findOne(eq("threads"), any(), any(), any())).thenReturn(null);
        when(store.findOne(eq("remedy_service_orders"), any(), any(), any())).thenReturn(null);
        when(store.byId(eq("users"), any(), any())).thenReturn(new Document("name", "Asha").append("profileImage", "u.png"));
        when(store.byId(eq("consultants"), any(), any())).thenReturn(new Document("accountName", "Guru").append("profileImage", "c.png"));
        // The initial feed finds a message already present, so only the thread insert is under test here.
        when(t.col("messages").countDocuments(any(Bson.class))).thenReturn(1L);

        String id = service.resolveSharedThread(userId, consultantId, null, null, null);

        ArgumentCaptor<Document> inserted = ArgumentCaptor.forClass(Document.class);
        verify(t.col("threads")).insertOne(inserted.capture());
        Document thread = inserted.getValue();
        assertEquals(thread.get("_id").toString(), id);
        assertEquals("private", thread.get("type"));
        assertEquals("remedy", thread.get("threadType"));
        assertEquals("Asha & Guru", thread.get("title"));
        assertEquals(userId.toHexString(), thread.get("userId"));
        assertEquals(consultantId.toHexString(), thread.get("consultantId"));
        assertEquals(userId, thread.get("owner"));
        assertEquals(2, ((List<?>) thread.get("users")).size());
        assertEquals(0, thread.get("messageCount"));
        assertFalse(thread.containsKey("remedyInitialFeedDone"));
    }

    @Test
    void anExistingRemedyThreadForThePairIsReused() {
        ObjectId threadId = new ObjectId();
        when(store.findOne(eq("threads"), any(), any(), any())).thenReturn(new Document("_id", threadId).append("remedyInitialFeedDone", true));
        assertEquals(threadId.toHexString(), service.resolveSharedThread(userId, consultantId, null, null, null));
        verify(t.col("threads"), never()).insertOne(any(Document.class));
    }

    @Test
    void invalidIdsYieldNoThread() {
        assertEquals("", service.resolveSharedThread("bad", consultantId, null, null, null));
        assertEquals("", service.resolveSharedThread(userId, null, null, null, null));
    }
}
