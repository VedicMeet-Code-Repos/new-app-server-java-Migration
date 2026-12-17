package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vedicmeet.appserver.admin.AdminCountTrackingService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.media.MediaUploadService;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.mock.web.MockMultipartFile;

import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SupportBotTicketServiceTest {
    private static final ObjectId USER = new ObjectId("000000000000000000000011");
    private SupportBotTicketStore tickets; private SupportBotStore reads; private MediaUploadService media;
    private ChatServerClient chat; private AdminCountTrackingService tracking; private SupportBotTicketService service;
    private ObjectMapper mapper; private Document actor; private final AtomicReference<Document> saved = new AtomicReference<>();
    @BeforeEach void setup() {
        tickets = mock(SupportBotTicketStore.class); reads = mock(SupportBotStore.class); media = mock(MediaUploadService.class);
        chat = mock(ChatServerClient.class); tracking = mock(AdminCountTrackingService.class);
        var builder = Jackson2ObjectMapperBuilder.json(); new JacksonConfig().mongoJsonCustomizer().customize(builder); mapper = builder.build();
        service = new SupportBotTicketService(tickets, reads, media, chat, tracking, mapper, new AppConstants("test-bucket", "test-region"));
        actor = new Document("_id", USER).append("name", "Test User").append("profileImage", "profile/test.png");
        when(tickets.admit(any())).thenAnswer(call -> { Document doc = call.getArgument(0); doc.put("ticketNumber", "#QUERY_8"); saved.set(doc); return new SupportBotTicketStore.Admission(doc, false); });
        when(chat.createThreadSupport(anyMap())).thenReturn(Map.of("success", false));
    }
    private Map<String, Object> input() { return new LinkedHashMap<>(Map.of("mainCategory", "A", "subCategory", "B", "selectedQuery", "Question", "selectedQueryCode", "Q")); }
    @Test void newTicketBindsActorAndUsesCorrectSupportThreadPayload() {
        when(chat.createThreadSupport(anyMap())).thenReturn(Map.of("success", true, "data", "TEST-THREAD"));
        Map<String, Object> result = service.raise(input(), actor, "user", null); Document ticket = saved.get();
        assertEquals(USER, ticket.get("userId")); assertFalse(ticket.containsKey("consultantId")); assertFalse(result.containsKey("isExisting"));
        assertEquals(ticket.getObjectId("_id").toHexString(), result.get("ticketId")); assertEquals(USER + ":Q:general", ticket.get("dedupeKey"));
        verify(chat).createThreadSupport(argThat(payload -> payload.get("ticketNumber").equals(result.get("ticketId"))
                && ((Map<?, ?>) payload.get("user")).get("_id").equals(USER)));
        verify(tickets).thread(ticket, "TEST-THREAD"); verifyNoInteractions(media);
    }
    @Test void consultantTicketHasOnlyConsultantIdAndConsType() {
        service.raise(input(), actor, "consultant", null);
        assertEquals(USER, saved.get().get("consultantId")); assertFalse(saved.get().containsKey("userId")); assertEquals("cons", saved.get().get("userType"));
    }
    @Test void duplicateShortCircuitsParsingUploadTrackingAndChat() {
        Document existing = new Document("_id", new ObjectId()).append("ticketNumber", "#QUERY_1").append("status", "pending").append("createdAt", new Date()).append("screenshotUrl", "existing.png");
        when(tickets.existing(anyString())).thenReturn(existing);
        Map<String, Object> input = input(); input.put("meta", "invalid JSON");
        var result = service.raise(input, actor, "user", new MockMultipartFile("file", new byte[]{1}));
        assertEquals(true, result.get("isExisting")); assertEquals("existing.png", result.get("screenshotUrl"));
        verify(tickets, never()).admit(any()); verifyNoInteractions(media, reads, chat, tracking);
    }
    @Test void anotherAccountsAssociatedRecordIsRejectedBeforeAnyUploadOrWrite() {
        Map<String, Object> input = input(); input.put("associatedWaitlistId", "000000000000000000000021");
        assertThrows(IllegalArgumentException.class, () -> service.raise(input, actor, "user", new MockMultipartFile("file", new byte[]{1})));
        verify(reads).first(eq(Collections.WAITLISTS), argThat(filter -> filter.get("$or") != null && filter.get("_id") instanceof ObjectId), isNull());
        verify(tickets, never()).admit(any()); verifyNoInteractions(media, chat, tracking);
    }
    @Test void validAssociationCastsIdAndNeverTrustsClientSnapshotAsPaymentProof() {
        ObjectId session = new ObjectId("000000000000000000000021");
        when(reads.first(eq(Collections.WAITLISTS), any(), isNull())).thenReturn(new Document("_id", session));
        Map<String, Object> input = input(); input.put("associatedWaitlistId", session.toHexString()); input.put("checkSnapshot", "{\"outcome\":\"refund_processed\",\"data\":{\"amount\":99999},\"ignored\":true}");
        service.raise(input, actor, "user", null);
        assertEquals(session, saved.get().get("associatedWaitlistId"));
        assertEquals(2, ((Map<?, ?>) saved.get().get("checkSnapshot")).size());
        verifyNoInteractions(media); // The service has no wallet/refund execution dependency.
    }
    @Test void trackingUsesActiveAdminAndChatFailureDoesNotEraseTicket() {
        ObjectId admin = new ObjectId(); when(reads.first(eq(Collections.ADMINS), any(), isNull())).thenReturn(new Document("_id", admin));
        when(chat.createThreadSupport(anyMap())).thenThrow(new IllegalStateException("test-chat-failure"));
        var result = service.raise(input(), actor, "user", null);
        verify(tracking).trackSupport(admin.toHexString(), (String) result.get("ticketId")); assertNotNull(result.get("ticketId"));
        verify(tickets, never()).thread(any(), any());
    }
    @Test void losingAdmissionRecordsUnusedScreenshotWithoutCreatingAnotherThread() {
        when(media.upload(any(), eq("support/ticket"))).thenReturn("test-upload.png");
        Document old = new Document("_id", new ObjectId()).append("status", "open").append("ticketNumber", "#QUERY_2").append("screenshotUrl", "old.png");
        doReturn(new SupportBotTicketStore.Admission(old, true)).when(tickets).admit(any());
        assertEquals(true, service.raise(input(), actor, "user", new MockMultipartFile("file", new byte[]{1})).get("isExisting"));
        verify(tickets).unusedUpload("test-upload.png", USER, "SUPPORT_TICKET_UPLOAD_NOT_ADOPTED"); verifyNoInteractions(chat, tracking);
    }
    @Test void databaseFailureKeepsFailureAndRecordsUploadForReview() {
        when(media.upload(any(), eq("support/ticket"))).thenReturn("test-upload.png");
        doThrow(new IllegalStateException("test-transaction-abort")).when(tickets).admit(any());
        assertThrows(IllegalStateException.class, () -> service.raise(input(), actor, "user", new MockMultipartFile("file", new byte[]{1})));
        verify(tickets).unusedUpload("test-upload.png", USER, "SUPPORT_TICKET_ADMISSION_FAILED"); verifyNoInteractions(chat, tracking);
    }
    @Test void malformedContextFailsBeforeUpload() {
        Map<String, Object> input = input(); input.put("meta", "{");
        assertThrows(IllegalArgumentException.class, () -> service.raise(input, actor, "user", new MockMultipartFile("file", new byte[]{1})));
        verifyNoInteractions(media, chat, tracking); verify(tickets, never()).admit(any());
    }
    @Test void knownAbortedTransactionCanRetryWithoutRepeatingUpload() {
        var aborted = new com.mongodb.MongoException(112, "test-write-conflict"); aborted.addLabel("TransientTransactionError");
        when(media.upload(any(), eq("support/ticket"))).thenReturn("test-upload.png");
        doThrow(aborted).doAnswer(call -> { Document doc = call.getArgument(0); doc.put("ticketNumber", "#QUERY_9"); return new SupportBotTicketStore.Admission(doc, false); })
                .when(tickets).admit(any());
        service.raise(input(), actor, "user", new MockMultipartFile("file", new byte[]{1}));
        verify(tickets, times(2)).admit(any()); verify(media, times(1)).upload(any(), eq("support/ticket")); verify(chat, times(1)).createThreadSupport(anyMap());
    }
    @Test void unknownCommitIsNotBlindlyRetried() {
        var unknown = new com.mongodb.MongoException(91, "test-unknown-commit"); unknown.addLabel("TransientTransactionError"); unknown.addLabel("UnknownTransactionCommitResult");
        doThrow(unknown).when(tickets).admit(any());
        assertThrows(com.mongodb.MongoException.class, () -> service.raise(input(), actor, "user", null));
        verify(tickets, times(1)).admit(any()); verifyNoInteractions(chat, tracking);
    }
    @TestFactory Stream<DynamicTest> candidateMatchesActualCachedMongooseDefaultsAndNestedCasting() throws Exception {
        JsonNode samples = mapper.readTree(getClass().getResourceAsStream("/support-bot-node-735a12d.json")).get("ticketSchemas");
        return StreamSupport.stream(samples.spliterator(), false).map(sample -> DynamicTest.dynamicTest("schema " + sample.get("snapshot"), () -> {
            setup(); Map<String, Object> input = input(); input.put("checkSnapshot", mapper.convertValue(sample.get("snapshot"), Object.class));
            long before = System.currentTimeMillis(); var result = service.raise(input, actor, "user", null); long after = System.currentTimeMillis();
            Document actual = saved.get(); assertTrue(actual.get("_id") instanceof ObjectId);
            assertEquals(actual.getObjectId("_id").toHexString(), result.get("ticketId"));
            assertTrue(actual.getDate("createdAt").getTime() >= before && actual.getDate("createdAt").getTime() <= after);
            assertEquals(actual.get("createdAt"), actual.get("updatedAt"));
            ObjectNode encoded = mapper.valueToTree(actual), expected = (ObjectNode) sample.get("expected");
            // Only server-generated identity/time are normalized; every persisted field/type is compared.
            for (String field : List.of("_id", "createdAt", "updatedAt")) encoded.set(field, expected.get(field));
            JSONAssert.assertEquals(expected.toString(), encoded.toString(), JSONCompareMode.STRICT);
        }));
    }
}
