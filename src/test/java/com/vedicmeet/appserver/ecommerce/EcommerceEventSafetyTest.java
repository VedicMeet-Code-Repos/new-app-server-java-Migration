package com.vedicmeet.appserver.ecommerce;

import com.mongodb.client.*;
import com.mongodb.client.result.InsertOneResult;
import org.bson.*;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class EcommerceEventSafetyTest {
    @Test void aUniqueEventIndexCannotMasqueradeAsTheNonUniqueSourceContract(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> collection=mock(MongoCollection.class);ListIndexesIterable<Document> indexes=mock(ListIndexesIterable.class);
        when(mongo.getCollection("ecommerce_events")).thenReturn(collection);when(collection.listIndexes()).thenReturn(indexes);
        when(indexes.iterator()).thenAnswer(i->{List<Document> values=new ArrayList<>();for(String key:List.of("userId","eventType","productId"))values.add(new Document("key",new Document(key,1).append("createdAt",-1)).append("unique",true));Iterator<Document> it=values.iterator();MongoCursor<Document> cursor=mock(MongoCursor.class);when(cursor.hasNext()).thenAnswer(x->it.hasNext());when(cursor.next()).thenAnswer(x->it.next());return cursor;});
        assertThrows(EcommerceValues.Rejected.class,()->new EcommerceEventStore(mongo).verifyIndexes());
    }
    final Date now=Date.from(Instant.parse("2026-11-16T08:00:00Z"));
    final EcommerceEventStore store=mock(EcommerceEventStore.class);
    EcommerceEventService service(boolean enabled,boolean approved,String owner){return new EcommerceEventService(store,new EcommerceAdminModels(""),enabled,approved,owner,Clock.fixed(now.toInstant(),ZoneOffset.UTC));}
    @Test void everyMissingActivationProofBlocksBeforeAnyDatabaseWork(){for(var s:List.of(service(false,true,"java"),service(true,false,"java"),service(true,true,"node"),service(true,true,"JAVA"),service(true,true,""))){assertThrows(EcommerceValues.Rejected.class,()->s.track(Map.of(),null,null,null));}verifyNoInteractions(store);}
    @Test void defaultOffStartupDoesNotTouchMongo(){service(false,false,"").activation();verifyNoInteractions(store);}
    @Test void activatingRequiresExistingReviewedCollectionAndIndexes(){service(true,true,"java").activation();verify(store).verifyNamespace();verify(store).verifyIndexes();}
    @Test void guestCannotForgeBodyIdentity(){var value=service(true,true,"java").track(Map.of("userId",new ObjectId().toHexString()),null,null,null);assertNull(value.get("userId"));verify(store).insert(argThat(d->d.get("userId")==null));}
    @Test void nestedCredentialKeysNeverReachNativeStorageOrResponse(){
        Map<String,Object> metadata=Map.of("safe","campaign","access_token","synthetic-private","nested",List.of(Map.of("Authorization","synthetic-private","api-key","synthetic-private","count",1)));
        var value=service(true,true,"java").track(Map.of("metadata",metadata),null,null,null);
        String text=value.toString();assertFalse(text.contains("synthetic-private"));assertTrue(text.contains("campaign"));verify(store).insert(argThat(d->!d.toString().contains("synthetic-private")));
    }
    @Test void oversizedJsonIsRejectedBeforeDatabase(){assertThrows(EcommerceValues.Rejected.class,()->service(true,true,"java").track(Map.of("metadata","x".repeat(65537)),null,null,null));verifyNoInteractions(store);}
    @Test void utf8BytesRatherThanCharactersEnforcePayloadBound(){assertThrows(EcommerceValues.Rejected.class,()->service(true,true,"java").track(Map.of("metadata","अ".repeat(22000)),null,null,null));verifyNoInteractions(store);}
    @Test void excessivelyDeepOrWideMetadataIsRejected(){Object nested="leaf";for(int i=0;i<15;i++)nested=Map.of("next",nested);Object deep=nested;assertThrows(EcommerceValues.Rejected.class,()->service(true,true,"java").track(Map.of("metadata",deep),null,null,null));assertThrows(EcommerceValues.Rejected.class,()->service(true,true,"java").track(Map.of("metadata",Collections.nCopies(2050,1)),null,null,null));verifyNoInteractions(store);}
    @Test void operatorAndDottedMetadataKeysAreNotAccepted(){for(String key:List.of("$where","a.b","bad\0key"))assertThrows(EcommerceValues.Rejected.class,()->service(true,true,"java").track(Map.of("metadata",Map.of(key,"x")),null,null,null));verifyNoInteractions(store);}
    @Test void eachSeparateEventGetsOneNewNativeInsertNotBusinessIdempotency(){var s=service(true,true,"java");var a=s.track(Map.of(),null,null,null);var b=s.track(Map.of(),null,null,null);assertNotEquals(a.get("_id"),b.get("_id"));verify(store,times(2)).insert(any());}
    @Test void ambiguousInsertIsNeverAutomaticallyReplayed(){doThrow(new IllegalStateException("synthetic unknown acknowledgement")).when(store).insert(any());assertThrows(RuntimeException.class,()->service(true,true,"java").track(Map.of(),null,null,null));verify(store,times(1)).insert(any());}
    @Test void emptyObjectsAreMinimizedWithoutDeletingNullOrEmptyArrays(){var value=service(true,true,"java").track(Map.of("metadata",Map.of("empty",Map.of(),"array",List.of(),"nested",Map.of("keep",1))),null,null,null);assertEquals(Map.of("array",List.of(),"nested",Map.of("keep",1)),value.get("metadata"));assertNull(value.get("userId"));}
    @Test void fieldLimitsDoNotSilentlyTruncate(){assertThrows(EcommerceValues.Rejected.class,()->service(true,true,"java").track(Map.of("eventType","x".repeat(129)),null,null,null));verifyNoInteractions(store);}
    @Test void noAdditionalNamespaceIsAccessedByNativeInsert(){MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> collection=mock(MongoCollection.class);when(mongo.getCollection("ecommerce_events")).thenReturn(collection);Document row=new Document("_id",new ObjectId());new EcommerceEventStore(mongo).insert(row);verify(collection).insertOne(same(row));verify(mongo).getCollection("ecommerce_events");verifyNoMoreInteractions(mongo,collection);}
    @Test void absentCollectionIsRejectedWithoutCreatingIt(){MongoTemplate mongo=mock(MongoTemplate.class);when(mongo.getCollectionNames()).thenReturn(Set.of("users"));assertThrows(EcommerceValues.Rejected.class,()->new EcommerceEventStore(mongo).verifyNamespace());verify(mongo,never()).createCollection(anyString());}
    @Test void indexReviewRequiresExactOrderedNonSparseNonPartialVisibleCompounds(){MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> c=mock(MongoCollection.class);ListIndexesIterable<Document> indexes=mock(ListIndexesIterable.class);when(mongo.getCollection("ecommerce_events")).thenReturn(c);when(c.listIndexes()).thenReturn(indexes);List<Document> valid=List.of(new Document("key",new Document("userId",1).append("createdAt",-1)),new Document("key",new Document("eventType",1).append("createdAt",-1)),new Document("key",new Document("productId",1).append("createdAt",-1)));when(indexes.iterator()).thenAnswer(i->{MongoCursor<Document> cursor=mock(MongoCursor.class);Iterator<Document> it=valid.iterator();when(cursor.hasNext()).thenAnswer(x->it.hasNext());when(cursor.next()).thenAnswer(x->it.next());return cursor;});new EcommerceEventStore(mongo).verifyIndexes();for(String guard:List.of("sparse","hidden","partialFilterExpression")){valid.get(0).put(guard,"partialFilterExpression".equals(guard)?new Document("x",true):true);assertThrows(EcommerceValues.Rejected.class,()->new EcommerceEventStore(mongo).verifyIndexes());valid.get(0).remove(guard);}}
}
