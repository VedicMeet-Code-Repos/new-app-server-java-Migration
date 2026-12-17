package com.vedicmeet.appserver.offer;

import com.mongodb.client.*;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.discovery.TimerReadService;
import com.vedicmeet.appserver.realtime.MongoAppSocketSessionStore;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DiscountCancellationRegressionTest {
    static final String USER="507f1f77bcf86cd799439011",WAIT="507f1f77bcf86cd799439012";
    @Test void removeRequiresOnlyUserIdNotOptionalRuleAndVariant(){
        var consume=mock(OfferConsumeService.class);when(consume.cancelActiveOffer(USER,null,null)).thenReturn(Map.of("success",true,"code",200,"message","Active offer/coupon cancelled."));
        var controller=new OfferController(mock(OfferAnalyticsService.class),mock(OfferEngineService.class),consume,mock(AdminCouponsV2Service.class));
        var response=controller.removeOffer(Map.of("userId",USER));assertEquals(200,response.getStatusCode().value());
        assertEquals("Active offer/coupon cancelled.",response.getBody().get("message"));
    }
    @Test void waitingCancellationCannotUnconsumeAnyEarlierCompletedConsultations(){
        var rig=new Rig();rig.changed.put("coupon",new Document("offerId",new ObjectId()).append("variantId",new ObjectId()));
        TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.bindResource(rig.factory,new Object());
        try{assertSame(rig.changed,rig.store.cancelWaitlist(WAIT,USER,"left"));
            verify(rig.mongo,never()).getCollection(Collections.USER_OFFER_STATES);
            verify(rig.mongo,never()).getCollection(Collections.USER_COUPON_STATES);
        }finally{TransactionSynchronizationManager.unbindResource(rig.factory);TransactionSynchronizationManager.clear();}
    }
    @Test void waitlistCancellationWithoutMongoTransactionCannotChangeAnything(){
        var rig=new Rig();assertThrows(IllegalStateException.class,()->rig.store.cancelWaitlist(WAIT,USER,"left"));
        verify(rig.waitlists,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verifyNoInteractions(rig.outbox);
    }
    @Test void fixedCancellationWithoutMongoTransactionCannotChangeAnything(){
        var rig=new Rig();assertThrows(IllegalStateException.class,()->rig.store.cancelFixedSession(WAIT,USER,"left"));
        verify(rig.fixed,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @SuppressWarnings("unchecked") static final class Rig {
        final MongoTemplate mongo=mock(MongoTemplate.class);final MongoDatabaseFactory factory=mock(MongoDatabaseFactory.class);
        final MongoCollection<Document> waitlists=mock(MongoCollection.class),states=mock(MongoCollection.class),fixed=mock(MongoCollection.class);
        final FindIterable<Document> stateFind=mock(FindIterable.class);final CallIntegrationOutboxService outbox=mock(CallIntegrationOutboxService.class);
        final Document changed=new Document("_id",new ObjectId(WAIT)).append("user_id",USER).append("status","canceled").append("used_for","private_call");
        final MongoAppSocketSessionStore store;
        Rig(){
            when(mongo.getMongoDatabaseFactory()).thenReturn(factory);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
            when(waitlists.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(changed);
            when(mongo.getCollection(Collections.FIXED_SESSION_WAITLISTS)).thenReturn(fixed);
            when(mongo.getCollection(Collections.USER_OFFER_STATES)).thenReturn(states);when(states.find(any(Bson.class))).thenReturn(stateFind);
            when(stateFind.first()).thenReturn(new Document("_id",new ObjectId()).append("timesUsed",2).append("isExhausted",true));
            when(states.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
            store=new MongoAppSocketSessionStore(mongo,mock(TimerReadService.class),mock(AppConstants.class),outbox);
        }
    }
}
