package com.vedicmeet.appserver.ecommerce;
import com.mongodb.client.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CatalogFixture.*;

@SuppressWarnings("unchecked") class EcommerceCatalogStoreTest {
    MongoTemplate mongo=mock(MongoTemplate.class);Map<String,MongoCollection<Document>> collections=new HashMap<>();Map<String,FindIterable<Document>> finds=new HashMap<>();Map<String,List<Document>> data=new HashMap<>();EcommerceCatalogStore store=new EcommerceCatalogStore(mongo);
    @BeforeEach void setup(){for(String model:List.of("category","product","banner","offer","review")){MongoCollection<Document> coll=mock(MongoCollection.class);FindIterable<Document> find=mock(FindIterable.class,RETURNS_SELF);collections.put(model,coll);finds.put(model,find);when(mongo.getCollection(EcommerceCatalogModels.collection(model))).thenReturn(coll);when(coll.find(any(Bson.class))).thenReturn(find);when(find.into(any())).thenAnswer(i->{Collection<Document> rows=i.getArgument(0);rows.addAll(data.getOrDefault(model,List.of()));return rows;});MongoCursor<Document> cursor=mock(MongoCursor.class);when(cursor.hasNext()).thenReturn(false);when(find.iterator()).thenReturn(cursor);}}
    Document active(){return new Document("status",true).append("isDeleted",false);}
    @Test void guestAudienceCannotBeOverriddenByQueryUserId(){store.storefront(Map.of("userId",new ObjectId()),null,NOW);var q=ArgumentCaptor.forClass(Bson.class);verify(collections.get("product")).find(q.capture());assertEquals(active().append("userScope",new Document("$ne","SPECIFIC_USERS")),q.getValue());}
    @Test void currentActorSearchAndCategoryUseConjoinedAudiencePredicate(){ObjectId actor=new ObjectId(),category=new ObjectId();store.storefront(Map.of("categoryId",category.toHexString(),"search","Test.*"),actor,NOW);var q=ArgumentCaptor.forClass(Bson.class);verify(collections.get("product")).find(q.capture());Document query=(Document)q.getValue();assertEquals(category,query.get("categoryId"));assertEquals(List.of(new Document("$or",List.of(new Document("userScope",new Document("$ne","SPECIFIC_USERS")),new Document("userIds",actor)))),query.get("$and"));assertEquals(3,query.getList("$or",Document.class).size());assertTrue(query.toJson().contains("Test.*"));}
    @Test void dateAndSortQueriesMatchDifferentBannerAndOfferRules(){store.storefront(Map.of(),null,NOW);verify(collections.get("offer")).find(active().append("startsAt",new Document("$lte",NOW)).append("endsAt",new Document("$gte",NOW)));verify(finds.get("offer")).sort(new Document("priority",-1).append("createdAt",-1));var q=ArgumentCaptor.forClass(Bson.class);verify(collections.get("banner")).find(q.capture());assertEquals(2,((Document)q.getValue()).getList("$and",Document.class).size());verify(finds.get("category")).sort(new Document("sortOrder",1).append("title",1));}
    @Test void allCatalogQueriesAreBoundedAndNoMutationOccurs(){store.storefront(Map.of(),null,NOW);for(String type:List.of("category","product","banner","offer")){verify(finds.get(type)).limit(10001);verify(finds.get(type)).maxTime(5,TimeUnit.SECONDS);verify(finds.get(type)).projection(EcommerceCatalogModels.projection(type));verify(collections.get(type),never()).updateOne(any(Bson.class),any(Bson.class));}verify(mongo,never()).getCollection("ecommerce_carts");}
    @Test void oversizeAndOversizedRegexFailInsteadOfPartialCatalog(){data.put("category",java.util.Collections.nCopies(10001,new Document()));assertThrows(EcommerceValues.Rejected.class,()->store.storefront(Map.of(),null,NOW));assertThrows(EcommerceValues.Rejected.class,()->store.storefront(Map.of("search","x".repeat(257)),null,NOW));}
    @Test void detailUsesFiftyRecentReviewsAndActiveObjectIdFilter(){ObjectId id=new ObjectId();Document raw=new Document("_id",id);store.product(id);verify(collections.get("product")).find(active().append("_id",id));store.detail(raw,NOW);verify(collections.get("review")).find(active().append("productId",id));verify(finds.get("review")).sort(new Document("sortOrder",1).append("reviewDate",-1).append("createdAt",-1));verify(finds.get("review")).limit(50);}
    @Test void duplicateProductCategoryReferencesAreFetchedAsOneBatch(){ObjectId category=new ObjectId();store.references(List.of(new Document("categoryId",category),new Document("categoryId",category.toHexString()),new Document("categoryId",null)));verify(collections.get("category")).find(new Document("_id",new Document("$in",List.of(category))));verify(finds.get("category")).projection(new Document("_id",1).append("title",1).append("slug",1));}
}
