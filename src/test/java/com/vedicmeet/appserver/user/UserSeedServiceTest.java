package com.vedicmeet.appserver.user;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserSeedServiceTest {

    @Test
    void getSeedDataReturnsStoredDataPayload() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        stub(mongo, new Document("for", "home").append("data", new Document("banner", "x")));
        Object out = new UserSeedService(mongo).getSeedData("home");
        assertEquals(new Document("banner", "x"), out);
    }

    @Test
    void getSeedDataNormalizesFixedSessionAlias() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.SEED_MASTERS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.first()).thenReturn(new Document("data", "ok"));
        when(coll.find(any(Document.class))).thenReturn(find);

        new UserSeedService(mongo).getSeedData("fixed-sessions");

        ArgumentCaptor<Document> query = ArgumentCaptor.forClass(Document.class);
        verify(coll).find(query.capture());
        assertEquals("fixed_session", query.getValue().getString("for"));
    }

    @Test
    void getSeedDataThrowsNoDataFoundWhenAbsent() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        stub(mongo, null);
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> new UserSeedService(mongo).getSeedData("missing"));
        assertEquals("No data found", ex.getMessage());
    }

    @Test
    void messagesReturnsDataPayload() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        stub(mongo, new Document("for", "seed-messages").append("data", new Document("hi", "there")));
        assertEquals(new Document("hi", "there"), new UserSeedService(mongo).messages());
    }

    @Test
    void messagesReturnsNullWhenNoDoc() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        stub(mongo, null);
        assertNull(new UserSeedService(mongo).messages());
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private void stub(MongoTemplate mongo, Document first) {
        MongoCollection<Document> coll = collection(mongo, Collections.SEED_MASTERS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.first()).thenReturn(first);
        when(coll.find(any(Document.class))).thenReturn(find);
    }
}
