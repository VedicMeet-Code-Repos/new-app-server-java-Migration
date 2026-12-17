package com.vedicmeet.appserver.realtime;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class LiveEventOwnershipTest {
    MongoTemplate mongo;MongoCollection<Document> collection;LiveEventStore store;
    @BeforeEach @SuppressWarnings("unchecked") void setUp(){
        mongo=mock(MongoTemplate.class);collection=mock(MongoCollection.class);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(collection);
        store=new LiveEventStore(mongo);
    }
    @Test void specificProgressClaimPersistsJavaOwnerAndAttemptAtomically(){store.claimProgress("R");assertOwnedClaim();}
    @Test void nextProgressClaimAlsoPersistsJavaOwnerAndAttemptAtomically(){store.claimNext("C","E");assertOwnedClaim();}
    private void assertOwnedClaim(){
        var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(collection).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));
        Document f=(Document)filter.getValue(),set=((Document)update.getValue()).get("$set",Document.class);
        assertEquals("waiting",f.get("status"));assertEquals("live_event",f.get("used_for"));assertTrue(f.containsKey("session_info.callOwner"));
        assertEquals("java",set.get("session_info.callOwner"));assertDoesNotThrow(()->UUID.fromString(set.getString("session_info.callAttemptId")));
        assertEquals("progress",set.get("status"));
    }
    @Test void failedArmingCanRevertOnlyItsOwnAttempt(){
        store.revertProgress("R","runtime failed","A");var filter=ArgumentCaptor.forClass(Bson.class);
        verify(collection).updateOne(filter.capture(),any(Bson.class));Document f=(Document)filter.getValue();
        assertEquals("java",f.get("session_info.callOwner"));assertEquals("A",f.get("session_info.callAttemptId"));assertEquals("progress",f.get("status"));
    }
    @Test void unfencedRollbackIsRejectedRatherThanMutatingAnotherAttempt(){
        assertThrows(IllegalStateException.class,()->store.revertProgress("R","runtime failed"));verifyNoInteractions(collection);
        assertThrows(IllegalArgumentException.class,()->store.revertProgress("R","runtime failed",null));verifyNoInteractions(collection);
    }
}
