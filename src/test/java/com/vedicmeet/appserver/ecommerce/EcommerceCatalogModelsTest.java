package com.vedicmeet.appserver.ecommerce;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.CatalogFixture.*;
class EcommerceCatalogModelsTest {
    EcommerceCatalogModels model=new EcommerceCatalogModels(MEDIA);
    @Test void fiveActualSchemaCollectionsNotGuessed(){for(String name:List.of("product","category","banner","offer","review"))assertTrue(EcommerceCatalogModels.collection(name).startsWith("ecommerce_"));assertEquals("ecommerce_categories",EcommerceCatalogModels.collection("category"));assertEquals("ecommerce_reviews",EcommerceCatalogModels.collection("review"));}
    @Test void selectedCategoryCannotInventUnselectedDefaults(){var selected=model.render("category",new Document("_id",new ObjectId()).append("title","Test").append("slug","test"),NOW,true);assertFalse(selected.containsKey("status"));assertFalse(selected.containsKey("description"));assertEquals("",selected.get("imageUrl"));assertNotNull(selected.get("id"));}
    @Test void unknownDateMetadataIsNotInvented(){var p=model.render("product",new Document("_id",new ObjectId()).append("price",100),NOW,false);assertFalse(p.containsKey("createdAt"));assertFalse(p.containsKey("__v"));assertEquals(List.of(),p.get("addons"));assertEquals(0,p.get("stock"));}
    @Test void nullArraysRemainNullButVirtualsAreEmpty(){var p=model.render("product",new Document("images",null).append("addons",null),NOW,false);assertNull(p.get("images"));assertNull(p.get("addons"));assertEquals(List.of(),p.get("imageUrls"));assertEquals("",p.get("primaryImageUrl"));}
    @Test void numericBoolAndInvalidNumberCastsMatchHydrationNotValidation(){var p=model.render("product",new Document("status",1d).append("price","bad").append("stock",-4),NOW,false);assertEquals(true,p.get("status"));assertFalse(p.containsKey("price"));assertEquals(-4,p.get("stock"),"Read hydration must not apply write min validators");}
    @Test void embeddedAddonsGetOnlyTheirSchemaDefaults(){var p=model.render("product",new Document("addons",List.of(new Document("title","Test").append("price","2.5").append("privateNote","remove"))),NOW,false);var addon=(Map<?,?>)((List<?>)p.get("addons")).get(0);assertEquals(2.5,addon.get("price"));assertEquals("",addon.get("description"));assertEquals(true,addon.get("status"));assertFalse(addon.containsKey("_id"));assertFalse(addon.containsKey("privateNote"));}
    @Test void scalarImagesBecomeArrayAndSourcePrefixIsNotNormalized(){var p=model.render("product",new Document("images","https://other.example.invalid/test.jpg"),NOW,false);assertEquals(List.of(MEDIA+"https://other.example.invalid/test.jpg"),p.get("imageUrls"));}
    @Test void nonfinitePricingFailsClosedRatherThanProducingNullMoney(){assertThrows(EcommerceValues.Rejected.class,()->model.render("product",new Document("price",Double.POSITIVE_INFINITY),NOW,false));}
    @Test void numberAndPlatformCoercionsKeepSourceOrder(){assertEquals(100,EcommerceValues.number("0x64"));assertEquals(0,EcommerceValues.number(null));assertEquals("ios",EcommerceValues.platform("diosandroid"));assertEquals("default",EcommerceValues.platform("web"));}
    @Test void rawMongoProjectionCannotLoadAnUnknownPrivateField(){assertFalse(EcommerceCatalogModels.projection("product").containsKey("device"));assertTrue(EcommerceCatalogModels.projection("product").containsKey("userIds"));}
}
