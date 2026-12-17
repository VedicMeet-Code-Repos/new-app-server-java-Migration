package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import java.util.*;
import java.util.stream.Stream;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.*;

/** Synthetic interaction seam,not a Mongo transaction/rounding/rollback emulator. */
final class CancelFixture {
    static final ObjectId ADMIN=new ObjectId("000000000000000000000007");static final JsonNode ROOT=load();
    static JsonNode load(){try(var in=CancelFixture.class.getResourceAsStream("/ecommerce-cancel-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(){List<JsonNode> rows=new ArrayList<>();ROOT.path("cases").forEach(rows::add);return rows.stream();}
    static JsonNode fixture(String name){return cases().filter(c->name.equals(c.path("name").asText())).findFirst().orElseThrow();}
    static final class Rig {
        final OnlineFixture.Rig core=new OnlineFixture.Rig(OnlineFixture.cases("cases").filter(c->"init PHONEPE".equals(c.path("name").asText())).findFirst().orElseThrow());final EcommerceOrderModels models=new EcommerceOrderModels();final EcommerceCancelStore store;final EcommerceShippingGateway gateway=mock(EcommerceShippingGateway.class);final EcommerceHistoryService owner=mock(EcommerceHistoryService.class);final EcommerceCancelService service;final JsonNode fixture;final List<Document> refundQueries=new ArrayList<>();final List<List<?>> refundPipelines=new ArrayList<>();int refundCalls;
        Rig(JsonNode fixture){this.fixture=fixture;core.data.clear();if(!fixture.path("missing").asBoolean())core.rows("ecommerce_orders").add(models.document(map(fixture.get("before")),NOW));core.rows("admins").add(new Document("_id",ADMIN).append("status",true).append("isDeleted",false));core.rows("users").add(new Document("_id",USER).append("wallet",100).append("status",false).append("isDeleted",true));core.rows("consultants").add(new Document("_id",new ObjectId("000000000000000000000046")).append("wallet",100));for(JsonNode row:fixture.path("opening"))core.rows("wallet_transactions").add(models.ledger(map(row),NOW));ObjectId coupon=EcommerceValues.id(fixture.path("before").path("couponId").asText());if(coupon!=null)core.rows("ecommerce_coupons").add(new Document("_id",coupon).append("__v",0).append("code","SAVE").append("usedCount",1));
            when(core.mongo.getCollectionNames()).thenReturn(Set.of(COMMANDS,"ecommerce_orders","admins","users","consultants","wallet_transactions"));
            when(core.collection("admins").findOneAndUpdate(any(Bson.class),any(Bson.class))).thenAnswer(i->{Document q=i.getArgument(0),u=i.getArgument(1);Document found=core.rows("admins").stream().filter(d->OnlineFixture.matches(d,q)).findFirst().orElse(null);if(found==null)return null;Document before=EcommerceOnlinePlan.copy(found);OnlineFixture.apply(found,u,false);return before;});
            when(core.collection("ecommerce_orders").countDocuments(any(Bson.class),any(com.mongodb.client.model.CountOptions.class))).thenAnswer(i->core.rows("ecommerce_orders").stream().filter(d->OnlineFixture.matches(d,i.getArgument(0))).count());
            when(core.collection("users").findOneAndUpdate(any(Bson.class),anyList(),any(FindOneAndUpdateOptions.class))).thenAnswer(i->{Document q=i.getArgument(0);refundQueries.add(q);refundPipelines.add(i.getArgument(1));Document user=core.rows("users").stream().filter(r->OnlineFixture.matches(r,q)).findFirst().orElse(null);if(user==null)return null;refundCalls++;user.put("wallet",fixture.path("walletAfter").asDouble());return EcommerceOnlinePlan.copy(user);});
            var shares=new EcommerceOrderFinanceStore(core.mongo,core.carts,models);store=new EcommerceCancelStore(core.mongo,models,shares);service=new EcommerceCancelService(store,gateway,models,owner,true,true,CLOCK);
            when(gateway.cancel(any())).thenAnswer(i->proof(i.getArgument(0),"CONFIRMED"));when(gateway.inspect(any())).thenAnswer(i->proof(i.getArgument(0),"CONFIRMED"));
        }
        EcommerceShippingGateway.Proof proof(Document order,String state){return new EcommerceShippingGateway.Proof(state,providerId(order),channel(order),NOW);}
        Admin admin(){return new Admin(ADMIN,"admin",null);}
        Document order(){return core.first("ecommerce_orders");}Document command(){return core.first(COMMANDS);}
        Map<String,Object> call(){var auth=mock(com.vedicmeet.appserver.security.AuthUserService.class);when(auth.loadForHttp(any())).thenReturn(new Document("_id",ADMIN));return new EcommerceCancelController(service,auth,mock(com.vedicmeet.appserver.security.TokenRevocationService.class)).cancel(new com.vedicmeet.appserver.security.AuthPrincipal(Map.of("role","admin","_id",ADMIN.toHexString())),map(fixture.get("input")));}
    }
}
