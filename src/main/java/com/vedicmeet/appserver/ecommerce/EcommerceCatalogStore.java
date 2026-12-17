package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

/** Bounded read-only model queries and batched category population; no cart/order/PSP effects. */
@Repository
public class EcommerceCatalogStore {
    public record Catalog(List<Document> categories,List<Document> banners,List<Document> products,List<Document> offers,Map<ObjectId,Document> references){}
    public record Detail(Document product,List<Document> offers,List<Document> reviews,Map<ObjectId,Document> references){}
    private final MongoTemplate mongo;public EcommerceCatalogStore(MongoTemplate mongo){this.mongo=mongo;}
    public Catalog storefront(Map<String,Object> input,ObjectId actor,Date now){
        Document product=active();if(actor==null)product.put("userScope",new Document("$ne","SPECIFIC_USERS"));else product.put("$and",List.of(new Document("$or",List.of(new Document("userScope",new Document("$ne","SPECIFIC_USERS")),new Document("userIds",actor)))));
        ObjectId category=id(input.get("categoryId"));if(category!=null)product.put("categoryId",category);if(truthy(input.get("search"))){if(!(input.get("search") instanceof String search)||search.length()>256)throw new Rejected("INVALID_CATALOG_SEARCH");List<Document> ors=new ArrayList<>();for(String field:List.of("title","shortDescription","tags"))ors.add(new Document(field,new Document("$regex",search).append("$options","i")));product.put("$or",ors);}
        List<Document> categories=read("category",active(),new Document("sortOrder",1).append("title",1),10000);
        Document banner=active().append("$and",List.of(new Document("$or",List.of(new Document("startsAt",null),new Document("startsAt",new Document("$lte",now)))),new Document("$or",List.of(new Document("endsAt",null),new Document("endsAt",new Document("$gte",now))))));
        List<Document> banners=read("banner",banner,new Document("sortOrder",1).append("createdAt",-1),10000),products=read("product",product,new Document("sortOrder",1).append("createdAt",-1),10000),offers=offers(now);
        return new Catalog(categories,banners,products,offers,references(products));
    }
    public Document product(ObjectId id){return mongo.getCollection(EcommerceCatalogModels.collection("product")).find(active().append("_id",id)).projection(EcommerceCatalogModels.projection("product")).maxTime(5,TimeUnit.SECONDS).first();}
    public Detail detail(Document product,Date now){ObjectId id=id(product.get("_id"));List<Document> offers=offers(now);List<Document> reviews=mongo.getCollection(EcommerceCatalogModels.collection("review")).find(active().append("productId",id)).projection(EcommerceCatalogModels.projection("review")).sort(new Document("sortOrder",1).append("reviewDate",-1).append("createdAt",-1)).limit(50).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());return new Detail(product,offers,reviews,references(List.of(product)));}
    public Map<ObjectId,Document> references(List<Document> products){Set<ObjectId> ids=new LinkedHashSet<>();for(Document p:products){ObjectId id=id(p.get("categoryId"));if(id!=null)ids.add(id);}if(ids.isEmpty())return Map.of();Map<ObjectId,Document> refs=new HashMap<>();for(Document d:mongo.getCollection(EcommerceCatalogModels.collection("category")).find(new Document("_id",new Document("$in",new ArrayList<>(ids)))).projection(new Document("_id",1).append("title",1).append("slug",1)).maxTime(5,TimeUnit.SECONDS))refs.put(d.getObjectId("_id"),d);return refs;}
    private List<Document> offers(Date now){return read("offer",active().append("startsAt",new Document("$lte",now)).append("endsAt",new Document("$gte",now)),new Document("priority",-1).append("createdAt",-1),10000);}
    private List<Document> read(String model,Document query,Document sort,int max){List<Document> rows=mongo.getCollection(EcommerceCatalogModels.collection(model)).find(query).projection(EcommerceCatalogModels.projection(model)).sort(sort).limit(max+1).maxTime(5,TimeUnit.SECONDS).into(new ArrayList<>());if(rows.size()>max)throw new Rejected("CATALOG_RESULT_LIMIT_REVIEW");return rows;}
    private static Document active(){return new Document("status",true).append("isDeleted",false);}
}
