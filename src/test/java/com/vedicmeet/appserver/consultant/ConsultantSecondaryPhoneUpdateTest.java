package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests for the phone_update port — {@link ConsultantMobileWriteService#updateSecondaryPhoneNumber}
 * (consultant-service.js:806). Covers the required-mobile guard, the NUMBER_IS_PRIMARY guard, and the
 * faithful {@code $set} shape (including the Node field-name typo {@code secondaryuMobileVerify}).
 */
class ConsultantSecondaryPhoneUpdateTest {

    private static ConsultantMobileWriteService service(MongoTemplate mongo) {
        return new ConsultantMobileWriteService(mongo, mock(CallIntegrationOutboxService.class), 60);
    }

    @Test
    void blankMobileIsRejectedBeforeTouchingMongo() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        ConsultantMobileWriteService service = service(mongo);
        Document actor = new Document("_id", new ObjectId());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.updateSecondaryPhoneNumber(actor, "", null));

        assertEquals("mobile is required", ex.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void primaryNumberIsRejected() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(new Document("_id", new ObjectId()).append("mobile", "9998887777"));
        ConsultantMobileWriteService service = service(mongo);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.updateSecondaryPhoneNumber(new Document("_id", new ObjectId()), "9998887777", "+91"));

        assertEquals("Try other than primary number", ex.getMessage());
    }

    @Test
    void secondaryPhoneIsPersistedWithNodeFieldShape() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(null);
        Document updated = new Document("secondaryMobile", "9998887777").append("secondaryuMobileVerify", true);
        when(coll.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(updated);
        ConsultantMobileWriteService service = service(mongo);

        Document result = service.updateSecondaryPhoneNumber(new Document("_id", new ObjectId()), "9998887777", null);

        assertSame(updated, result);
        ArgumentCaptor<Document> update = ArgumentCaptor.forClass(Document.class);
        verify(coll).findOneAndUpdate(any(Bson.class), update.capture(), any(FindOneAndUpdateOptions.class));
        Document set = (Document) update.getValue().get("$set");
        assertEquals("9998887777", set.get("secondaryMobile"));
        assertEquals(Boolean.TRUE, set.get("secondaryuMobileVerify"));
        // countryCode was null -> Mongoose would strip undefined, so the key must be omitted.
        assertFalse(set.containsKey("secondaryMobileCountryCode"));
    }

    @Test
    void countryCodeIsWrittenWhenProvided() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.CONSULTANTS);
        FindIterable<Document> find = mock(FindIterable.class);
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(null);
        when(coll.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(new Document());
        ConsultantMobileWriteService service = service(mongo);

        service.updateSecondaryPhoneNumber(new Document("_id", new ObjectId()), "9998887777", "+91");

        ArgumentCaptor<Document> update = ArgumentCaptor.forClass(Document.class);
        verify(coll).findOneAndUpdate(any(Bson.class), update.capture(), any(FindOneAndUpdateOptions.class));
        Document set = (Document) update.getValue().get("$set");
        assertTrue(set.containsKey("secondaryMobileCountryCode"));
        assertEquals("+91", set.get("secondaryMobileCountryCode"));
    }

    @SuppressWarnings("unchecked")
    private static MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }
}
