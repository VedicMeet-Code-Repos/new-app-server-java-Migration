package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.mongodb.client.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual Node function/query goldens, synthetic model responses. Not native Mongo or provider proof. */
class OfferSegmentNodeParityTest {
    static final ObjectMapper JSON=OfferSegmentRegressionTest.JSON;
    static final JsonNode ROOT=OfferSegmentRegressionTest.ROOT;
    static Stream<JsonNode> cases(){return StreamSupport.stream(ROOT.path("cases").spliterator(),false);}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sourceFunctionResultsAndFailureContract(JsonNode c){
        var f=new Fixture(c);
        if(c.path("threw").asBoolean())assertEquals(c.path("error").asText(),assertThrows(RuntimeException.class,f::invoke).getMessage());
        else assertEquals(canonical(c.path("expected")),canonical(encode(assertDoesNotThrow(f::invoke))),c.path("name").asText());
    }
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void exactSourceQueryShapesAndSnapshotReuse(JsonNode c){
        var f=new Fixture(c);try{f.invoke();}catch(RuntimeException failure){assertTrue(c.path("threw").asBoolean(),"Unexpected service failure");}
        assertEquals(canonical(c.path("queries")),canonical(JSON.valueToTree(f.queries)),c.path("name").asText());
        verify(f.waitlists,never()).countDocuments(any(Bson.class));
    }
    @Test void currentSourceAndObservationCountArePinned(){
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",ROOT.path("sourceCommit").asText());
        assertEquals(5,ROOT.path("sourceHashes").size());assertEquals(225,ROOT.path("cases").size());
    }
    @Test void identifierAndTimestampBsonTypesAndLastDeviceArePreserved(){
        var c=OfferSegmentRegressionTest.named("stats-populated");var f=new Fixture(c);f.invoke();
        var facet=f.lastStatsPipeline.get(0).get("$facet",Document.class);
        var failed=facet.getList("failedIn24h",Document.class).get(0).get("$match",Document.class);
        assertInstanceOf(String.class,failed.get("user_id"));assertEquals(ROOT.path("actor").asText(),failed.get("user_id"));
        assertInstanceOf(Date.class,failed.get("createdAt",Document.class).get("$gte"));
        var byDevice=facet.getList("completedByDevice",Document.class).get(0).get("$match",Document.class);
        assertEquals("synthetic-last-uuid",byDevice.get("deviceUsedToken"));
        assertInstanceOf(ObjectId.class,f.user.get("_id"));
    }
    @Test void resultsDoNotAliasInputsOrOtherDefaultStatsDocuments(){
        var c=OfferSegmentRegressionTest.named("segments-default");var f=new Fixture(c);
        var before=encode(f.user);f.invoke();assertEquals(before,encode(f.user));
        var first=OfferWaitlistStats.empty();first.put("failedIn24h",999);
        assertEquals(0,OfferWaitlistStats.empty().get("failedIn24h"));
    }
    @SuppressWarnings("unchecked") static final class Fixture {
        final JsonNode spec;final Document user,recharge,facet;final Clock clock;final List<Document> offers;
        final List<JsonNode> queries=new ArrayList<>();List<Document> lastStatsPipeline;
        final MongoTemplate mongo=mock(MongoTemplate.class);
        final MongoCollection<Document> users=mock(MongoCollection.class),wallet=mock(MongoCollection.class),waitlists=mock(MongoCollection.class),rules=mock(MongoCollection.class);
        final FindIterable<Document> userFind=mock(FindIterable.class),walletFind=mock(FindIterable.class);
        final AggregateIterable<Document> statsRead=mock(AggregateIterable.class),offerRead=mock(AggregateIterable.class);
        Fixture(JsonNode spec){
            this.spec=spec;user=(Document)OfferSegmentRegressionTest.decode(spec.path("user"));recharge=(Document)OfferSegmentRegressionTest.decode(spec.path("recharge"));
            facet=(Document)OfferSegmentRegressionTest.decode(spec.path("facet"));offers=(List<Document>)(List<?>)OfferSegmentRegressionTest.decode(spec.path("offers"));
            clock=Clock.fixed(Instant.parse(spec.path("when").asText()),ZoneId.of(spec.path("tz").asText()));
            when(mongo.getCollection(Collections.USERS)).thenReturn(users);
            when(users.find(any(Bson.class))).thenAnswer(call->{query("users","findOne","filter",call.getArgument(0));return userFind;});
            when(userFind.first()).thenAnswer(call->{fail("user");return user;});
            when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(wallet);
            when(wallet.find(any(Bson.class))).thenAnswer(call->{query("wallet_transactions","findOne","filter",call.getArgument(0));return walletFind;});
            when(walletFind.sort(any(Bson.class))).thenAnswer(call->{((ObjectNode)queries.get(queries.size()-1)).set("sort",encode(call.getArgument(0)));return walletFind;});
            when(walletFind.first()).thenAnswer(call->{fail("wallet");return recharge;});
            when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
            when(waitlists.aggregate(anyList())).thenAnswer(call->{lastStatsPipeline=call.getArgument(0);query("waitlists","aggregate","pipeline",lastStatsPipeline);return statsRead;});
            when(statsRead.first()).thenAnswer(call->{fail("stats");return facet;});
            when(mongo.getCollection(Collections.OFFER_RULES)).thenReturn(rules);
            when(rules.aggregate(anyList())).thenAnswer(call->{query("offer_rules","aggregate","pipeline",call.getArgument(0));return offerRead;});
            doAnswer(call->{fail("rules");var out=(List<Document>)call.getArgument(0);out.addAll(offers);return out;}).when(offerRead).into(any());
        }
        void fail(String stage){if(stage.equals(spec.path("fail").asText()))throw new IllegalStateException("synthetic-"+stage+"-read");}
        void query(String collection,String op,String key,Object value){queries.add(JSON.createObjectNode().put("collection",collection).put("op",op).set(key,encode(value)));}
        Object invoke(){
            var segments=new UserSegmentService(mongo,clock);String actor=ROOT.path("actor").asText();
            return switch(spec.path("op").asText()){
                case "stats"->segments.getWaitlistConsultationStats(user,Date.from(clock.instant()));
                case "segments"->spec.path("preloaded").asBoolean()?segments.getUserSegments(actor,user,(Document)OfferSegmentRegressionTest.decode(spec.path("stats"))):segments.getUserSegments(spec.path("userId").asText(actor));
                case "eligible"->new OfferEngineService(mongo,segments,clock).getEligibleOffers(actor);
                case "eligibleHttp"->{
                    var controller=new OfferController(mock(OfferAnalyticsService.class),new OfferEngineService(mongo,segments,clock),mock(OfferConsumeService.class),mock(com.vedicmeet.appserver.admin.AdminCouponsV2Service.class));
                    var response=controller.getEligibleOffers((Map<String,Object>)OfferSegmentRegressionTest.decode(spec.path("input")));
                    yield new Document("status",response.getStatusCode().value()).append("body",response.getBody());
                }
                default->throw new AssertionError("Unknown source operation");};
        }
    }
    static JsonNode encode(Object value){
        if(value==null)return NullNode.instance;
        if(value instanceof Date date)return JSON.createObjectNode().put("$date",new DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(date.toInstant()));
        if(value instanceof ObjectId id)return JSON.createObjectNode().put("$oid",id.toHexString());
        if(value instanceof Map<?,?> map){var result=JSON.createObjectNode();map.forEach((k,v)->result.set(String.valueOf(k),encode(v)));
            if(map.size()==1&&Set.of("$date","$oid","$number","$literal").contains(String.valueOf(map.keySet().iterator().next())))return JSON.createObjectNode().set("$literal",result);return result;}
        if(value instanceof List<?> list){var result=JSON.createArrayNode();list.forEach(v->result.add(encode(v)));return result;}
        if(value instanceof Number n&&!Double.isFinite(n.doubleValue()))return JSON.createObjectNode().put("$number",String.valueOf(n));return JSON.valueToTree(value);
    }
    static JsonNode canonical(JsonNode node){
        if(node.isNumber())return DecimalNode.valueOf(node.decimalValue().stripTrailingZeros());
        if(node.isObject()){var result=JSON.createObjectNode();node.fields().forEachRemaining(e->result.set(e.getKey(),canonical(e.getValue())));return result;}
        if(node.isArray()){var result=JSON.createArrayNode();node.forEach(v->result.add(canonical(v)));return result;}return node;
    }
}
