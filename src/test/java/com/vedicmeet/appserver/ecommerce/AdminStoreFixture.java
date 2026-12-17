package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.springframework.mock.web.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.util.stream.Stream;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

/** Offline interaction seams; not a Mongo population/aggregate/transaction emulator. */
final class AdminStoreFixture {
    static final JsonNode ROOT=load();static final ObjectId ADMIN=CancelFixture.ADMIN;
    static JsonNode load(){try(var in=AdminStoreFixture.class.getResourceAsStream("/ecommerce-admin-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(){List<JsonNode> c=new ArrayList<>();ROOT.path("cases").forEach(c::add);return c.stream();}
    static JsonNode fixture(String name){return cases().filter(c->name.equals(c.path("name").asText())).findFirst().orElseThrow();}
    static final class Rig {
        final OnlineFixture.Rig core=new OnlineFixture.Rig(OnlineFixture.cases("cases").filter(c->"init PHONEPE".equals(c.path("name").asText())).findFirst().orElseThrow());
        final EcommerceAdminModels models=new EcommerceAdminModels(ROOT.path("media").asText());final MediaUploadService media=mock(MediaUploadService.class);final EcommerceHistoryService owner=mock(EcommerceHistoryService.class);final EcommerceAdminStore store;final EcommerceAdminService service;final EcommerceAdminController controller;final JsonNode fixture;final AuthUserService auth=mock(AuthUserService.class);final TokenRevocationService revoked=mock(TokenRevocationService.class);final CryptoService crypto=mock(CryptoService.class);final List<List<Document>> pipelines=new ArrayList<>();
Rig(JsonNode c){fixture=c;core.data.clear();c.path("before").fields().forEachRemaining(e->{for(JsonNode row:e.getValue())core.rows(EcommerceAdminModels.collection(e.getKey())).add("order".equals(e.getKey())?core.models.document(map(row),NOW):models.hydrate(e.getKey(),map(row),NOW));});core.rows("admins").add(new Document("_id",ADMIN).append("status",true).append("isDeleted",false));Set<String> namespaces=new HashSet<>(List.of("admins","users","consultants","wallet_transactions","ecommerce_orders","ecommerce_events",com.vedicmeet.appserver.config.AppConstants.Collections.JAVA_MEDIA_RECONCILIATION,EcommerceWalletStore.NOTICES));EcommerceAdminPlan.WRITABLE.forEach(t->namespaces.add(EcommerceAdminModels.collection(t)));when(core.mongo.getCollectionNames()).thenReturn(namespaces);
            when(core.collection("admins").findOneAndUpdate(any(Bson.class),any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0),u=i.getArgument(1);Document row=core.rows("admins").stream().filter(d->OnlineFixture.matches(d,q)).findFirst().orElse(null);if(row==null)return null;Document before=EcommerceOnlinePlan.copy(row);OnlineFixture.apply(row,u,false);return before;});
            for(String type:EcommerceAdminPlan.WRITABLE){var col=core.collection(EcommerceAdminModels.collection(type));when(col.countDocuments(any(Bson.class),any(CountOptions.class))).thenAnswer(i->core.rows(EcommerceAdminModels.collection(type)).stream().filter(d->OnlineFixture.matches(d,i.getArgument(0))).count());}
            when(core.collection("ecommerce_orders").countDocuments(any(Bson.class),any(CountOptions.class))).thenAnswer(i->core.rows("ecommerce_orders").stream().filter(d->OnlineFixture.matches(d,i.getArgument(0))).count());
            for(String name:namespaces){var col=core.collection(name);doAnswer(i->{Document q=i.getArgument(0);FindIterable<Document> find=mock(FindIterable.class,RETURNS_SELF);var projected=new java.util.concurrent.atomic.AtomicReference<Document>();when(find.projection(any(Bson.class))).thenAnswer(a->{projected.set(a.getArgument(0));return find;});java.util.function.Supplier<List<Document>> rows=()->core.rows(name).stream().filter(d->OnlineFixture.matches(d,q)).map(d->projection(d,projected.get())).toList();when(find.first()).thenAnswer(a->rows.get().isEmpty()?null:rows.get().get(0));when(find.into(any())).thenAnswer(a->{Collection<Document> out=a.getArgument(0);out.addAll(rows.get());return out;});when(find.iterator()).thenAnswer(a->{var iter=rows.get().iterator();MongoCursor<Document> cursor=mock(MongoCursor.class);when(cursor.hasNext()).thenAnswer(x->iter.hasNext());when(cursor.next()).thenAnswer(x->iter.next());return cursor;});return find;}).when(col).find(any(Bson.class));}
            when(core.collection("ecommerce_events").aggregate(anyList())).thenAnswer(i->{List<Document> pipeline=i.getArgument(0);pipelines.add(pipeline);AggregateIterable<Document> result=mock(AggregateIterable.class,RETURNS_SELF);List<Document> groups=new ArrayList<>();for(JsonNode g:c.path("groups"))groups.add(new Document(map(g)));when(result.into(any())).thenAnswer(a->{Collection<Document> out=a.getArgument(0);out.addAll(groups);return out;});when(result.first()).thenReturn(new Document("total",groups.size()));return result;});
            when(media.upload(any(MultipartFile.class),anyString())).thenAnswer(i->"synthetic/"+i.getArgument(1)+"/"+((MultipartFile)i.getArgument(0)).getOriginalFilename());
            store=new EcommerceAdminStore(core.mongo,models,new EcommerceOrderFinanceStore(core.mongo,core.carts,core.models));service=new EcommerceAdminService(store,models,core.models,media,owner,true,true,"java",CLOCK);when(auth.loadForHttp(any())).thenReturn(new Document("_id",ADMIN));controller=new EcommerceAdminController(service,new EcommerceAdminValidation(crypto),auth,revoked);
        }
        EcommerceCancelPlan.Admin admin(){return new EcommerceCancelPlan.Admin(ADMIN,"admin",null);}
        ResponseEntity<Map<String,Object>> call(){String method=fixture.path("method").asText(),type=fixture.path("type").asText();AuthPrincipal p=new AuthPrincipal(Map.of("role","admin"));Map<String,Object> input=map(fixture.get("input"));Map<String,String> query=new LinkedHashMap<>();map(fixture.get("query")).forEach((k,v)->query.put(k,stringValue(v)));if("get".equals(method)){// Direct entry permits validating actual JSON query types before servlet stringification.
                try{new EcommerceAdminValidation(crypto).validate("list",map(fixture.get("query")));}catch(EcommerceAdminValidation.Invalid bad){return ResponseEntity.badRequest().body(Map.of("code",400,"success",false,"error",false,"message",bad.getMessage(),"result",List.of()));}return controller.list(p,query);}
            if("delete".equals(method))return controller.remove(p,query.get("type"),"000000000000000000000064",query);
            if("status".equals(type))return controller.status(p,input);
            MockHttpServletRequest request=new MockHttpServletRequest(method.toUpperCase(Locale.ROOT),"/v2/admin/ecommerce/"+type);if(fixture.path("files").isEmpty())return "post".equals(method)?controller.create(p,input,request):controller.update(p,input,request);
            MockMultipartHttpServletRequest multipart=new MockMultipartHttpServletRequest();multipart.setMethod(method.toUpperCase(Locale.ROOT));multipart.setRequestURI(request.getRequestURI());input.forEach((k,v)->multipart.addParameter(k,stringValue(v)));fixture.path("files").fields().forEachRemaining(e->{List<JsonNode> values=e.getValue().isArray()?new ArrayList<>():List.of(e.getValue());if(e.getValue().isArray())e.getValue().forEach(values::add);for(JsonNode f:values)multipart.addFile(new MockMultipartFile(e.getKey(),f.path("name").asText(),"image/jpeg",new byte[]{1}));});return controller.form(p,multipart);
        }
        static String stringValue(Object v){return EcommerceValues.string(v);}
        static Document projection(Document row,Document fields){if(fields==null)return EcommerceOnlinePlan.copy(row);Document result=new Document();if(row.containsKey("_id"))result.put("_id",row.get("_id"));for(String key:fields.keySet()){String top=key.split("\\.")[0];if(row.containsKey(top))result.put(top,EcommerceOnlinePlan.deep(row.get(top)));}return result;}
    }
}
