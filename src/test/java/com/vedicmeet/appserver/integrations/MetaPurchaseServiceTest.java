package com.vedicmeet.appserver.integrations;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Contract/shape tests for {@link MetaPurchaseService} — POST /v1/meta/purchase-event
 * (rest-apis/index.js L170-305). Exercises the pre-DB validation branches (no datastore)
 * plus the documented ObjectId-cast quirk and the early transaction-state branches.
 */
class MetaPurchaseServiceTest {

    private final MetaConversionsClient meta = mock(MetaConversionsClient.class);

    @Test
    void blankTransactionIdFailsWithoutTouchingMongo() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MetaPurchaseService service = new MetaPurchaseService(mongo, meta);

        MetaPurchaseService.Result result = service.firePurchaseEvent("");

        assertFalse(result.success());
        assertEquals("Transaction ID is required", result.message());
        assertNull(result.data());
        verifyNoInteractions(mongo);
        verifyNoInteractions(meta);
    }

    @Test
    void nullTransactionIdFailsWithoutTouchingMongo() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MetaPurchaseService service = new MetaPurchaseService(mongo, meta);

        MetaPurchaseService.Result result = service.firePurchaseEvent(null);

        assertFalse(result.success());
        assertEquals("Transaction ID is required", result.message());
        verifyNoInteractions(mongo);
    }

    @Test
    void nonObjectIdTransactionIdHitsNodeCastErrorQuirk() {
        // Node's findOne({$or:[{orderId},{_id}]}) casts the _id branch; a non-ObjectId id throws a
        // CastError that Node's catch converts to 'Internal server error'. Preserved verbatim, so a
        // plain business order id (not 24-hex) returns 'Internal server error' and never queries.
        MongoTemplate mongo = mock(MongoTemplate.class);
        MetaPurchaseService service = new MetaPurchaseService(mongo, meta);

        MetaPurchaseService.Result result = service.firePurchaseEvent("order_ABC123");

        assertFalse(result.success());
        assertEquals("Internal server error", result.message());
        verifyNoInteractions(mongo);
    }

    @Test
    void missingTransactionReturnsNotFound() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> tx = collection(mongo, Collections.TRANSACTIONS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(tx.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(null);
        MetaPurchaseService service = new MetaPurchaseService(mongo, meta);

        MetaPurchaseService.Result result = service.firePurchaseEvent(new ObjectId().toHexString());

        assertFalse(result.success());
        assertEquals("Transaction not found", result.message());
        verifyNoInteractions(meta);
    }

    @Test
    void incompleteTransactionIsRejected() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> tx = collection(mongo, Collections.TRANSACTIONS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(tx.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(new Document("_id", new ObjectId()).append("status", "PENDING"));
        MetaPurchaseService service = new MetaPurchaseService(mongo, meta);

        MetaPurchaseService.Result result = service.firePurchaseEvent(new ObjectId().toHexString());

        assertFalse(result.success());
        assertEquals("Transaction is not completed", result.message());
        verifyNoInteractions(meta);
    }

    @SuppressWarnings("unchecked")
    private static MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }
}
