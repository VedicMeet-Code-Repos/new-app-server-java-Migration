package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.config.JacksonConfig;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual Node/controller/Joi/Mongoose-populate goldens; mocked storage/consume. Not transaction proof. */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class ActiveOfferNodeParityTest {
    static final ObjectMapper JSON=new ObjectMapper(),WIRE;
    static final JsonNode ROOT;
    static {
        try(var input=ActiveOfferNodeParityTest.class.getResourceAsStream("/active-offer-node-735a12d.json")){
            ROOT=JSON.readTree(Objects.requireNonNull(input));
        }catch(Exception failure){throw new ExceptionInInitializerError(failure);}
        var builder=Jackson2ObjectMapperBuilder.json();new JacksonConfig().mongoJsonCustomizer().customize(builder);WIRE=builder.build();
    }
    static Stream<JsonNode> cases(){return StreamSupport.stream(ROOT.path("cases").spliterator(),false);}
    static JsonNode named(String name){return cases().filter(c->name.equals(c.path("name").asText())).findFirst().orElseThrow();}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceResultAndSentinelFailureMatch(JsonNode c)throws Exception{
        var rig=new Fixture(c);
        if(c.path("threw").asBoolean())assertEquals(c.path("error").asText(),assertThrows(RuntimeException.class,rig::invoke).getMessage());
        else assertEquals(canonical(c.path("expected")),canonical(rig.invoke()),c.path("name").asText());
    }
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceAggregateAndPopulateReadShapesMatch(JsonNode c)throws Exception{
        var rig=new Fixture(c);try{rig.invoke();}catch(RuntimeException failure){assertTrue(c.path("threw").asBoolean());}
        assertEquals(canonical(c.path("queries")),canonical(JSON.valueToTree(rig.queries)),c.path("name").asText());
        // The consume adapter is isolated; these scenarios never enter the old stale-state write branch.
        verify(rig.states,never()).updateOne(any(Bson.class),any(Bson.class));
        verify(rig.states,never()).updateMany(any(Bson.class),any(Bson.class));
        verify(rig.coupons,never()).updateMany(any(Bson.class),any(Bson.class));verifyNoInteractions(rig.lock);
    }
    @Test void pinnedSourceLibrariesAndCaseCountAreExplicit(){
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",ROOT.path("sourceCommit").asText());
        assertEquals("17.13.3",ROOT.path("joiVersion").asText());assertEquals("8.14.1",ROOT.path("mongooseVersion").asText());
        assertTrue(ROOT.path("mongooseNpmLockIntegrityMatched").asBoolean());
        assertEquals(6,ROOT.path("sourceHashes").size());assertEquals(53,ROOT.path("cases").size());
    }
    @Test void fullRuleAndVariantsAreCopiedWithoutAliasingTheStoredRule()throws Exception{
        var rig=new Fixture(named("best-full-rule"));var before=encode(rig.fullRule);rig.invoke();assertEquals(before,encode(rig.fullRule));
        var result=(Map<?,?>)rig.service.getActiveOffer(ROOT.path("actor").asText());var out=(Document)result.get("offer");
        assertNotSame(rig.fullRule,out);var variants=out.getList("variants",Document.class);
        assertEquals(3,variants.size());assertNotSame(variants.get(1),variants.get(2));
        variants.get(1).put("price",999);assertEquals(5,((Number)rig.variants.get(0).get("price")).intValue());
    }
    static JsonNode encode(Object value){
        // These fixtures keep literal Mongo operators verbatim. The segment fixture codec escapes
        // one-key $literal maps for its broader arbitrary-value corpus; do not mix the two codecs.
        if(value==null)return com.fasterxml.jackson.databind.node.NullNode.instance;
        if(value instanceof Date date)return JSON.createObjectNode().put("$date",new java.time.format.DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(date.toInstant()));
        if(value instanceof ObjectId id)return JSON.createObjectNode().put("$oid",id.toHexString());
        if(value instanceof Map<?,?> map){var out=JSON.createObjectNode();map.forEach((k,v)->out.set(String.valueOf(k),encode(v)));return out;}
        if(value instanceof List<?> list){var out=JSON.createArrayNode();list.forEach(v->out.add(encode(v)));return out;}
        return JSON.valueToTree(value);
    }
    @Test void literalMongoOperatorsAreNotMistakenForFixtureEscapeTags(){
        var out=encode(new Document("type",new Document("$literal","COUPON")));
        assertEquals("COUPON",out.path("type").path("$literal").asText());assertEquals(1,out.path("type").size());
    }
    @Test void bestOfferSortPrecedenceStaysPriorityThenPrice(){
        var service=new Fixture(named("no-offers")).service;
        var sort=service.eligiblePipeline(new ObjectId(ROOT.path("actor").asText()),new Date(),0,List.of()).get(8).get("$sort",Document.class);
        assertEquals(List.of("display.priority","pricePerMinute"),new ArrayList<>(sort.keySet()));
    }
    static JsonNode canonical(JsonNode value){return OfferSegmentNodeParityTest.canonical(value);}
    @SuppressWarnings("unchecked") static final class Fixture {
        final JsonNode spec;final Document user,fullRule,alreadyActive;final List<Document> eligible,active,couponRows,variants;
        final MongoTemplate mongo=mock(MongoTemplate.class);final OfferLockService lock=mock(OfferLockService.class);
        final UserSegmentService segments=mock(UserSegmentService.class);final OfferConsumeService service;
        final List<JsonNode> queries=new ArrayList<>();
        final MongoCollection<Document> users=mock(MongoCollection.class),waitlists=mock(MongoCollection.class),states=mock(MongoCollection.class),coupons=mock(MongoCollection.class),rules=mock(MongoCollection.class),variantCollection=mock(MongoCollection.class);
        final FindIterable<Document> userFind=mock(FindIterable.class),stateFind=mock(FindIterable.class),ruleFind=mock(FindIterable.class),variantFind=mock(FindIterable.class);
        final AggregateIterable<Document> activeRead=mock(AggregateIterable.class),couponRead=mock(AggregateIterable.class),eligibleRead=mock(AggregateIterable.class);
        Fixture(JsonNode spec){
            this.spec=spec;user=doc(spec.path("user"));fullRule=doc(spec.path("fullRule"));alreadyActive=doc(spec.path("alreadyActive"));
            eligible=list(spec.path("eligible"));active=list(spec.path("active"));couponRows=list(spec.path("coupons"));variants=list(spec.path("variants"));
            when(mongo.getCollection(Collections.USERS)).thenReturn(users);when(users.find(any(Bson.class))).thenAnswer(c->{query("users","findOne","filter",c.getArgument(0));return userFind;});
            when(userFind.first()).thenAnswer(c->{fail("user");return user;});
            when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);when(waitlists.countDocuments(any(Bson.class))).thenAnswer(c->{query("waitlists","countDocuments","filter",c.getArgument(0));fail("count");return spec.path("count").asLong();});
            when(mongo.getCollection(Collections.USER_OFFER_STATES)).thenReturn(states);
            when(states.find(any(Bson.class))).thenAnswer(c->{Document filter=c.getArgument(0);query("user_offer_states",filter.containsKey("offerRuleId")?"findOne":"find","filter",filter);return stateFind;});
            when(stateFind.into(any())).thenAnswer(c->{fail("stale");return c.getArgument(0);});when(stateFind.first()).thenAnswer(c->{fail("alreadyActive");return alreadyActive;});
            when(states.aggregate(anyList())).thenAnswer(c->{query("user_offer_states","aggregate","pipeline",c.getArgument(0));return activeRead;});
            when(activeRead.into(any())).thenAnswer(c->{fail("active");var out=(List<Document>)c.getArgument(0);out.addAll(active);return out;});
            when(mongo.getCollection(Collections.USER_COUPON_STATES)).thenReturn(coupons);when(coupons.aggregate(anyList())).thenAnswer(c->{query("user_coupon_states","aggregate","pipeline",c.getArgument(0));return couponRead;});
            when(couponRead.into(any())).thenAnswer(c->{fail("coupon");var out=(List<Document>)c.getArgument(0);out.addAll(couponRows);return out;});
            when(mongo.getCollection(Collections.OFFER_RULES)).thenReturn(rules);when(rules.aggregate(anyList())).thenAnswer(c->{query("offer_rules","aggregate","pipeline",c.getArgument(0));return eligibleRead;});
            when(eligibleRead.into(any())).thenAnswer(c->{fail("eligible");var out=(List<Document>)c.getArgument(0);out.addAll(eligible);return out;});
            when(rules.find(any(Bson.class))).thenAnswer(c->{query("offer_rules","findById","filter",c.getArgument(0));return ruleFind;});
            when(ruleFind.first()).thenAnswer(c->{fail("fullRule");return fullRule;});
            when(mongo.getCollection(Collections.OFFER_VARIANTS)).thenReturn(variantCollection);when(variantCollection.find(any(Bson.class))).thenAnswer(c->{query("offer_variants","populateFind","filter",c.getArgument(0));return variantFind;});
            when(variantFind.into(any())).thenAnswer(c->{fail("populate");var out=(List<Document>)c.getArgument(0);out.addAll(variants);return out;});
            when(segments.getUserSegments(any())).thenAnswer(c->{queries.add(JSON.createObjectNode().put("op","segments").put("userId",String.valueOf(c.getArgument(0,Object.class))));fail("segments");return spec.has("segments")?(List<String>)(List<?>)OfferSegmentRegressionTest.decode(spec.path("segments")):List.of();});
            service=spy(new OfferConsumeService(mongo,lock,segments,mock(AdminCouponsV2Service.class),Clock.fixed(Instant.parse(spec.path("when").asText()),ZoneOffset.UTC)));
            doAnswer(c->{queries.add(JSON.createObjectNode().put("op","consume").set("input",encode(new Document("userId",c.getArgument(0)).append("offerRuleId",c.getArgument(1)).append("variantId",c.getArgument(2)))));
                if("consumeThrow".equals(spec.path("fail").asText()))throw new IllegalStateException("synthetic-consume");
                return spec.has("consumeResult")?OfferSegmentRegressionTest.decode(spec.path("consumeResult")):Map.of("success",true,"code",200);
            }).when(service).consumeOffer(any(),any(),any());
        }
        void fail(String stage){if(stage.equals(spec.path("fail").asText()))throw new IllegalStateException("synthetic-"+stage+"-read");}
        void query(String collection,String op,String key,Object value){queries.add(JSON.createObjectNode().put("collection",collection).put("op",op).set(key,encode(value)));}
        JsonNode invoke()throws Exception{
            String actor=spec.path("userId").asText(ROOT.path("actor").asText());
            if("http".equals(spec.path("op").asText())){
                var controller=new OfferController(mock(OfferAnalyticsService.class),mock(OfferEngineService.class),service,mock(AdminCouponsV2Service.class));
                var response=controller.getActiveOffer(input());var expected=JSON.createObjectNode().put("status",response.getStatusCode().value());
                expected.set("body",WIRE.readTree(WIRE.writeValueAsBytes(response.getBody())));return expected;
            }
            return encode(service.getActiveOffer(actor));
        }
        Map<String,Object> input(){return spec.has("input")?(Map<String,Object>)OfferSegmentRegressionTest.decode(spec.path("input")):Map.of("userId",spec.path("userId").asText(ROOT.path("actor").asText()));}
        private static Document doc(JsonNode node){return (Document)OfferSegmentRegressionTest.decode(node);}
        private static List<Document> list(JsonNode node){return (List<Document>)(List<?>)OfferSegmentRegressionTest.decode(node);}
    }
}
