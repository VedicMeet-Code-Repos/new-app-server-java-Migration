package com.vedicmeet.appserver.session;

import com.mongodb.*;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Actual Spring transaction/session plumbing over mocked driver ports,NOT Mongo rollback evidence. */
class MongoBookingTransactionBindingTest {
    final MongoClient client=mock(MongoClient.class);final ClientSession session=mock(ClientSession.class);
    final MongoDatabase db=mock(MongoDatabase.class);
    @SuppressWarnings("unchecked") final MongoCollection<Document> collection=mock(MongoCollection.class);
    final AtomicBoolean active=new AtomicBoolean();SimpleMongoClientDatabaseFactory factory;MongoTemplate mongo;MongoTransactionManager manager;
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        when(client.getDatabase("audit_native_binding")).thenReturn(db);when(db.getName()).thenReturn("audit_native_binding");when(db.getCodecRegistry()).thenReturn(MongoClientSettings.getDefaultCodecRegistry());
        when(db.getCollection("proof",Document.class)).thenReturn(collection);when(client.startSession(any(ClientSessionOptions.class))).thenReturn(session);
        when(session.hasActiveTransaction()).thenAnswer(i->active.get());doAnswer(i->{active.set(true);return null;}).when(session).startTransaction(any(TransactionOptions.class));
        doAnswer(i->{active.set(false);return null;}).when(session).commitTransaction();doAnswer(i->{active.set(false);return null;}).when(session).abortTransaction();
        when(collection.updateOne(eq(session),any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(collection.findOneAndUpdate(eq(session),any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","proof"));
        when(collection.deleteOne(eq(session),any(Bson.class))).thenReturn(DeleteResult.acknowledged(1));when(collection.countDocuments(eq(session),any(Bson.class))).thenReturn(1L);
        FindIterable<Document> find=mock(FindIterable.class,RETURNS_SELF);when(find.first()).thenReturn(new Document("_id","proof"));when(collection.find(eq(session),any(Bson.class))).thenReturn(find);
        factory=new SimpleMongoClientDatabaseFactory(client,"audit_native_binding");mongo=new MongoTemplate(factory);manager=new MongoTransactionManager(factory);
    }
    @AfterEach void cleanup(){assertFalse(TransactionSynchronizationManager.hasResource(factory));assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertFalse(TransactionSynchronizationManager.isSynchronizationActive());}
    @Test void nativeCollectionsAcquiredInsideSpringTransactionForwardTheSameClientSession(){
        new TransactionTemplate(manager).execute(status->{assertTrue(TransactionSynchronizationManager.isActualTransactionActive());assertTrue(TransactionSynchronizationManager.hasResource(mongo.getMongoDatabaseFactory()));var c=mongo.getCollection("proof");Document q=new Document("_id","proof");c.find(q).first();c.updateOne(q,new Document("$inc",new Document("fence",1)));c.insertOne(q);c.findOneAndUpdate(q,new Document("$set",new Document("ok",true)),new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER));assertEquals(1,c.countDocuments(q));c.deleteOne(q);return null;});
        verify(collection).find(eq(session),any(Bson.class));verify(collection).updateOne(eq(session),any(Bson.class),any(Bson.class));verify(collection).insertOne(eq(session),any(Document.class));verify(collection).findOneAndUpdate(eq(session),any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verify(collection).countDocuments(eq(session),any(Bson.class));verify(collection).deleteOne(eq(session),any(Bson.class));verify(session).commitTransaction();verify(session,never()).abortTransaction();
    }
    @Test void aNativeCollectionCachedBeforeTransactionEntryDoesNotMagicallyJoinIt(){var cached=mongo.getCollection("proof");new TransactionTemplate(manager).execute(status->{cached.insertOne(new Document("_id","outside-session"));return null;});verify(collection).insertOne(any(Document.class));verify(collection,never()).insertOne(eq(session),any(Document.class));}
    @Test void aFreshLookupInTheSameTransactionStillUsesItsOriginalSession(){new TransactionTemplate(manager).execute(status->{mongo.getCollection("proof").insertOne(new Document("_id","one"));mongo.getCollection("proof").insertOne(new Document("_id","two"));return null;});verify(client,times(1)).startSession(any(ClientSessionOptions.class));verify(collection,times(2)).insertOne(eq(session),any(Document.class));}
    @Test void annotationProxyStartsAndAbortsTheDriverTransactionOnApplicationFailure(){ProxyFactory proxy=new ProxyFactory(new FailureProbe(mongo));proxy.setProxyTargetClass(true);proxy.addAdvice(new TransactionInterceptor(manager,new AnnotationTransactionAttributeSource()));FailureProbe target=(FailureProbe)proxy.getProxy();assertEquals("synthetic failure after write",assertThrows(IllegalStateException.class,target::writeThenFail).getMessage());verify(collection).insertOne(eq(session),any(Document.class));verify(session).abortTransaction();verify(session,never()).commitTransaction();}
    @Test void ordinaryNontransactionalReadsDoNotBorrowAClosedSession(){mongo.getCollection("proof").insertOne(new Document("_id","plain"));verify(collection).insertOne(any(Document.class));verifyNoInteractions(session);}
    public static class FailureProbe {private final MongoTemplate mongo;FailureProbe(MongoTemplate mongo){this.mongo=mongo;}@Transactional(transactionManager="mongoTransactionManager")public void writeThenFail(){mongo.getCollection("proof").insertOne(new Document("_id","will-abort"));throw new IllegalStateException("synthetic failure after write");}}
}
