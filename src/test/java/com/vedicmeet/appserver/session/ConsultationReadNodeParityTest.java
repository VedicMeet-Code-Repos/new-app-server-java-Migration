package com.vedicmeet.appserver.session;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.support.ChatServerClient;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class ConsultationReadNodeParityTest {
    @Test
    void quickQueryWithNoConsultantBuildsNullableAggregationAndReturnsNodeEnvelope() {
        Fixture fixture = fixture(List.of(new Document("_id", "Q").append("consultant_id", null)
                .append("status", "completed")));
        Map<String, Object> response = fixture.service.todayQuickQuery("U", "2026-11-12");
        assertEquals("completed", response.get("status")); // Node keeps a truthy status on unassigned rows.
        assertEquals(response.get("status"), ((Document) response.get("waitlist")).get("status"));
        verify(fixture.collection).aggregate(anyList());
    }

    @ParameterizedTest
    @CsvSource(value = {"C,waiting,completed", "C,missed,completed", "'',waiting,waiting",
            "'',,pending", "'',completed,completed"})
    void quickQueryStatusMatchesCurrentNode(String consultantId, String stored, String expected) {
        Fixture fixture = fixture(List.of(new Document("_id", "Q")
                .append("consultant_id", consultantId).append("status", stored)));
        Map<String, Object> response = fixture.service.todayQuickQuery("U", "2026-11-12");
        assertEquals(expected, response.get("status"));
        assertEquals(expected, ((Document) response.get("waitlist")).get("status"));
    }

    @Test
    void absentDailyQueryIsNullRatherThanAnEmptySuccess() {
        assertNull(fixture(List.of()).service.todayQuickQuery("U", "2026-11-12"));
    }

    @Test
    void databaseFailureIsNotSilentlyConvertedIntoMissingQuery() {
        Fixture fixture = fixture(List.of());
        when(fixture.collection.aggregate(anyList())).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class, () -> fixture.service.todayQuickQuery("U", "2026-11-12"));
    }

    @ParameterizedTest
    @CsvSource({"exotel,chat,call", " ExOtEl ,chat,call", "livekit,chat,chat", "exotel,audio,audio"})
    void historyDisplaysExotelAsCallWithoutChangingOtherModes(String courier, String stored, String expected) {
        Document session = new Document("callModeCourier", courier).append("mode", stored);
        Fixture fixture = fixture(List.of(new Document("_id", "R").append("session_info", session)));
        assertEquals(expected, fixture.service.waitlistHistory("U").get(0)
                .get("session_info", Document.class).get("mode"));
        verify(fixture.collection, never()).updateOne(any(org.bson.conversions.Bson.class),
                any(org.bson.conversions.Bson.class));
    }

    @SuppressWarnings("unchecked")
    private Fixture fixture(List<Document> rows) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        AggregateIterable<Document> result = mock(AggregateIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(collection);
        when(collection.aggregate(anyList())).thenReturn(result);
        when(result.into(anyList())).thenAnswer(invocation -> {
            List<Document> output = invocation.getArgument(0);
            output.addAll(rows);
            return output;
        });
        return new Fixture(new UserSessionReadService(mongo,
                new AppConstants("fake-bucket", "ap-south-1"), mock(ChatServerClient.class)), collection);
    }

    private record Fixture(UserSessionReadService service, MongoCollection<Document> collection) {}
}
