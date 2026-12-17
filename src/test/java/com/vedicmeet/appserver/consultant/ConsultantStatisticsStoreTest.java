package com.vedicmeet.appserver.consultant;

import com.mongodb.MongoException;
import com.mongodb.bulk.BulkWriteResult;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.Window;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.*;

/** Inspects Mongo calls/transaction metadata; real rollback is a separate native gate. */
class ConsultantStatisticsStoreTest {
    final MongoTemplate mongo=mock(MongoTemplate.class);
    @SuppressWarnings("unchecked") final MongoCollection<Document> consultants=mock(MongoCollection.class),fences=mock(MongoCollection.class),waitlists=mock(MongoCollection.class);
    final ConsultantStatisticsStore store=new ConsultantStatisticsStore(mongo,30);
    final Window window=window(Period.DAILY,Instant.parse("2026-11-17T03:00:00Z"));
    final Date at=Date.from(Instant.parse("2026-11-17T03:00:01Z"));
    @BeforeEach void mocks(){when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);when(mongo.getCollection(Collections.JAVA_CONSULTANT_STATISTICS_RUNS)).thenReturn(fences);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);}
    List<Document> operations(){return ConsultantStatisticsPlan.operations(Period.DAILY,List.of(new Document("consultant_id","111111111111111111111111").append("New_Customer",2)),List.of());}
    @Test void publicationIsARealSpringTransactionBoundary()throws Exception {
        var tx=ConsultantStatisticsStore.class.getDeclaredMethod("publish",Window.class,List.class,Date.class).getAnnotation(Transactional.class);
        assertNotNull(tx);assertEquals("mongoTransactionManager",tx.transactionManager());
    }
    @Test void sourceAggregateIsBoundedAndTypedBeforeAnyPublication(){
        @SuppressWarnings("unchecked") AggregateIterable<Document> rows=mock(AggregateIterable.class);
        when(waitlists.aggregate(anyList())).thenReturn(rows);when(rows.maxTime(30,TimeUnit.SECONDS)).thenReturn(rows);
        var expected=List.of(new Document("consultant_id","111111111111111111111111"));
        when(rows.into(any())).thenAnswer(i->{Collection<Document> target=i.getArgument(0);target.addAll(expected);return target;});
        assertEquals(expected,store.waitlistRows(window));verify(waitlists).aggregate(waitlistPipeline(window));verifyNoInteractions(fences,consultants);
    }
    @Test void badReadBudgetsCannotReachMongo(){assertThrows(IllegalArgumentException.class,()->new ConsultantStatisticsStore(mongo,0));assertThrows(IllegalArgumentException.class,()->new ConsultantStatisticsStore(mongo,301));verifyNoInteractions(mongo);}
    @Test void resetAndEveryUpdateShareOneOrderedBulkAndCannotMutateThePlan(){
        when(fences.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","DAILY"));
        BulkWriteResult result=mock(BulkWriteResult.class);when(result.getModifiedCount()).thenReturn(7);when(consultants.bulkWrite(anyList(),any(BulkWriteOptions.class))).thenReturn(result);
        var plan=operations();assertEquals(7,store.publish(window,plan,at));
        @SuppressWarnings("unchecked") ArgumentCaptor<List<WriteModel<Document>>> writes=ArgumentCaptor.forClass(List.class);ArgumentCaptor<BulkWriteOptions> options=ArgumentCaptor.forClass(BulkWriteOptions.class);
        verify(consultants).bulkWrite(writes.capture(),options.capture());assertTrue(options.getValue().isOrdered());assertEquals(2,writes.getValue().size());
        var reset=assertInstanceOf(UpdateManyModel.class,writes.getValue().get(0));assertEquals(new Document(),reset.getFilter());
        var set=((Document)reset.getUpdate()).get("$set",Document.class);assertEquals(Set.of("newCustomerCount","repeatCustomerCount","queryConversionCount","updatedAt"),set.keySet());assertEquals(at,set.get("updatedAt"));
        assertInstanceOf(UpdateOneModel.class,writes.getValue().get(1));assertFalse(plan.get(0).get("updateMany",Document.class).get("update",Document.class).get("$set",Document.class).containsKey("updatedAt"));
        var order=inOrder(fences,consultants);order.verify(fences).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));order.verify(consultants).bulkWrite(anyList(),any(BulkWriteOptions.class));
    }
    @Test void periodFenceCannotSilentlyOverwriteANewerWindow(){
        when(fences.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(ConsultantStatisticsStore.SupersededWindow.class,()->store.publish(window,operations(),at));verifyNoInteractions(consultants);
        ArgumentCaptor<Bson> query=ArgumentCaptor.forClass(Bson.class);verify(fences).findOneAndUpdate(query.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("_id","DAILY").append("$or",List.of(new Document("windowEnd",new Document("$lte",window.end())),new Document("windowEnd",new Document("$exists",false)))),query.getValue());
    }
    @Test void duplicateFenceOrWriteConflictIsNotAFalseSuccess(){
        when(fences.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenThrow(new MongoException(11000,"synthetic duplicate"));
        assertThrows(ConsultantStatisticsStore.SupersededWindow.class,()->store.publish(window,operations(),at));verifyNoInteractions(consultants);
    }
    @Test void bulkFailureEscapesForTransactionRollback(){
        when(fences.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","DAILY"));
        when(consultants.bulkWrite(anyList(),any(BulkWriteOptions.class))).thenThrow(new IllegalStateException("synthetic bulk failure"));
        assertThrows(IllegalStateException.class,()->store.publish(window,operations(),at));
    }
    @Test void aForeignFieldOrOperatorCannotTurnStatsIntoAnotherWrite(){
        var plan=operations();plan.get(0).get("updateMany",Document.class).get("update",Document.class).get("$set",Document.class).put("wallet",0);
        assertThrows(IllegalArgumentException.class,()->store.publish(window,plan,at));verifyNoInteractions(mongo,consultants,fences);
    }
    @Test void nonfiniteFieldsCannotClearExistingStatisticsBeforeFailure(){
        var plan=operations();plan.get(1).get("updateOne",Document.class).get("update",Document.class).get("$set",Document.class).put("newCustomerCount",Double.NaN);
        assertThrows(IllegalArgumentException.class,()->store.publish(window,plan,at));verifyNoInteractions(mongo,consultants,fences);
    }
}
