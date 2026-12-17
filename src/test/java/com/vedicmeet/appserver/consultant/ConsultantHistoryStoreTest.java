package com.vedicmeet.appserver.consultant;
import com.mongodb.client.*;
import com.mongodb.client.model.CountOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
@SuppressWarnings("unchecked") class ConsultantHistoryStoreTest {
    MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> collection=mock(MongoCollection.class);ObjectId actor=new ObjectId();ConsultantHistoryStore store=new ConsultantHistoryStore(mongo);
    AggregateIterable<Document> aggregate=mock(AggregateIterable.class);
    @BeforeEach void setup(){when(mongo.getCollection(anyString())).thenReturn(collection);when(collection.aggregate(anyList())).thenReturn(aggregate);when(aggregate.maxTime(anyLong(),any())).thenReturn(aggregate);}
    @Test void requestsQueryOwnerTypesProjectionPagingAndExecutionBoundWithoutWrites(){
        FindIterable<Document> found=mock(FindIterable.class);when(collection.find(any(Bson.class))).thenReturn(found);when(found.projection(any())).thenReturn(found);when(found.sort(any())).thenReturn(found);when(found.skip(anyInt())).thenReturn(found);when(found.limit(anyInt())).thenReturn(found);when(found.maxTime(anyLong(),any())).thenReturn(found);
        when(found.into(anyList())).thenReturn(List.of());when(collection.countDocuments(any(Bson.class),any(CountOptions.class))).thenReturn(3L);var slice=store.requests(actor,true,new ConsultantHistoryInput.Page(2,3,3));assertEquals(3,slice.total());
        var query=ArgumentCaptor.forClass(Bson.class);verify(collection).find(query.capture());assertEquals(new Document("consultantId",actor).append("requestType",new Document("$in",List.of("BANK","BANK_EDIT"))),query.getValue());verify(found).sort(new Document("createdAt",-1));verify(found).skip(3);verify(found).limit(3);verify(found).maxTime(5,TimeUnit.SECONDS);verify(collection,never()).updateOne(any(Bson.class),any(Bson.class));
    }
    @Test void followUpStartsWithUserOwnershipAndUsesBoundedFacetCountAndPage(){
        when(aggregate.first()).thenReturn(new Document("_rows",List.of()).append("_count",List.of(new Document("total",4))));assertEquals(4,store.followUps(actor,false,"",new ConsultantHistoryInput.Page(2,10,10)).total());
        var pipeline=ArgumentCaptor.forClass(List.class);verify(collection).aggregate(pipeline.capture());List<Document> stages=pipeline.getValue();assertEquals(new Document("$match",new Document("userId",actor)),stages.get(0));Document facet=stages.get(1).get("$facet",Document.class);assertEquals(List.of(new Document("$count","total")),facet.get("_count"));List<Document> rows=(List<Document>)facet.get("_rows");assertEquals(new Document("$skip",10),rows.get(1));assertEquals(new Document("$limit",10),rows.get(2));verify(aggregate).maxTime(5,TimeUnit.SECONDS);
    }
    @Test void searchJoinsOppositeUserInsideOwnerScopeWithoutUnboundedIdMaterialization(){
        store.followUps(actor,true,"name.*",new ConsultantHistoryInput.Page(1,10,0));var p=ArgumentCaptor.forClass(List.class);verify(collection).aggregate(p.capture());List<Document> stages=p.getValue();assertEquals(new Document("$match",new Document("consultantId",actor)),stages.get(0));Document join=stages.get(1).get("$lookup",Document.class);assertEquals(Collections.USERS,join.get("from"));assertEquals("_id",join.get("foreignField"));assertTrue(join.toJson().contains("details.phone"));assertFalse(join.toJson().contains("email"));assertEquals(new Document("$match",new Document("_historyUser.0",new Document("$exists",true))),stages.get(2));
    }
    @Test void emptyFacetStillReturnsZeroNotNull(){assertEquals(new ConsultantHistoryStore.Slice(List.of(),0),store.followUps(actor,false,"",new ConsultantHistoryInput.Page(1,10,0)));}
}
