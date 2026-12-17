package com.vedicmeet.appserver.ecommerce;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.ShippingNoticeFixture.*;

class EcommerceShippingNoticePlanTest {
    @ParameterizedTest @ValueSource(strings={"x-api-key","x-shiprocket-token","query-token","body-token"})void acceptsEachReviewedTokenAlias(String key){assertEquals(key,EcommerceShippingNoticePlan.authenticate(TOKEN,"qa",Map.of(key,List.of(TOKEN))));}
    @Test void rejectsMissingCredentials(){assertThrows(EcommerceShippingNoticePlan.Unauthorized.class,()->EcommerceShippingNoticePlan.authenticate(TOKEN,"qa",Map.of()));}
    @Test void rejectsConflictingAliasEvenWithAValidCredential(){assertThrows(EcommerceShippingNoticePlan.Unauthorized.class,()->EcommerceShippingNoticePlan.authenticate(TOKEN,"qa",Map.of("x-api-key",List.of(TOKEN),"query-token",List.of("wrong"))));}
    @Test void checksEveryRepeatedHeaderValue(){assertThrows(EcommerceShippingNoticePlan.Unauthorized.class,()->EcommerceShippingNoticePlan.authenticate(TOKEN,"qa",Map.of("x-api-key",List.of(TOKEN,"wrong"))));}
    @ParameterizedTest @ValueSource(strings={"","weak"," ","short-token"})void refusesWeakOrAbsentConfiguredToken(String configured){assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.configuration(configured,"qa"));}
    @ParameterizedTest @ValueSource(strings={"","../key","key value","token=abc"})void refusesInvalidAuditKeyId(String key){assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.configuration(TOKEN,key));}
    @Test void removesCredentialsAndMongoOperatorsRecursively(){var clean=EcommerceShippingNoticePlan.clean(new Document("token",TOKEN).append("data",new Document("access_token",TOKEN).append("$set",1).append("a.b",2).append("awb","QA")));assertFalse(clean.toJson().contains(TOKEN));assertFalse(clean.toJson().contains("$set"));assertEquals("QA",((Map<?,?>)clean.get("data")).get("awb"));}
    @Test void bodyHashIgnoresMapKeyOrderAndCredentialRotation(){Document a=EcommerceShippingNoticePlan.clean(new Document("awb","QA").append("token",TOKEN).append("order_id","MERCHANT")),b=EcommerceShippingNoticePlan.clean(new Document("order_id","MERCHANT").append("awb","QA").append("token","new"));assertEquals(EcommerceShippingNoticePlan.id(a),EcommerceShippingNoticePlan.id(b));}
    @Test void distinctStatusesHaveDistinctReceipts(){assertNotEquals(EcommerceShippingNoticePlan.id(body()),EcommerceShippingNoticePlan.id(body().append("current_status","DELIVERED")));}
    @Test void rejectsDeepAndOversizedBodies(){Document root=new Document(),node=root;for(int i=0;i<30;i++){Document next=new Document();node.put("data",next);node=next;}assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.clean(root));assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.clean(Map.of("message","x".repeat(65537))));}
    @Test void numericMerchantReferenceIsNotConfusedWithProviderOrderId(){Document ids=EcommerceShippingNoticePlan.identities(new Document("order_id","1234").append("sr_order_id",1001));assertEquals(List.of("1234"),ids.get("order"));assertEquals(List.of("1001"),ids.get("provider"));}
    @Test void conflictingEnvelopeIdsAreNotDiscarded(){assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.identities(body().append("payload",Map.of("awb","OTHER"))));}
    @ParameterizedTest @ValueSource(strings={"shipment_id","sr_order_id","channel_id"})void invalidProviderIdentifiersAreRejected(String key){for(Object invalid:List.of(-1,0,1.5,"9007199254740992",Map.of("$ne","")))assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.identities(body().append(key,invalid)));}
    @Test void missingAllRoutingIdentifiersRetainsSourceBusinessError(){assertEquals("SHIPROCKET_WEBHOOK_ORDER_NOT_FOUND",assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.identities(new Document("status","DELIVERED"))).getMessage());}
    @Test void sqlDateUsesPinnedNodeUtcNotMachineTimezone(){assertEquals(Instant.parse("2026-11-16T07:59:00Z"),EcommerceShippingNoticePlan.eventDate("2026-11-16 07:59:00").toInstant());}
    @Test void invalidEventDateIsNotSilentlyReplacedWithNow(){assertThrows(EcommerceValues.Rejected.class,()->EcommerceShippingNoticePlan.eventDate("invalid"));}
    @Test void delayedBodyCannotRegressFreshProviderStateOrMetadata(){var f=new Rig();Document receipt=new Document("body",body().append("current_status","DELIVERED").append("message","stale"));assertNotEquals("stale",EcommerceShippingNoticePlan.tracking(receipt,f.proof("IN_TRANSIT")).get("message"));}
}
