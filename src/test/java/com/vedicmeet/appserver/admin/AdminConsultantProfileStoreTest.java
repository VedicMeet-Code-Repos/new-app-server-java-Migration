package com.vedicmeet.appserver.admin;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.auth.repository.AuthRepository;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminConsultantProfileStoreTest {
    private MongoCollection<Document> consultants, claims;
    private AuthRepository identities;
    private AdminConsultantProfileStore store;
    private Document before;
    private boolean duplicate;
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class); consultants = mock(MongoCollection.class); claims = mock(MongoCollection.class); identities = mock(AuthRepository.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.JAVA_CONSULTANT_PROFILE_CLAIMS)).thenReturn(claims);
        before = new Document("_id", new ObjectId()).append("wallet", 500).append("price", new Document("default", 20).append("platformShare", 60))
                .append("details", new Document("email", "old@example.com").append("state", "State"));
        when(consultants.find(any(Bson.class))).thenAnswer(args -> {
            FindIterable<Document> result = mock(FindIterable.class);
            Document query = (Document) args.getArgument(0);
            when(result.first()).thenReturn(query.get("_id") instanceof ObjectId ? before : duplicate ? before : null);
            return result;
        });
        when(consultants.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class))).thenReturn(before);
        when(identities.nextConsultantId()).thenReturn("26NOV7"); when(identities.generateReferCode(4)).thenReturn("FAKE01");
        store = new AdminConsultantProfileStore(mongo, identities);
    }
    @Test void createFencesBeforeUniquenessChecksThenCreatesWalletAndBoost() {
        Document result = store.create(Map.of("email", "test@example.com", "userName", "TestProfile"), null, new Date());
        var ordered = inOrder(claims, consultants, identities);
        ordered.verify(claims).updateOne(any(Bson.class), any(Bson.class), any(com.mongodb.client.model.UpdateOptions.class));
        ordered.verify(consultants).find(new Document("details.email", "test@example.com").append("isDeleted", false));
        verify(consultants).insertOne(result);
        verify(identities).createWalletForConsultant(result.getObjectId("_id"));
        verify(identities).createConsultantBoost(result.getObjectId("_id"));
        assertEquals(0, result.get("wallet")); assertEquals(false, result.get("isAdminVerify"));
    }
    @Test void duplicateEmailCreatesNeitherAccountNorWallet() {
        duplicate = true;
        assertThrows(IllegalArgumentException.class, () -> store.create(Map.of("email", "test@example.com"), null, new Date()));
        verify(consultants, never()).insertOne(any(Document.class)); verify(identities, never()).createWalletForConsultant(any());
    }
    @Test void updateOnlySetsEditedNestedFieldsAndNeverWalletOrPlatformShare() {
        store.update(Map.of("consultantId", before.getObjectId("_id").toHexString(), "email", "new@example.com", "price", 30), null, null);
        ArgumentCaptor<Bson> capture = ArgumentCaptor.forClass(Bson.class);
        verify(consultants).findOneAndUpdate(any(Bson.class), capture.capture(), any(FindOneAndUpdateOptions.class));
        Document set = ((Document) capture.getValue()).get("$set", Document.class);
        assertEquals("new@example.com", set.get("details.email")); assertEquals(30, set.get("price.default"));
        assertFalse(set.containsKey("wallet")); assertFalse(set.containsKey("details")); assertFalse(set.containsKey("details.state"));
        assertFalse(set.containsKey("price.platformShare")); assertFalse(set.containsKey("price"));
    }
    @Test void updateDuplicateChecksExcludeSelfAndUseDottedIdentityPaths() {
        store.preflight(Map.of("email", "new@example.com", "mobile", "9000000001"), before.getObjectId("_id"), false);
        verify(consultants).find(new Document("details.phone", "9000000001").append("isDeleted", false).append("_id", new Document("$ne", before.get("_id"))));
        verify(consultants).find(new Document("details.email", "new@example.com").append("isDeleted", false).append("_id", new Document("$ne", before.get("_id"))));
    }
    @Test void directRepositoryMassAssignmentCannotBypassTheValidator() {
        assertThrows(com.vedicmeet.appserver.web.ValidationException.class, () -> store.update(Map.of("consultantId", before.getObjectId("_id").toHexString(), "wallet", 9999), null, null));
        verifyNoInteractions(claims);
    }
}
