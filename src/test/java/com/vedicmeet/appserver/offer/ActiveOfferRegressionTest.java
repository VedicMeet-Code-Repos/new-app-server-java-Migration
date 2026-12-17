package com.vedicmeet.appserver.offer;

import com.mongodb.client.*;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Confirmed cached-source discrepancies. No actual consume, Mongo, Redis or provider execution. */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class ActiveOfferRegressionTest {
    static final String ACTOR="507f1f77bcf86cd799439011";
    static final ObjectId RULE=new ObjectId("507f1f77bcf86cd799439012"),VARIANT=new ObjectId("507f1f77bcf86cd799439013");
    @Test void activeManualCouponRetainsFixedPricingAndModeMetadata(){
        var service=new Rig().service;
        var projected=service.couponActivePipeline(new ObjectId(ACTOR),new Date()).get(5).get("$project",Document.class).get("offer",Document.class);
        assertEquals(new Document("$ifNull",List.of("$couponDetails.pricingType","PER_MINUTE")),projected.get("pricingType"));
        assertEquals("$couponDetails.fixedPrice",projected.get("fixedPrice"));
        assertEquals(new Document("$ifNull",List.of("$couponDetails.applicableModes",List.of())),projected.get("applicableModes"));
        assertEquals("$couponDetails.duration",projected.get("duration"));
    }
    @Test void activeSystemOfferJoinsWholeRulesVariantReferencesNotOnlySelectedStateVariant(){
        var lookup=new Rig().service.offerActivePipeline(new ObjectId(ACTOR),new Date(),0).get(3).get("$lookup",Document.class);
        assertEquals("offer.variants",lookup.get("localField"));
    }
    @Test void failedActivationMustNotReportBestOfferSuccess(){
        var rig=new Rig();rig.eligible.add(best());doReturn(Map.of("success",false,"code",409)).when(rig.service).consumeOffer(any(),any(),any());
        assertEquals("OFFER_CONSUME_ERROR",assertThrows(RuntimeException.class,()->rig.service.getActiveOffer(ACTOR)).getMessage());
        verify(rig.rules,never()).find(any(Bson.class));
    }
    @Test void bestOfferReloadsFullRuleAndPopulatesActiveVariants(){
        var rig=new Rig();rig.eligible.add(best());rig.fullRule=new Document("_id",RULE).append("description","full-rule-only").append("variants",List.of(VARIANT));
        rig.variants.add(new Document("_id",VARIANT).append("isActive",true).append("price",5));
        var out=(Map<?,?>)rig.service.getActiveOffer(ACTOR);var offer=(Document)out.get("offer");
        assertEquals("full-rule-only",offer.get("description"));assertEquals(rig.variants,offer.get("variants"));
    }
    @Test void databaseReadFailureUsesSourceSentinelNotRawInternalText(){
        var rig=new Rig();when(rig.userFind.first()).thenThrow(new IllegalStateException("synthetic-internal-db-read"));
        assertEquals("OFFER_CONSUME_ERROR",assertThrows(RuntimeException.class,()->rig.service.getActiveOffer(ACTOR)).getMessage());
    }
    static Document best(){return new Document("_id",RULE).append("name","projected").append("variants",List.of(new Document("_id",VARIANT)));}
    @SuppressWarnings("unchecked") static final class Rig {
        final MongoTemplate mongo=mock(MongoTemplate.class);
        final MongoCollection<Document> users=mock(MongoCollection.class),states=mock(MongoCollection.class),rules=mock(MongoCollection.class),variantCollection=mock(MongoCollection.class),coupons=mock(MongoCollection.class),waitlists=mock(MongoCollection.class);
        final FindIterable<Document> userFind=mock(FindIterable.class),stateFind=mock(FindIterable.class),ruleFind=mock(FindIterable.class),variantFind=mock(FindIterable.class);
        final AggregateIterable<Document> activeRead=mock(AggregateIterable.class),couponRead=mock(AggregateIterable.class),eligibleRead=mock(AggregateIterable.class);
        final List<Document> eligible=new ArrayList<>(),variants=new ArrayList<>();Document fullRule;
        final OfferConsumeService service;
        Rig(){
            when(mongo.getCollection(Collections.USERS)).thenReturn(users);when(users.find(any(Bson.class))).thenReturn(userFind);
            when(userFind.first()).thenReturn(new Document("_id",new ObjectId(ACTOR)).append("details",new Document("phone","9000000001")));
            when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
            when(mongo.getCollection(Collections.USER_OFFER_STATES)).thenReturn(states);when(states.find(any(Bson.class))).thenReturn(stateFind);
            when(stateFind.into(any())).thenAnswer(c->c.getArgument(0));when(states.aggregate(anyList())).thenReturn(activeRead);when(activeRead.into(any())).thenAnswer(c->c.getArgument(0));
            when(mongo.getCollection(Collections.USER_COUPON_STATES)).thenReturn(coupons);when(coupons.aggregate(anyList())).thenReturn(couponRead);when(couponRead.into(any())).thenAnswer(c->c.getArgument(0));
            when(mongo.getCollection(Collections.OFFER_RULES)).thenReturn(rules);when(rules.aggregate(anyList())).thenReturn(eligibleRead);
            when(eligibleRead.into(any())).thenAnswer(c->{var out=(List<Document>)c.getArgument(0);out.addAll(eligible);return out;});
            when(rules.find(any(Bson.class))).thenReturn(ruleFind);when(ruleFind.first()).thenAnswer(c->fullRule);
            when(mongo.getCollection(Collections.OFFER_VARIANTS)).thenReturn(variantCollection);when(variantCollection.find(any(Bson.class))).thenReturn(variantFind);
            when(variantFind.into(any())).thenAnswer(c->{var out=(List<Document>)c.getArgument(0);out.addAll(variants);return out;});
            service=spy(new OfferConsumeService(mongo,mock(OfferLockService.class),mock(UserSegmentService.class),mock(AdminCouponsV2Service.class)));
            doReturn(Map.of("success",true,"code",200)).when(service).consumeOffer(any(),any(),any());
        }
    }
}
