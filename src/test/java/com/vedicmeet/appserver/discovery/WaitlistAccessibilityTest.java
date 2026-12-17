package com.vedicmeet.appserver.discovery;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class WaitlistAccessibilityTest {
    WaitlistStatusService service;Document row;TimerReadService clock;String key;
    @BeforeEach @SuppressWarnings("unchecked") void setUp(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> collection=mock(MongoCollection.class);FindIterable<Document> result=mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(collection);when(collection.find(any(Bson.class))).thenReturn(result);
        row=new Document("_id",new ObjectId()).append("used_for","private_call").append("session_info",new Document("mode","chat"));
        when(result.first()).thenReturn(row);clock=mock(TimerReadService.class);key=row.getObjectId("_id").toHexString()+":duration";
        when(clock.isTimerActive(key)).thenReturn(true);when(clock.getRemainingTime(key)).thenReturn(60L);
        service=new WaitlistStatusService(mongo,clock);
    }
    @Test void ongoingFixedChatOnlyCouponCannotAccidentallyOfferAudio(){
        row.put("coupon",new Document("pricingType","FIXED").append("applicableModes",List.of("CHAT")));
        Document result=service.getProgressingWaitlistByConsultant("C");
        assertEquals(List.of("chat"),result.get("waitlist",Document.class).get("accessbilities"));assertEquals(60L,result.get("remainingTime"));
        assertFalse(row.containsKey("accessbilities"),"Read enrichment must not mutate the backing document");
    }
    @Test void currentSourceLegacyCouponReceivesAudioOnOngoingReadToo(){
        row.put("coupon",new Document("_id",new ObjectId("67d195c835f0c73d7a488f7d")));
        assertEquals(List.of("chat","audio"),service.getProgressingWaitlistByConsultant("C").get("waitlist",Document.class).get("accessbilities"));
    }
    @Test void expiredClockStillReturnsNullRatherThanRevealingAStaleJoin(){
        when(clock.isTimerActive(key)).thenReturn(false);assertNull(service.getProgressingWaitlistByConsultant("C"));
    }
}
