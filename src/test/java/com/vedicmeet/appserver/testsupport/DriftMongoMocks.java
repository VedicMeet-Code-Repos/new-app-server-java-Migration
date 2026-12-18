package com.vedicmeet.appserver.testsupport;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Collection;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Small Mockito helpers for the Node-drift service tests (no Mongo connection is ever made). */
public final class DriftMongoMocks {
    private DriftMongoMocks() {}

    @SuppressWarnings("unchecked")
    public static MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(collection);
        return collection;
    }

    /** A FindIterable that answers sort/skip/limit/projection with itself and first()/into() with the rows. */
    @SuppressWarnings("unchecked")
    public static FindIterable<Document> find(List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.skip(anyInt())).thenReturn(find);
        when(find.limit(anyInt())).thenReturn(find);
        when(find.projection(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            ((Collection<Document>) inv.getArgument(0)).addAll(rows);
            return inv.getArgument(0);
        }).when(find).into(any());
        return find;
    }

    @SuppressWarnings("unchecked")
    public static AggregateIterable<Document> aggregate(List<Document> rows) {
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        when(aggregate.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            ((Collection<Document>) inv.getArgument(0)).addAll(rows);
            return inv.getArgument(0);
        }).when(aggregate).into(any());
        return aggregate;
    }
}
