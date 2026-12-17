package com.vedicmeet.appserver.ecommerce;
import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CatalogFixture.*;
class EcommerceCatalogServiceTest {
    EcommerceCatalogStore store=mock(EcommerceCatalogStore.class);EcommerceCatalogService service=new EcommerceCatalogService(store,new AppConstants(MEDIA,"test"),CLOCK);ObjectId id=new ObjectId();
    @Test void malformedIdDoesNotReachMongo(){assertThrows(EcommerceValues.Rejected.class,()->service.productDetail("bad",Map.of(),null));verifyNoInteractions(store);}
    @Test void missingAndAudienceExcludedProductsUseSameError(){when(store.product(id)).thenReturn(null);assertEquals("PRODUCT_NOT_FOUND",assertThrows(EcommerceValues.Rejected.class,()->service.productDetail(id,Map.of(),null)).getMessage());when(store.product(id)).thenReturn(new Document("_id",id).append("userScope","SPECIFIC_USERS").append("userIds",List.of(new ObjectId())));assertEquals("PRODUCT_NOT_FOUND",assertThrows(EcommerceValues.Rejected.class,()->service.productDetail(id,Map.of(),null)).getMessage());verify(store,never()).detail(any(),any());}
    @Test void detailAverageUsesJsBinaryToFixedOneNotDecimalHalfUp(){Document p=new Document("_id",id).append("price",100);when(store.product(id)).thenReturn(p);when(store.detail(eq(p),any())).thenReturn(new EcommerceCatalogStore.Detail(p,List.of(),List.of(new Document("rating",2.5),new Document("rating",2.6)),Map.of()));var out=service.productDetail(id,Map.of(),null);assertEquals(2.5,((Map<?,?>)out.get("reviewSummary")).get("averageRating"));}
    @Test void missingCategoryReferenceBecomesNullNotAReusedRawId(){Document p=new Document("_id",id).append("categoryId",new ObjectId()).append("price",100);when(store.product(id)).thenReturn(p);when(store.detail(eq(p),any())).thenReturn(new EcommerceCatalogStore.Detail(p,List.of(),List.of(),Map.of()));var out=service.productDetail(id,Map.of(),null);assertTrue(out.containsKey("categoryId"));assertNull(out.get("categoryId"));assertEquals(Map.of("averageRating",0,"reviewCount",0),out.get("reviewSummary"));}
    @Test void sourceZeroDiscountOfferIsStillPresent(){var p=Map.<String,Object>of("_id",id.toHexString(),"price",100);var offer=Map.<String,Object>of("scope","ALL_PRODUCTS","discountType","FLAT","discountValue",0);var result=EcommerceCatalogPricing.apply(p,List.of(offer),"","default");assertNotNull(result.get("offer"));assertEquals(100,result.get("finalPrice"));}
    @Test void productUserScopeNeverUsesARequestedUserId(){var p=Map.<String,Object>of("userScope","SPECIFIC_USERS","userIds",List.of(id.toHexString()));assertFalse(EcommerceCatalogPricing.visible(p,""));assertTrue(EcommerceCatalogPricing.visible(p,id.toHexString()));}
    @Test void springConstructorUsesTheConfiguredDerivedS3MediaBase(){Document p=new Document("_id",id).append("price",100).append("images",List.of("test.jpg"));when(store.product(id)).thenReturn(p);when(store.detail(eq(p),any())).thenReturn(new EcommerceCatalogStore.Detail(p,List.of(),List.of(),Map.of()));var constants=new AppConstants("catalog-fixtures","test");var configured=new EcommerceCatalogService(store,constants,CLOCK);assertEquals(constants.mediaUrl+"test.jpg",configured.productDetail(id,Map.of(),null).get("primaryImageUrl"));}
}
