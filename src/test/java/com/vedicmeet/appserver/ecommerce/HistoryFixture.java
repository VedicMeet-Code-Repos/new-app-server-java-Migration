package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.util.*;
import java.util.stream.Stream;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

/** Synthetic BSON interaction seams reused from online tests. NOT a Mongo/transaction emulator. */
final class HistoryFixture {
    static final JsonNode ROOT=load();
    static JsonNode load(){try(var in=HistoryFixture.class.getResourceAsStream("/ecommerce-history-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(){List<JsonNode> rows=new ArrayList<>();ROOT.path("cases").forEach(rows::add);return rows.stream();}
    static JsonNode fixture(String name){return cases().filter(c->name.equals(c.path("name").asText())).findFirst().orElseThrow();}
    static final class Rig {
        final OnlineFixture.Rig core=new OnlineFixture.Rig(OnlineFixture.cases("cases").filter(c->"init PHONEPE".equals(c.path("name").asText())).findFirst().orElseThrow());
        final EcommerceOrderModels models=new EcommerceOrderModels();final EcommerceHistoryStore reads;final EcommerceOrderFinanceStore finance;final EcommerceHistoryService service;final AuthUserService auth=mock(AuthUserService.class);final TokenRevocationService revoked=mock(TokenRevocationService.class);final EcommerceHistoryController controller;final JsonNode fixture;
        Rig(JsonNode fixture){this.fixture=fixture;core.data.clear();for(JsonNode row:fixture.path("before"))core.rows(EcommerceOrderModels.collection()).add(models.document(map(row),NOW));for(JsonNode row:fixture.path("openingLedgers"))core.rows("wallet_transactions").add(models.ledger(map(row),NOW));core.rows("consultants").add(new Document("_id",new ObjectId("000000000000000000000046")).append("wallet",100));
            reads=spy(new EcommerceHistoryStore(core.mongo));
            doAnswer(i->{ObjectId user=i.getArgument(0);int offset=i.getArgument(1),limit=i.getArgument(2);List<Document> all=core.rows(EcommerceOrderModels.collection()).stream().filter(r->user.equals(r.get("userId"))).sorted(Comparator.comparing((Document d)->(Date)d.get("createdAt")).reversed()).toList();return new EcommerceHistoryStore.Page(all.stream().skip(offset).limit(limit).map(EcommerceOnlinePlan::copy).toList(),all.size());}).when(reads).list(any(),anyInt(),anyInt());
            finance=new EcommerceOrderFinanceStore(core.mongo,core.carts,models);service=new EcommerceHistoryService(reads,finance,models,core.owner,true,true,"java",CLOCK);when(auth.loadForHttp(any())).thenReturn(new Document("_id",USER));controller=new EcommerceHistoryController(service,auth,revoked);
        }
        EcommerceCartEngine.Actor actor(){return new EcommerceCartEngine.Actor(USER,"user");}
        Document order(){return core.first(EcommerceOrderModels.collection());}
        Map<String,Object> call(){AuthPrincipal principal=fixture.path("guest").asBoolean()?null:new AuthPrincipal(Map.of("role","user"));return "list".equals(fixture.path("action").asText())?controller.list(principal,map(fixture.path("query"))):controller.detail(principal,fixture.path("id").asText());}
        List<Document> ledger(){return core.rows("wallet_transactions");}
    }
}
