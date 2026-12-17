package com.vedicmeet.appserver.ecommerce;

import com.vedicmeet.appserver.config.AppConstants;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Clock;
import java.math.*;
import java.util.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

@Service
public class EcommerceCatalogService {
    private final EcommerceCatalogStore store;private final EcommerceCatalogModels models;private final Clock clock;
    @Autowired public EcommerceCatalogService(EcommerceCatalogStore store,AppConstants constants){this(store,constants,Clock.systemUTC());}
    public EcommerceCatalogService(EcommerceCatalogStore store,AppConstants constants,Clock clock){this(store,new EcommerceCatalogModels(constants.mediaUrl),clock);}
    /** Explicit synthetic-model seam for pinned-source comparisons; Spring uses AppConstants above. */
    EcommerceCatalogService(EcommerceCatalogStore store,EcommerceCatalogModels models,Clock clock){this.store=store;this.models=models;this.clock=clock;}
    public Map<String,Object> storefront(Map<String,Object> input,ObjectId actor){return storefront(input,actor,new Date(clock.millis()));}
    Map<String,Object> storefront(Map<String,Object> input,ObjectId actor,Date now){var data=store.storefront(input,actor,now);String platform=platform(first(input.get("platform"),input.get("appPlatform"),input.get("deviceType")));List<Map<String,Object>> offers=data.offers().stream().map(o->models.render("offer",o,now,false)).toList();return Map.of("categories",data.categories().stream().map(c->models.render("category",c,now,false)).toList(),"banners",data.banners().stream().map(b->models.render("banner",b,now,false)).toList(),"products",data.products().stream().map(p->EcommerceCatalogPricing.apply(product(p,data.references(),now),offers,actor==null?"":actor.toHexString(),platform)).toList());}
    public Map<String,Object> productDetail(Object rawId,Map<String,Object> input,ObjectId actor){return productDetail(rawId,input,actor,new Date(clock.millis()));}
    Map<String,Object> productDetail(Object rawId,Map<String,Object> input,ObjectId actor,Date now){ObjectId id=id(rawId);if(id==null)throw new Rejected("PRODUCT_NOT_FOUND");Document raw=store.product(id);if(raw==null||!EcommerceCatalogPricing.visible(models.render("product",raw,now,false),actor==null?"":actor.toHexString()))throw new Rejected("PRODUCT_NOT_FOUND");var data=store.detail(raw,now);List<Map<String,Object>> offers=data.offers().stream().map(o->models.render("offer",o,now,false)).toList(),reviews=data.reviews().stream().map(r->models.render("review",r,now,false)).toList();String platform=platform(first(input.get("platform"),input.get("appPlatform"),input.get("deviceType")));Map<String,Object> result=EcommerceCatalogPricing.apply(product(raw,data.references(),now),offers,actor==null?"":actor.toHexString(),platform);double sum=0;for(Map<String,Object> review:reviews)sum+=number(first(review.get("rating"),0));double average=reviews.isEmpty()?0:new BigDecimal(sum/reviews.size()).setScale(1,RoundingMode.HALF_UP).doubleValue();result.put("reviews",reviews);result.put("reviewSummary",Map.of("averageRating",numeric(average),"reviewCount",reviews.size()));return result;}
    Map<String,Object> product(Document raw,Map<ObjectId,Document> references,Date now){Map<String,Object> value=models.render("product",raw,now,false);if(value.containsKey("categoryId")){ObjectId id=id(raw.get("categoryId"));Document category=id==null?null:references.get(id);value.put("categoryId",category==null?null:models.render("category",category,now,true));}return value;}
}
