package com.vedicmeet.appserver.ecommerce;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
class EcommerceHistoryReadAndNoticeTest {
    MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> orders=mock(MongoCollection.class);FindIterable<Document> query=mock(FindIterable.class,RETURNS_SELF);
    @BeforeEach void setup(){when(mongo.getCollection("ecommerce_orders")).thenReturn(orders);when(orders.find(any(Bson.class))).thenReturn(query);when(query.into(any())).thenAnswer(i->i.getArgument(0));}
    @Test void listFilterCountSortAndPaginationAreNativeBoundedQueries(){new EcommerceHistoryStore(mongo).list(USER,20,10);var q=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(orders).find(q.capture());assertEquals(new Document("userId",USER),q.getValue());verify(query).sort(new Document("createdAt",-1));verify(query).skip(20);verify(query).limit(10);verify(orders).countDocuments(eq(new Document("userId",USER)),any(CountOptions.class));}
    @Test void detailIsOwnerBoundAndMissingIsIndistinguishableFromForeign(){assertEquals("ORDER_NOT_FOUND",assertThrows(EcommerceValues.Rejected.class,()->new EcommerceHistoryStore(mongo).owned(ORDER,USER)).getMessage());verify(orders).find(new Document("_id",ORDER).append("userId",USER));}
    @Test void generationFencesOldNoticeAcrossSameTimestampRecredit(){var notices=new EcommerceCouponNoticeStore(mongo,CLOCK);Document order=new Document("paymentStatus","PAID").append("orderStatus","PLACED").append(EcommerceSharePlan.GENERATION,2);when(query.first()).thenReturn(order);Document job=new Document("_id",ORDER+":share-credit:1").append("orderId",ORDER).append("consultantId",USER).append("creditGeneration",1);assertFalse(notices.stillCredited(job));job.put("creditGeneration",2);assertTrue(notices.stillCredited(job));order.put("orderStatus","RTO");assertFalse(notices.stillCredited(job));}
    @Test void legacyUnversionedNoticeCannotBecomeValidAfterANewCreditGeneration(){var notices=new EcommerceCouponNoticeStore(mongo,CLOCK);Document order=new Document("paymentStatus","PAID").append("orderStatus","PLACED");when(query.first()).thenReturn(order);Document job=new Document("_id",ORDER).append("consultantId",USER);assertTrue(notices.stillCredited(job));order.put(EcommerceSharePlan.GENERATION,1);assertFalse(notices.stillCredited(job));}
    @Test void malformedNoticeCannotSelectAnArbitraryOrder(){var notices=new EcommerceCouponNoticeStore(mongo,CLOCK);assertFalse(notices.stillCredited(new Document("_id","unbound-job")));verifyNoInteractions(orders);}
    @Test void malformedGenerationCannotBeTruncatedIntoAValidNoticeEpoch(){var notices=new EcommerceCouponNoticeStore(mongo,CLOCK);when(query.first()).thenReturn(new Document("paymentStatus","PAID").append("orderStatus","PLACED").append(EcommerceSharePlan.GENERATION,1));for(Object bad:Arrays.asList(0,-1,1.5,"1",Double.NaN,Double.POSITIVE_INFINITY,null)){assertFalse(notices.stillCredited(new Document("_id",ORDER).append("consultantId",USER).append("creditGeneration",bad)));}}
}
