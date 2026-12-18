package com.vedicmeet.appserver.config;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Node 4820311: courier = masters.systemAudioUsage || "exotel". */
class AudioCourierResolverTest {
    @SuppressWarnings("unchecked")
    private MongoTemplate masters(Document master) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        FindIterable<Document> find = mock(FindIterable.class);
        when(mongo.getCollection("masters")).thenReturn(collection);
        when(collection.find()).thenReturn(find);
        when(find.projection(any())).thenReturn(find);
        when(find.first()).thenReturn(master);
        return mongo;
    }

    @Test void masterValueWins() {
        assertEquals("livekit", new AudioCourierResolver(masters(new Document("systemAudioUsage", "livekit")), "exotel").current());
    }

    @Test void missingMasterOrFieldDefaultsToExotel() {
        assertEquals("exotel", new AudioCourierResolver(masters(null), "").current());
        assertEquals("exotel", new AudioCourierResolver(masters(new Document()), null).current());
        assertEquals("exotel", new AudioCourierResolver(masters(new Document("systemAudioUsage", "  ")), "").current());
    }

    @Test void legacyEnvIsOnlyAFallbackForABlankMasterField() {
        assertEquals("livekit", new AudioCourierResolver(masters(new Document()), "livekit").current());
        assertEquals("exotel", new AudioCourierResolver(masters(new Document("systemAudioUsage", "exotel")), "livekit").current());
    }

    @Test void databaseFailureFallsBackInsteadOfBreakingBookingOrCalls() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.getCollection("masters")).thenThrow(new IllegalStateException("down"));
        assertEquals("exotel", new AudioCourierResolver(mongo, "").current());
    }

    @Test void fixedResolverKeepsBlankBlank() {
        assertEquals("", AudioCourierResolver.fixed("").current());
        assertEquals("livekit", AudioCourierResolver.fixed("livekit").current());
    }
}
