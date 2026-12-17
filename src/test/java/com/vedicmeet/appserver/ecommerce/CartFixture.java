package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;

final class CartFixture {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();static final Date NOW=Date.from(Instant.parse(ROOT.get("time").asText()));static final String MEDIA=ROOT.get("media").asText();
    static JsonNode load(){try(var in=CartFixture.class.getResourceAsStream("/ecommerce-cart-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(){List<JsonNode> rows=new ArrayList<>();ROOT.get("cases").forEach(rows::add);return rows.stream();}
    static Document doc(JsonNode raw){return raw==null||raw.isNull()?null:Document.parse(raw.toString());}
    static Object plain(Object v){if(v instanceof ObjectId id)return id.toHexString();if(v instanceof Map<?,?> m){Map<String,Object> out=new LinkedHashMap<>();m.forEach((k,x)->out.put(String.valueOf(k),plain(x)));return out;}if(v instanceof List<?> list)return list.stream().map(CartFixture::plain).toList();return v;}
    static JsonNode canonical(Object value){return JSON.valueToTree(plain(value));}
    static class Data implements EcommerceCartEngine.Data {
        final JsonNode input;Document cart,coupon;int next=900;final List<Map<String,Object>> events=new ArrayList<>();final EcommerceCatalogModels models=new EcommerceCatalogModels(MEDIA);final List<Document> pipelines=new ArrayList<>();int saves,syncs;
        Data(JsonNode before){input=before;cart=doc(before.get("cart"));coupon=doc(before.get("coupon"));}
        public Document cart(EcommerceCartEngine.Actor actor,Date now){if(cart==null)cart=new Document("_id",new ObjectId("000000000000000000000032")).append("userId",actor.id()).append("status","ACTIVE").append("items",new ArrayList<>()).append("couponCode","").append("couponId",null).append("__v",0);return cart;}
        public ObjectId newId(){return new ObjectId(String.format("%024x",next++));}
        public void save(Document cart,Date now){saves++;this.cart=cart;}
        public Map<ObjectId,Map<String,Object>> products(Set<ObjectId> ids,Date now){Map<ObjectId,Map<String,Object>> out=new LinkedHashMap<>();for(JsonNode node:input.path("products")){Document raw=doc(node);ObjectId id=id(raw.get("_id"));if(!ids.contains(id)||!Boolean.TRUE.equals(raw.get("status"))||Boolean.TRUE.equals(raw.get("isDeleted")))continue;Map<String,Object> product=models.render("product",raw,now,false);ObjectId cat=id(raw.get("categoryId"));Object category=null;for(JsonNode c:input.path("categories"))if(Objects.equals(id(c.path("_id").asText()),cat)){category=models.render("category",new Document("_id",cat).append("title",c.path("title").asText()).append("slug",c.path("slug").asText()),now,true);break;}product.put("categoryId",category);out.put(id,product);}return out;}
        public List<Map<String,Object>> offers(Date now){List<Map<String,Object>> out=new ArrayList<>();for(JsonNode node:input.path("offers")){Document raw=doc(node);if(Boolean.TRUE.equals(raw.get("status"))&&!Boolean.TRUE.equals(raw.get("isDeleted"))&&raw.get("startsAt")!=null&&raw.get("endsAt")!=null&&!date(raw.get("startsAt")).after(now)&&!date(raw.get("endsAt")).before(now))out.add(models.render("offer",raw,now,false));}out.sort(Comparator.<Map<String,Object>>comparingDouble(o->-number(o.getOrDefault("priority",0))));return out;}
        public Document coupon(String code,Date now){if(coupon==null||!code.equals(coupon.get("code"))||!Boolean.TRUE.equals(coupon.get("status"))||Boolean.TRUE.equals(coupon.get("isDeleted"))||coupon.get("startsAt")!=null&&date(coupon.get("startsAt")).after(now)||coupon.get("endsAt")!=null&&date(coupon.get("endsAt")).before(now))return null;return new Document(coupon);}
        public long syncUsage(Document current,Date now){syncs++;long n=input.path("orderCount").asLong();coupon.put("usedCount",n);return n;}
        public List<Document> seconds(ObjectId user,List<ObjectId> consultants){pipelines.addAll(EcommerceCartStore.consultationPipeline(user,consultants));List<Document> rows=new ArrayList<>();input.path("seconds").forEach(r->rows.add(doc(r)));return rows;}
        public void event(EcommerceCartEngine.Actor actor,Map<String,Object> event,Date now){Map<String,Object> out=new LinkedHashMap<>();out.put("userId",actor.id().toHexString());out.putAll(event);out.putIfAbsent("cartItemId","");out.put("orderId",null);out.putIfAbsent("metadata",Map.of());out.put("deviceId","");out.put("platform","");events.add(out);}
    }
}
