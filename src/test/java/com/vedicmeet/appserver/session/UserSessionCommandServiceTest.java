package com.vedicmeet.appserver.session;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.media.LiveKitProvider;
import com.vedicmeet.appserver.media.MediaUploadService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserSessionCommandServiceTest {

    private MongoTemplate mongo;
    private CallIntegrationOutboxService outbox;
    private LiveKitProvider liveKit;
    private UserSessionCommandService service;
    private Document actor;

    @BeforeEach
    void setup() {
        mongo = mock(MongoTemplate.class);
        outbox = mock(CallIntegrationOutboxService.class);
        liveKit = mock(LiveKitProvider.class);
        service = new UserSessionCommandService(mongo, outbox, liveKit, mock(MediaUploadService.class));
        actor = new Document("_id", new ObjectId()).append("name", "Test User");
    }

    @Test
    void blockHistoryUsesActorOwnedAtomicUpdate() {
        MongoCollection<Document> waitlists = collection(Collections.WAITLISTS, null);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class),
                any(FindOneAndUpdateOptions.class))).thenReturn(new Document("status", "completed"));
        String waitlistId = new ObjectId().toHexString();

        service.setConsultantHistoryAccess(actor,
                Map.of("waitlistId", waitlistId, "canConsultantAccessHistory", false));

        verify(waitlists).findOneAndUpdate(argThat(filter -> filter instanceof Document d && d.toJson()
                        .contains(actor.getObjectId("_id").toHexString())), any(Bson.class),
                any(FindOneAndUpdateOptions.class));
    }

    @Test
    void existingDailyQueryReturnsTheNodeBusinessError() {
        collection(Collections.WAITLISTS, new Document("_id", new ObjectId()));
        assertThrows(UserSessionCommandService.DailyQueryLimitException.class,
                () -> service.createQuickQuery(actor, Map.of("queryText", "Career?", "requestForm", validForm())));
        verifyNoInteractions(outbox);
    }

    @Test
    void emptyQuickQueryIsRejectedBeforeDatabaseAccess() {
        assertEquals("Query is required", assertThrows(IllegalArgumentException.class,
                () -> service.createQuickQuery(actor, Map.of("queryText", "  "))).getMessage());
        verifyNoInteractions(mongo, outbox);
    }

    @Test
    void quickQueryMustBeAStringShorterThanSixtyTrimmedCharacters() {
        assertEquals("Query must be less than 60 characters", assertThrows(IllegalArgumentException.class,
                () -> service.createQuickQuery(actor, Map.of("queryText", "x".repeat(60)))).getMessage());
        assertEquals("Query is required", assertThrows(IllegalArgumentException.class,
                () -> service.createQuickQuery(actor, Map.of("queryText", 123))).getMessage());
        verifyNoInteractions(mongo, outbox);
    }

    private static Map<String, Object> validForm() {
        return new java.util.LinkedHashMap<>(Map.of("firstName", " Asha ", "gender", "female",
                "dateOfBirth", "05/03/1990", "timeOfBirth", "10:30", "placeOfBirth", "Pune",
                "maritalStatus", "single", "extra", "kept"));
    }

    private static UserSessionCommandService.QuickQueryRejectedException rejected(Runnable call) {
        return assertThrows(UserSessionCommandService.QuickQueryRejectedException.class, call::run);
    }

    @Test
    void missingUserSessionIsInvalidUserAndTextErrorsCarryTheirNodeCode() {
        assertEquals("INVALID_USER", rejected(() -> service.createQuickQuery(null,
                Map.of("queryText", "Career?"))).code());
        var empty = rejected(() -> service.createQuickQuery(actor, Map.of("queryText", "  ")));
        assertEquals("INVALID_QUERY_TEXT", empty.code());
        var tooLong = rejected(() -> service.createQuickQuery(actor, Map.of("queryText", "x".repeat(60))));
        assertEquals("INVALID_QUERY_TEXT", tooLong.code());
    }

    @Test
    void requestFormIsRequiredAndEachFieldHasItsNodeMessage() {
        var missing = rejected(() -> service.createQuickQuery(actor, Map.of("queryText", "Career?")));
        assertEquals("INVALID_REQUEST_FORM", missing.code());
        assertEquals("Request form details are required.", missing.getMessage());

        String[][] cases = {
                {"firstName", "First name is required in request form."},
                {"gender", "Gender is required in request form."},
                {"dateOfBirth", "Valid date of birth is required in request form."},
                {"timeOfBirth", "Time of birth is required in request form."},
                {"placeOfBirth", "Place of birth is required in request form."},
                {"maritalStatus", "Marital status is required in request form."}};
        for (String[] row : cases) {
            Map<String, Object> form = validForm();
            form.put(row[0], "   ");
            var error = rejected(() -> service.createQuickQuery(actor, Map.of("queryText", "Career?", "requestForm", form)));
            assertEquals("INVALID_REQUEST_FORM", error.code());
            assertEquals(row[1], error.getMessage());
        }
        verifyNoInteractions(mongo, outbox);
    }

    @Test
    void dateOfBirthIsNormalisedToIsoLikeNode() {
        assertEquals("1990-03-05", QuickQueryRequestForm.normalizeDateOfBirth("05/03/1990"));
        assertEquals("1990-03-05", QuickQueryRequestForm.normalizeDateOfBirth("05-03-1990"));
        assertEquals("1990-03-05", QuickQueryRequestForm.normalizeDateOfBirth("1990-03-05T00:00:00.000Z"));
        assertEquals("1990-03-05", QuickQueryRequestForm.normalizeDateOfBirth(" 1990-03-05 "));
        assertEquals("1990-03-05", QuickQueryRequestForm.normalizeDateOfBirth("March 5, 1990"));
        assertEquals("", QuickQueryRequestForm.normalizeDateOfBirth("not a date"));
        assertEquals("", QuickQueryRequestForm.normalizeDateOfBirth(19900305));
    }

    @Test
    @SuppressWarnings("unchecked")
    void createdQueryStoresTheNormalisedFormAndTheNodeCreationLog() {
        MongoCollection<Document> waitlists = collection(Collections.WAITLISTS, null);
        MongoCollection<Document> claims = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.JAVA_BOOKING_CLAIMS)).thenReturn(claims);
        when(claims.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenAnswer(invocation -> new Document("token", ((Document) ((Document) invocation.getArgument(1))
                        .get("$setOnInsert")).getString("token")));

        UserSessionCommandService.QuickQueryResult result = service.createQuickQuery(actor,
                Map.of("queryText", " Career? ", "requestForm", validForm()));

        org.mockito.ArgumentCaptor<Document> saved = org.mockito.ArgumentCaptor.forClass(Document.class);
        verify(waitlists).insertOne(saved.capture());
        Document form = (Document) saved.getValue().get("request_form");
        assertEquals("Asha", form.getString("firstName"));
        assertEquals("1990-03-05", form.getString("dateOfBirth"));
        assertEquals("Career?", form.getString("concern"));
        assertEquals("kept", form.getString("extra"));
        assertEquals(5, ((Document) saved.getValue().get("session_info")).get("messageLimit"));
        java.util.List<?> logs = (java.util.List<?>) saved.getValue().get("logs");
        assertEquals(1, logs.size());
        Document log = (Document) logs.get(0);
        assertEquals("query created by user", log.getString("callStatus"));
        assertEquals(actor.getObjectId("_id").toHexString(), log.getString("userId"));
        assertEquals("Test User", log.getString("userName"));
        assertEquals("pending", result.status());
        verify(outbox).enqueue(startsWith("USER_QUERY_CREATED:"), eq("USER_QUERY_CREATED"), any(Document.class));
    }

    @Test
    void liveKitTokenDefaultsIdentityAndScopesProvidedWaitlistToUser() {
        MongoCollection<Document> waitlists = collection(Collections.WAITLISTS,
                new Document("_id", new ObjectId()));
        when(liveKit.participantToken(anyString(), anyString(), eq(true)))
                .thenReturn(Map.of("token", "TOKEN"));
        String waitlistId = new ObjectId().toHexString();

        assertEquals("TOKEN", service.generateLiveKitToken(actor,
                Map.of("waitlistId", waitlistId)).get("token"));
        verify(waitlists).find(org.mockito.ArgumentMatchers.<Bson>argThat(filter ->
                filter instanceof Document d && d.toJson()
                        .contains(actor.getObjectId("_id").toHexString())));
        verify(liveKit).participantToken(startsWith("room_"), eq(actor.getObjectId("_id").toHexString()), eq(true));
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(String name, Document first) {
        MongoCollection<Document> collection = mock(MongoCollection.class);
        FindIterable<Document> result = mock(FindIterable.class);
        when(result.first()).thenReturn(first);
        when(result.projection(any(Bson.class))).thenReturn(result);
        when(collection.find(any(Bson.class))).thenReturn(result);
        when(mongo.getCollection(name)).thenReturn(collection);
        return collection;
    }
}
