package com.vedicmeet.appserver.config;

import com.mongodb.ClientSessionOptions;
import com.mongodb.client.ClientSession;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Checks real Spring 4.3.x transaction/session dispatch; it is not a database rollback test. */
class MongoTransactionParticipationTest {
    @Test
    @SuppressWarnings("unchecked")
    void nativeCollectionWritesWithinTransactionReceiveTheBoundClientSession() {
        MongoClient client = mock(MongoClient.class);
        ClientSession session = mock(ClientSession.class);
        when(session.getServerSession()).thenReturn(mock(com.mongodb.session.ServerSession.class));
        MongoDatabase database = mock(MongoDatabase.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(client.getDatabase("audit_test")).thenReturn(database);
        when(client.startSession(any(ClientSessionOptions.class))).thenReturn(session);
        when(session.hasActiveTransaction()).thenReturn(true);
        when(database.getCollection("waitlists", Document.class)).thenReturn(collection);
        var factory = new SimpleMongoClientDatabaseFactory(client, "audit_test");
        var template = new MongoTemplate(factory);
        Document row = new Document("_id", "fake-waitlist");
        new TransactionTemplate(new MongoTransactionManager(factory)).executeWithoutResult(status ->
                template.getCollection("waitlists").insertOne(row));
        verify(collection).insertOne(eq(session), eq(row));
        verify(session).commitTransaction();
        verify(session).close();
    }
}
