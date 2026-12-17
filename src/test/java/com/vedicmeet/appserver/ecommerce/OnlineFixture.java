package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.*;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.payment.GatewayService;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.mockito.stubbing.Answer;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.LinkedMultiValueMap;
import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import java.util.stream.Stream;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceValues.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCartEngine.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceOnlinePlan.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceOnlineStore.*;

/** In-memory Mockito seams ONLY. This is not a Mongo emulator or real transaction proof. */
@SuppressWarnings("unchecked") final class OnlineFixture {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();static final Date NOW=Date.from(Instant.parse(ROOT.path("time").asText()));static final Clock CLOCK=Clock.fixed(NOW.toInstant(),ZoneOffset.UTC);
    static final ObjectId USER=new ObjectId("000000000000000000000003"),INTENT=new ObjectId("000000000000000000000050"),ORDER=new ObjectId("00000000000000000000005a");
    static JsonNode load(){try(var in=OnlineFixture.class.getResourceAsStream("/ecommerce-online-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(String key){List<JsonNode> rows=new ArrayList<>();ROOT.path(key).forEach(rows::add);return rows.stream();}
    static Map<String,Object> map(JsonNode value){return value==null||value.isNull()?new LinkedHashMap<>():JSON.convertValue(value,LinkedHashMap.class);}
    static Object plain(Object value){if(value instanceof Date date)return new DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(date.toInstant());if(value instanceof ObjectId id)return id.toHexString();if(value instanceof Map<?,?> m){Map<String,Object> out=new LinkedHashMap<>();m.forEach((k,v)->out.put(String.valueOf(k),plain(v)));return out;}if(value instanceof List<?> list)return list.stream().map(OnlineFixture::plain).toList();return value;}
    static JsonNode json(Object value){return JSON.valueToTree(plain(value));}
    static String number(){return "VED-"+String.format(Locale.ROOT,"%06d",Math.floorMod(NOW.getTime(),1_000_000));}
    static class Rig {
        final MongoTemplate mongo=mock(MongoTemplate.class);final Map<String,List<Document>> data=new HashMap<>();final Map<String,MongoCollection<Document>> ports=new HashMap<>();
        final EcommerceCartEngine engine=mock(EcommerceCartEngine.class);final EcommerceCartStore carts;final EcommerceCodStore cod;final EcommerceOnlineStore store;final EcommerceOrderModels models=new EcommerceOrderModels();final EcommerceOnlineGateway provider=mock(EcommerceOnlineGateway.class);
        final EcommerceWalletService owner=mock(EcommerceWalletService.class);final GatewayService gateways=mock(GatewayService.class);final EcommerceOnlineService service;final JsonNode fixture;final List<Document> providerRequests=new ArrayList<>();RuntimeException insertFailure,updateFailure;String failInsertCollection,failUpdateCollection;boolean indexed=true,capacity=true;
        Rig(JsonNode fixture){this.fixture=fixture;when(mongo.getCollection(anyString())).thenAnswer(i->collection(i.getArgument(0)));when(mongo.getCollectionNames()).thenReturn(Set.of(INTENTS,COMMANDS,CLAIMS,RECEIPTS,EcommerceWalletStore.NOTICES));
            var constants=new AppConstants("test-bucket","ap-south-1");carts=spy(new EcommerceCartStore(mongo,mock(EcommerceCatalogStore.class),mock(EcommerceCatalogService.class),constants,engine));doNothing().when(carts).fence(any());doReturn(1L).when(carts).syncUsage(any(),any());
            when(engine.execute(anyString(),anyMap(),any(),any(),any())).thenAnswer(i->{String op=i.getArgument(0);if("clear".equals(op))return Map.of();String error=fixture.path("summaryError").asText();if(!error.isEmpty())throw new Rejected(error);return new LinkedHashMap<>(map(fixture.get("currentSummary")));});
            cod=new EcommerceCodStore(mongo,carts,engine,models);var paid=new EcommerceWalletStore(mongo,carts,cod,models);store=new EcommerceOnlineStore(mongo,carts,engine,cod,models,paid);
            service=new EcommerceOnlineService(store,owner,provider,gateways,true,true,CLOCK,()->123456,()->"initiate".equals(fixture.path("action").asText())?INTENT:ORDER);
            when(gateways.getActivePaymentGateways()).thenReturn(JSON.convertValue(fixture.path("active"),List.class));when(provider.create(any())).thenAnswer(i->{providerRequests.add(copy(i.getArgument(0)));if(!fixture.path("createError").asText().isEmpty())throw new IllegalStateException(fixture.get("createError").asText());return map(fixture.get("gatewayResult"));});when(provider.signature(anyString(),anyString(),anyString())).thenReturn(fixture.path("signatureValid").asBoolean());
            when(provider.status(any(),any())).thenAnswer(i->{Document intent=i.getArgument(0);String state="RAZORPAY".equals(intent.get("gateway"))?"PAID":switch(fixture.path("providerState").asText()){case "COMPLETED"->"PAID";case "FAILED"->"FAILED";default->"PENDING";};return new EcommerceOnlineGateway.Proof(state,intent.getString("gateway"),intent.getString("gatewayOrderId"),"RAZORPAY".equals(intent.get("gateway"))?"pay_TEST":"TXN_TEST",((Number)intent.get("amountPaise")).longValue(),"INR",intent.getString("merchantOrderId"),NOW);});
            rows("users").add(new Document("_id",USER).append("name","Synthetic User").append("details",new Document("phone","9000000001").append("email","test@example.invalid")));
            Map<String,Object> summary=map(fixture.get("summary"));if(summary.get("coupon") instanceof Map<?,?>){Document coupon=new Document(object(summary.get("coupon")));coupon.put("_id",id(coupon.get("_id")));coupon.put("__v",1L);coupon.put("reservedCount",fixture.path("action").asText().equals("initiate")?0:1);rows("ecommerce_coupons").add(coupon);}
            capacity=fixture.path("capacity").asBoolean(true);
            if(!fixture.path("before").isNull()){Document intent=models.intent(map(fixture.get("before")),NOW);rows(INTENTS).add(intent);Document obs=new Document(map(fixture.get("gatewayResult")));Document command=new Document("_id",INTENT).append("binding",binding(intent)).append("createState","ATTACHED").append("createObservation",obs).append("createResponse",publicCreate(intent,obs)).append("state","ACTIVE").append("attempts",0).append("createdAt",NOW).append("nextAttemptAt",NOW);rows(COMMANDS).add(command);rows(CLAIMS).add(new Document("_id",intent.get("cartId")).append("intentId",INTENT).append("userId",USER).append("active",pending(intent)));}
            if(fixture.path("linked").asBoolean())rows(EcommerceOrderModels.collection()).add(models.document(map(fixture.path("expected").get("result")),NOW));
        }
        List<Document> rows(String collection){return data.computeIfAbsent(collection,k->new ArrayList<>());}
        Document first(String collection){return rows(collection).isEmpty()?null:rows(collection).get(0);}
        Map<String,Object> call(){var auth=mock(AuthUserService.class);when(auth.loadForHttp(any())).thenReturn(new Document("_id",USER));var controller=new EcommerceOnlineController(service,auth,mock(TokenRevocationService.class));var req=new MockHttpServletRequest();map(fixture.get("headers")).forEach(req::addHeader);var query=new LinkedMultiValueMap<String,String>();map(fixture.get("query")).forEach((k,v)->query.add(k,string(v)));var principal=new AuthPrincipal(Map.of("role","user"));Map<String,Object> input=map(fixture.get("input"));return switch(fixture.path("action").asText()){case "initiate"->controller.initiate(principal,input,query,req);case "confirm"->controller.confirm(principal,input,query,req);default->controller.fail(principal,input,query,req);};}
        MongoCollection<Document> collection(String name){return ports.computeIfAbsent(name,k->{MongoCollection<Document> c=mock(MongoCollection.class);
            when(c.find(any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0);FindIterable<Document> find=mock(FindIterable.class,RETURNS_SELF);when(find.first()).thenAnswer(x->rows(name).stream().filter(d->matches(d,q)).findFirst().map(EcommerceOnlinePlan::copy).orElse(null));when(find.into(any())).thenAnswer(x->{Collection<Document> target=x.getArgument(0);rows(name).stream().filter(d->matches(d,q)).map(EcommerceOnlinePlan::copy).forEach(target::add);return target;});return find;});
            when(c.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{Document q=i.getArgument(0),u=i.getArgument(1);Document found=rows(name).stream().filter(d->matches(d,q)).findFirst().orElse(null);if(found==null)return null;Document before=copy(found);apply(found,u,false);return ((FindOneAndUpdateOptions)i.getArgument(2)).getReturnDocument()==ReturnDocument.AFTER?copy(found):before;});
            Answer<UpdateResult> update=i->{Document q=i.getArgument(0),u=i.getArgument(1);if(name.equals(failUpdateCollection))throw updateFailure;if("ecommerce_coupons".equals(name)&&!capacity)return UpdateResult.acknowledged(0,0L,null);Document found=rows(name).stream().filter(d->matches(d,q)).findFirst().orElse(null);boolean upsert=i.getArguments().length>2&&((UpdateOptions)i.getArgument(2)).isUpsert();if(found==null&&upsert){Object oid=q.get("_id");if(rows(name).stream().anyMatch(d->Objects.equals(d.get("_id"),oid)))throw new com.mongodb.MongoWriteException(new com.mongodb.WriteError(11000,"synthetic different primary key",new org.bson.BsonDocument()),new com.mongodb.ServerAddress());found=new Document("_id",oid);apply(found,u,true);rows(name).add(found);return UpdateResult.acknowledged(0,0L,null);}if(found==null)return UpdateResult.acknowledged(0,0L,null);apply(found,u,false);return UpdateResult.acknowledged(1,1L,null);};when(c.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(update);when(c.updateOne(any(Bson.class),any(Bson.class),any(UpdateOptions.class))).thenAnswer(update);
            doAnswer(i->{if(name.equals(failInsertCollection))throw insertFailure;rows(name).add(copy(i.getArgument(0)));return null;}).when(c).insertOne(any(Document.class));
            ListIndexesIterable<Document> indexes=mock(ListIndexesIterable.class,RETURNS_SELF);when(c.listIndexes()).thenReturn(indexes);when(indexes.into(any())).thenAnswer(i->{Collection<Document> target=i.getArgument(0);if(indexed)target.add(new Document("name",name.equals(INTENTS)?"merchantOrderId_1":"orderNo_1").append("key",new Document(name.equals(INTENTS)?"merchantOrderId":"orderNo",1)).append("unique",true));return target;});return c;});}
    }
    static Object get(Map<?,?> row,String path){Object value=row;for(String key:path.split("\\.")){if(!(value instanceof Map<?,?> m))return null;value=m.get(key);}return value;}
    static boolean matches(Document row,Document q){for(var e:q.entrySet()){String key=e.getKey();Object expected=e.getValue();if("$expr".equals(key))continue;if("$or".equals(key)){if(((List<?>)expected).stream().noneMatch(v->matches(row,(Document)v)))return false;continue;}Object actual=get(row,key);if(expected instanceof Document op&&op.keySet().stream().anyMatch(v->v.startsWith("$"))){for(var condition:op.entrySet()){int compare=actual instanceof Date a&&condition.getValue() instanceof Date b?a.compareTo(b):actual instanceof Number a&&condition.getValue() instanceof Number b?Double.compare(a.doubleValue(),b.doubleValue()):0;switch(condition.getKey()){case "$in"->{if(!((List<?>)condition.getValue()).contains(actual))return false;}case "$nin"->{if(((List<?>)condition.getValue()).contains(actual))return false;}case "$ne"->{if(Objects.equals(actual,condition.getValue()))return false;}case "$gt"->{if(actual==null||compare<=0)return false;}case "$lt"->{if(actual==null||compare>=0)return false;}case "$lte"->{if(actual==null||compare>0)return false;}case "$exists"->{if((actual!=null)!=Boolean.TRUE.equals(condition.getValue()))return false;}default->throw new IllegalArgumentException("Unsupported synthetic match "+condition.getKey());}}}else if(actual instanceof Number a&&expected instanceof Number b){if(Double.compare(a.doubleValue(),b.doubleValue())!=0)return false;}else if(!Objects.equals(actual,expected))return false;}return true;}
    static void apply(Document row,Document update,boolean insert){for(var e:update.entrySet()){if("$setOnInsert".equals(e.getKey())&&!insert)continue;for(var v:((Document)e.getValue()).entrySet()){if("$unset".equals(e.getKey())){String[] keys=v.getKey().split("\\.");Map<String,Object> parent=row;for(int i=0;i<keys.length-1;i++){if(!(parent.get(keys[i]) instanceof Map<?,?> nested)){parent=null;break;}parent=(Map<String,Object>)nested;}if(parent!=null)parent.remove(keys[keys.length-1]);}else if("$inc".equals(e.getKey())){Number old=row.get(v.getKey()) instanceof Number n?n:0;row.put(v.getKey(),old.longValue()+((Number)v.getValue()).longValue());}else row.put(v.getKey(),deep(v.getValue()));}}}
}
