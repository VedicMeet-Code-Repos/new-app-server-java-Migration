package com.vedicmeet.appserver.ecommerce;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
@SuppressWarnings("unchecked") class EcommerceCouponNoticeStoreTest {
    MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> jobs=mock(MongoCollection.class),cons=mock(MongoCollection.class);EcommerceCouponNoticeStore store;Document job;
    @BeforeEach void setup(){store=new EcommerceCouponNoticeStore(mongo,CLOCK);when(mongo.getCollection(EcommerceWalletStore.NOTICES)).thenReturn(jobs);when(mongo.getCollection("consultants")).thenReturn(cons);when(jobs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));job=new Document("_id",ORDER).append("consultantId",USER).append("claimToken","synthetic").append("attempts",1);}
    @Test void everyCheckpointRequiresExactLeaseToken(){store.renew(job);store.acknowledge(job,"hashed");store.complete(job,"DELIVERED");store.failed(job);var filter=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(jobs,times(4)).updateOne(filter.capture(),any(Bson.class));for(Bson q:filter.getAllValues())assertEquals(new Document("_id",ORDER).append("status","RUNNING").append("claimToken","synthetic"),q);}
    @Test void staleWorkerCannotMarkOrCompleteAnothersClaim(){when(jobs.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertThrows(IllegalStateException.class,()->store.acknowledge(job,"hash"));assertThrows(IllegalStateException.class,()->store.complete(job,"DELIVERED"));}
    @Test void retriesAreBoundedAndDoNotRetainRawErrorsOrCredentials(){job.put("attempts",8);store.failed(job);var update=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(jobs).updateOne(any(Bson.class),update.capture());Document set=((Document)update.getValue()).get("$set",Document.class);assertEquals("FAILED",set.get("status"));assertFalse(set.containsKey("error"));}
    @Test void claimIncludesDueAndRecoverableLeaseButNeverTerminalJobs(){store.claim();var q=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(jobs).findOneAndUpdate(q.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));String json=((Document)q.getValue()).toJson();assertTrue(json.contains("PENDING"));assertTrue(json.contains("RETRY"));assertTrue(json.contains("RUNNING"));assertFalse(json.contains("COMPLETED"));assertTrue(json.contains("claimedAt"));}
    @Test void sourceEmptyArrayDeviceTokensDoNotFallBackToRootTokens(){FindIterable<Document> find=mock(FindIterable.class,RETURNS_SELF);when(cons.find(any(Bson.class))).thenReturn(find);when(find.first()).thenReturn(new Document("device",new Document("fcmToken",List.of())).append("fcmToken",List.of("root-token")));assertEquals(List.of(),store.tokens(job));when(find.first()).thenReturn(new Document("fcmToken",List.of("root-token","root-token","")));assertEquals(List.of("root-token"),store.tokens(job));}
}
