package com.vedicmeet.appserver.offer;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real guard/annotation checks, not the unit-only stub and not native transaction proof. */
class MongoDiscountWriteFenceTest {
    @Test void missingTransactionCannotTouchAnyCollection(){
        var mongo=mock(MongoTemplate.class);var factory=mock(MongoDatabaseFactory.class);when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
        assertEquals("DISCOUNT_MUTATION_MONGO_TRANSACTION_REQUIRED",assertThrows(IllegalStateException.class,()->MongoDiscountWriteFence.touch(mongo,new ObjectId())).getMessage());
        verify(mongo,never()).getCollection(anyString());
    }
    @Test void transactionFlagWithoutThisFactoryResourceCannotTouchAnyCollection(){
        var mongo=mock(MongoTemplate.class);var factory=mock(MongoDatabaseFactory.class);when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());TransactionSynchronizationManager.setActualTransactionActive(true);
        try{assertThrows(IllegalStateException.class,()->MongoDiscountWriteFence.touch(mongo,new ObjectId()));verify(mongo,never()).getCollection(anyString());}
        finally{TransactionSynchronizationManager.clear();}
    }
    @Test void arbitraryBoundObjectIsNotARealMongoTransaction(){
        var mongo=mock(MongoTemplate.class);var factory=mock(MongoDatabaseFactory.class);when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
        assertFalse(TransactionSynchronizationManager.hasResource(factory));TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(factory,new Object());
        try{assertEquals("DISCOUNT_MUTATION_MONGO_TRANSACTION_REQUIRED",assertThrows(IllegalStateException.class,()->MongoDiscountWriteFence.touch(mongo,new ObjectId())).getMessage());verify(mongo,never()).getCollection(anyString());}
        finally{TransactionSynchronizationManager.unbindResource(factory);TransactionSynchronizationManager.clear();}
    }
    @Test void aDifferentFactoryResourceDoesNotAuthorizeWrites(){
        var mongo=mock(MongoTemplate.class);var factory=mock(MongoDatabaseFactory.class);var other=mock(MongoDatabaseFactory.class);when(mongo.getMongoDatabaseFactory()).thenReturn(factory);
        TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(other,new Object());
        try{assertThrows(IllegalStateException.class,()->MongoDiscountWriteFence.touch(mongo,new ObjectId()));verify(mongo,never()).getCollection(anyString());}
        finally{TransactionSynchronizationManager.unbindResource(other);TransactionSynchronizationManager.clear();}
    }
    @Test void noTransactionFailureMarkerDoesNotInventATransaction(){
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertDoesNotThrow(MongoDiscountWriteFence::rollbackCaughtFailure);
    }
    @Test void allMutatingOfferEntrypointsUseTheNamedMongoManager()throws Exception{
        var type=OfferConsumeService.class;
        for(var signature:java.util.List.of(new Object[]{"consumeOffer",new Class<?>[]{Object.class,Object.class,Object.class}},
                new Object[]{"markOfferShown",new Class<?>[]{Object.class,Object.class}},new Object[]{"getActiveOffer",new Class<?>[]{Object.class}},
                new Object[]{"applyManualCoupon",new Class<?>[]{Object.class,Object.class,Object.class}},
                new Object[]{"applyManualCoupon",new Class<?>[]{Object.class,Object.class,Object.class,Object.class}})){
            var annotation=type.getMethod((String)signature[0],(Class<?>[])signature[1]).getAnnotation(Transactional.class);
            assertNotNull(annotation);assertEquals("mongoTransactionManager",annotation.transactionManager());
        }
    }
}
