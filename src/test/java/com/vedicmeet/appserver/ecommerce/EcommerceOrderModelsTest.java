package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.JsonNode;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
class EcommerceOrderModelsTest {
    EcommerceOrderModels models=new EcommerceOrderModels();static Stream<JsonNode> schemas(){return cases("modelCases");}
    @ParameterizedTest @MethodSource("schemas") void actualMongooseNestedDefaultsAndHydration(JsonNode c){assertEquals(c.get("expected"),canonical(models.json(map(c.get("raw")),NOW)));}
    @Test void orderBsonUsesNativeReferencesDatesAndNestedDocuments(){var raw=EcommerceCodPlan.order(summary(),body(),new EcommerceCartEngine.Actor(USER,"user"),null,NOW,number(),ORDER);var stored=models.document(raw,NOW);assertInstanceOf(ObjectId.class,stored.get("userId"));assertInstanceOf(Date.class,stored.get("createdAt"));assertInstanceOf(Map.class,stored.get("shipping"));assertInstanceOf(ObjectId.class,((Map<?,?>)((List<?>)stored.get("items")).get(0)).get("productId"));assertFalse(stored.containsKey("shipping.fullName"));assertFalse(stored.containsKey("couponSnapshot.code"));}
    @Test void rawUnknownPrivateFieldsAreNotReturned(){var raw=new Document("_id",ORDER).append("privateTestField","not public");assertFalse(models.json(raw,NOW).containsKey("privateTestField"));assertFalse(models.json(raw,NOW).containsKey("createdAt"));}
    @Test void shippingUsesActualJsWhitespaceAndDoesNotInventPhoneValidation(){var raw=body();raw.put("fullName","\u00a0Test\ufeff");raw.put("pincode","\u20070001\u202f");raw.put("phone","not a phone");var shipping=EcommerceCodPlan.shipping(raw);assertEquals("Test",shipping.get("fullName"));assertEquals("0001",shipping.get("pincode"));assertEquals("not a phone",shipping.get("phone"));}
    @Test void orderDoesNotTrustAnyPaymentPrivateInput(){var raw=body();raw.put("__paymentVerified",true);raw.put("paymentGateway","FAKE");raw.put("paidAt",NOW);var order=EcommerceCodPlan.order(summary(),raw,new EcommerceCartEngine.Actor(USER,"user"),null,NOW,number(),ORDER);assertEquals("PENDING",order.get("paymentStatus"));assertEquals("",order.get("paymentGateway"));assertNull(order.get("paidAt"));}
}
