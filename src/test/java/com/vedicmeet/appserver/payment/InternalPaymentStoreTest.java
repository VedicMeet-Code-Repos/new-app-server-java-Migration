package com.vedicmeet.appserver.payment;

import com.mongodb.client.FindIterable;
import com.mongodb.client.ListIndexesIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Driver query inspection, not a claim that a mock exercised MongoDB transactions. */
class InternalPaymentStoreTest {
    @SuppressWarnings("unchecked") @ParameterizedTest @ValueSource(ints = {0, 1, 2})
    void orderLookupIsBoundedAndRejectsAmbiguity(int count) {
        MongoTemplate mongo = mock(MongoTemplate.class); MongoCollection<Document> collection = mock(MongoCollection.class);
        FindIterable<Document> iterable = mock(FindIterable.class);
        ListIndexesIterable<Document> indexes = mock(ListIndexesIterable.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(collection);
        when(collection.listIndexes()).thenReturn(indexes);
        when(indexes.into(anyList())).thenAnswer(call -> {
            List<Document> target = call.getArgument(0);
            target.add(new Document("key", new Document("orderId", 1)).append("unique", true));
            return target; // MongoIterable.into returns the caller-supplied collection, not a new list.
        });
        when(collection.find(any(Bson.class))).thenReturn(iterable); when(iterable.limit(2)).thenReturn(iterable);
        when(iterable.into(anyList())).thenAnswer(call -> {
            List<Document> rows = call.getArgument(0);
            for (int i = 0; i < count; i++) rows.add(new Document("_id", new ObjectId()).append("orderId", "O"));
            return rows;
        });
        InternalPaymentOrderReader reader = new InternalPaymentOrderReader(mongo);
        if (count == 1) assertEquals("O", reader.unique("O").get("orderId"));
        else assertThrows(InternalPaymentService.Rejected.class, () -> reader.unique("O"));
        verify(collection).find(new Document("orderId", "O")); verify(iterable).limit(2);
    }

    @SuppressWarnings("unchecked") @Test void missingPartialSparseCompoundAndNonUniqueIndexesFailClosedBeforeLookup() {
        MongoTemplate mongo = mock(MongoTemplate.class); MongoCollection<Document> collection = mock(MongoCollection.class);
        ListIndexesIterable<Document> indexes = mock(ListIndexesIterable.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(collection); when(collection.listIndexes()).thenReturn(indexes);
        for (Document index : List.of(new Document("key", new Document("_id", 1)),
                new Document("key", new Document("orderId", 1)),
                new Document("key", new Document("orderId", 1)).append("unique", true).append("sparse", true),
                new Document("key", new Document("orderId", 1)).append("unique", true).append("partialFilterExpression", new Document("status", "INITIATED")),
                new Document("key", new Document("orderId", 1).append("userId", 1)).append("unique", true))) {
            when(indexes.into(anyList())).thenAnswer(call -> {
                List<Document> target = call.getArgument(0); target.add(index); return target;
            });
            assertThrows(InternalPaymentService.Rejected.class, () -> new InternalPaymentOrderReader(mongo).unique("O"));
        }
        verify(collection, never()).find(any(Bson.class));
    }

    @SuppressWarnings("unchecked") @Test void verifiedMongoClaimUsesFinancialFilterAndReturnsUpdatedRow() {
        MongoTemplate mongo = mock(MongoTemplate.class); MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(collection);
        Document row = new Document("_id", new ObjectId()).append("userId", new ObjectId()).append("orderId", "O")
                .append("status", "INITIATED").append("coins", 84.75).append("paidAmount", "100.00");
        var authority = PaymentConfirmationSnapshot.capture(row);
        Document updated = new Document(row).append("status", "COMPLETED");
        when(collection.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class))).thenReturn(updated);
        var store = new PaymentConfirmStore.Mongo(mongo, mock(WalletService.class), mock(RechargeCouponRewardService.class));
        assertSame(updated, store.atomicCompleteVerified(authority, "P", true, false));
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class), update = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<FindOneAndUpdateOptions> options = ArgumentCaptor.forClass(FindOneAndUpdateOptions.class);
        verify(collection).findOneAndUpdate(filter.capture(), update.capture(), options.capture());
        assertEquals(authority.claimFilter(), filter.getValue()); assertEquals(ReturnDocument.AFTER, options.getValue().getReturnDocument());
        assertEquals(new Document("$set", new Document("paymentId", "P").append("status", "COMPLETED")
                .append("metaEventFired", true).append("eventQueuedFired", false)), update.getValue());
    }
}
