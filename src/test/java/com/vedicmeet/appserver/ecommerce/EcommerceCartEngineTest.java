package com.vedicmeet.appserver.ecommerce;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CartFixture.*;

class EcommerceCartEngineTest {
    final EcommerceCartEngine engine=new EcommerceCartEngine(new EcommerceCatalogModels(MEDIA));
    Data basic(){return new Data(ROOT.path("cases").get(1).get("before"));}EcommerceCartEngine.Actor actor(){return new EcommerceCartEngine.Actor(new ObjectId("000000000000000000000003"),"user");}
    @Test void unauthenticatedCartCannotUseBodyOwner(){var data=mock(EcommerceCartEngine.Data.class);assertThrows(EcommerceValues.Rejected.class,()->engine.execute("add",Map.of("userId",actor().id()),null,NOW,data));verifyNoInteractions(data);}
    @Test void duplicateAddsAreIntentionallyAdditiveNotBlindlyDeduplicated(){var data=basic();var input=Map.<String,Object>of("productId","00000000000000000000000a","quantity",2);engine.execute("add",input,actor(),NOW,data);var result=engine.execute("add",input,actor(),NOW,data);assertEquals(6,result.get("itemCount"));assertEquals(2,data.events.size());}
    @Test void databaseFailureDuringCouponValidationIsNotSwallowedAsAnInvalidCoupon(){var data=spy(basic());data.cart.put("couponCode","SAVE");doThrow(new IllegalStateException("synthetic database failure")).when(data).coupon(anyString(),any());assertThrows(IllegalStateException.class,()->engine.execute("summary",Map.of(),actor(),NOW,data));assertEquals("SAVE",data.cart.get("couponCode"));assertEquals(0,data.saves);}
    @Test void failedRequiredEventStopsBeforeSummary(){var data=spy(basic());doThrow(new IllegalStateException("synthetic event insert failure")).when(data).event(any(),anyMap(),any());assertThrows(IllegalStateException.class,()->engine.execute("add",Map.of("productId","00000000000000000000000a"),actor(),NOW,data));assertEquals(1,data.saves);/* Real rollback is tested only by the datastore profile. */}
    @Test void addonOrderAndNegativeAddonPricesRemainSourceCompatible(){var a=EcommerceCartEngine.addons("[{\"title\":\"Box\",\"price\":-5},{\"title\":\"Card\",\"price\":2}]");var b=new ArrayList<>(a);java.util.Collections.reverse(b);assertNotEquals(EcommerceCartEngine.addonKey(a),EcommerceCartEngine.addonKey(b));assertEquals(-5,a.get(0).get("price"));}
    @Test void oversizedQuantityAndAddonArrayFailExplicitly(){assertThrows(EcommerceValues.Rejected.class,()->EcommerceCartEngine.quantity(1_000_001));assertThrows(EcommerceValues.Rejected.class,()->EcommerceCartEngine.addons(java.util.Collections.nCopies(51,Map.of())));assertThrows(EcommerceValues.Rejected.class,()->EcommerceCartEngine.documents(Map.of("items","not an array")));}
    @Test void quoteDoesNotReserveCouponOrCreditAnyWallet(){var data=basic();data.coupon=Document.parse(ROOT.path("cases").get(24).path("before").path("coupon").toString());engine.execute("quote",Map.of("code","SAVE","items",List.of(Map.of("productId","00000000000000000000000a"))),actor(),NOW,data);assertEquals(0,data.saves);assertTrue(data.events.isEmpty());assertEquals(0,data.syncs);}
    @Test void invalidStoredNegativeQuantityCannotBeMadeMoreNegativeByAnAdd(){var data=basic();((Document)((List<?>)data.cart.get("items")).get(0)).put("quantity",-2);assertThrows(EcommerceValues.Rejected.class,()->engine.execute("add",Map.of("productId","00000000000000000000000a","quantity",1),actor(),NOW,data));assertEquals(0,data.saves);assertTrue(data.events.isEmpty());}
    @Test void checkoutSummaryRejectsInvalidSavedCouponWithoutClearingIt(){var data=basic();data.cart.put("couponCode","INVALID");assertThrows(EcommerceValues.Rejected.class,()->engine.execute("checkout-summary",Map.of(),actor(),NOW,data));assertEquals("INVALID",data.cart.get("couponCode"));assertEquals(0,data.saves);}
    @Test void internalClearKeepsActiveCartAndRemovesCouponBeforeSummary(){var data=basic();data.cart.put("couponCode","INVALID");var result=engine.execute("clear",Map.of(),actor(),NOW,data);assertEquals("ACTIVE",data.cart.get("status"));assertEquals(0,result.get("itemCount"));assertEquals("",data.cart.get("couponCode"));assertNull(data.cart.get("couponId"));assertEquals(1,data.saves);assertTrue(data.events.isEmpty());}
}
