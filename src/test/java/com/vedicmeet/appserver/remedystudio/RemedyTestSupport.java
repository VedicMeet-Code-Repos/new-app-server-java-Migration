package com.vedicmeet.appserver.remedystudio;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A RemedyStudioStore mock whose c(name) hands out one MongoCollection mock per collection. */
final class RemedyTestSupport {
    final RemedyStudioStore store = mock(RemedyStudioStore.class);
    final Map<String, MongoCollection<Document>> collections = new HashMap<>();

    @SuppressWarnings("unchecked")
    RemedyTestSupport() {
        when(store.c(anyString())).thenAnswer(inv -> collections.computeIfAbsent(inv.getArgument(0),
                name -> (MongoCollection<Document>) mock(MongoCollection.class)));
    }

    MongoCollection<Document> col(String name) {
        return store.c(name);
    }

    static UpdateResult modified(long count) {
        return UpdateResult.acknowledged(count, count, null);
    }
}
