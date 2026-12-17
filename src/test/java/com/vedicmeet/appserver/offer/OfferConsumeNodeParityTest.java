package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.*;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual source function/Mongoose query observations; transport responses synthetic. Native replay tested separately. */
@org.junit.jupiter.api.extension.ExtendWith(com.vedicmeet.appserver.testsupport.DiscountFenceUnitStub.class)
class OfferConsumeNodeParityTest {
    static final JsonNode ROOT=fixture();
    static JsonNode fixture(){try(var stream=OfferConsumeNodeParityTest.class.getResourceAsStream("/offer-consume-node-735a12d.json")){
        assertNotNull(stream);return new ObjectMapper().readTree(stream);
    }catch(Exception failure){throw new IllegalStateException(failure);}}
    static Stream<JsonNode> cases(){var rows=new ArrayList<JsonNode>();ROOT.path("cases").forEach(rows::add);return rows.stream();}

    @ParameterizedTest(name="{index}: source response") @MethodSource("cases")
    void consumeResponseMatchesActualSource(JsonNode input){var rig=new Rig(input);assertEquals(normal(Document.parse(input.path("expected").toString())),normal(rig.run()));}

    @ParameterizedTest(name="{index}: compiled writes") @MethodSource("cases")
    void mutationFiltersAndOperatorsMatchActualMongoose(JsonNode input){
        var rig=new Rig(input);rig.run();var expected=new ArrayList<Object>();
        for(var q:input.path("queries"))if(q.path("compiled").asBoolean()&&!"findOne".equals(q.path("op").asText())){
            var row=new Document("collection",q.path("collection").asText()).append("op",q.path("op").asText())
                    .append("filter",Document.parse(q.path("filter").toString())).append("update",Document.parse(q.path("update").toString()));
            if("findOneAndUpdate".equals(q.path("op").asText()))row.put("upsert",q.path("options").path("upsert").asBoolean());expected.add(normal(row));
        }
        assertEquals(expected,rig.writes.stream().map(OfferConsumeNodeParityTest::normal).toList());
        long sourceMarkerReads=0;for(var q:input.path("queries"))if("waitlists".equals(q.path("collection").asText())&&"findOne".equals(q.path("op").asText()))sourceMarkerReads++;
        assertEquals(sourceMarkerReads,rig.markerReads.size());
        for(var filter:rig.markerReads)assertEquals(new Document("user_id",ROOT.path("actor").asText()).append("status","completed")
                .append("used_for","private_call").append("logs.callStatus","added_to_wallet"),filter);
    }
    @Test void fixtureUsesPinnedSourceMongooseAndConflictFreeCompiledUpdates(){
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",ROOT.path("sourceCommit").asText());assertEquals("8.14.1",ROOT.path("mongooseVersion").asText());
        assertTrue(ROOT.path("mongooseLockIntegrityMatched").asBoolean());assertEquals(10,ROOT.path("cases").size());
        for(var c:ROOT.path("cases"))for(var q:c.path("queries"))if(q.path("compiled").asBoolean()){
            var paths=new HashSet<String>();for(var op:q.path("update"))op.fieldNames().forEachRemaining(key->assertTrue(paths.add(key),"Conflicting source update field: "+key));
        }
    }
    @Test void sourceResponseCanPrecedeRechargeExhaustionWriteWithoutMutatingTheResponse(){
        JsonNode row=cases().filter(c->"first-recharged".equals(c.path("name").asText())).findFirst().orElseThrow();
        assertEquals(0,row.path("expected").path("data").path("timesUsed").asInt());assertFalse(row.path("expected").path("data").path("isExhausted").asBoolean());
        assertEquals(1,row.path("finalOffers").get(0).path("timesUsed").asInt());assertTrue(row.path("finalOffers").get(0).path("isExhausted").asBoolean());
        assertFalse(row.path("finalOffers").get(0).path("isActive").asBoolean());
    }
    static Object normal(Object value){
        if(value instanceof Date)return "<bson-date>";
        // BSON Document.equals requires another Document, whereas responses use ordinary Maps.
        // Compare values recursively; numeric query bounds have equal Mongo semantics (3 and 3.0).
        if(value instanceof Number n)return new java.math.BigDecimal(n.toString()).stripTrailingZeros();
        if(value instanceof Map<?,?> map){var out=new LinkedHashMap<String,Object>();map.forEach((key,v)->out.put(String.valueOf(key),normal(v)));return out;}
        if(value instanceof List<?> list)return list.stream().map(OfferConsumeNodeParityTest::normal).toList();return value;
    }
    @SuppressWarnings("unchecked") static final class Rig {
        final JsonNode input;final MongoTemplate mongo=mock(MongoTemplate.class);final OfferLockService locks=mock(OfferLockService.class);
        final Map<String,MongoCollection<Document>> collections=new HashMap<>();final Map<String,Integer> offsets=new HashMap<>();
        final List<Document> writes=new ArrayList<>(),markerReads=new ArrayList<>();final OfferConsumeService service;
        Rig(JsonNode input){this.input=input;
            when(locks.acquireLock(anyString(),eq(10L))).thenReturn("SYNTHETIC-LOCK");
            for(String name:List.of(Collections.USERS,Collections.WAITLISTS,Collections.OFFER_RULES,Collections.USER_OFFER_STATES,Collections.USER_COUPON_STATES)){
                var collection=(MongoCollection<Document>)mock(MongoCollection.class);collections.put(name,collection);when(mongo.getCollection(name)).thenReturn(collection);
            }
            var users=collections.get(Collections.USERS);when(users.find(any(Bson.class))).thenAnswer(c->found(new Document("_id",new ObjectId(ROOT.path("actor").asText())).append("details",new Document("phone","9000000001"))));
            var rules=collections.get(Collections.OFFER_RULES);when(rules.find(any(Bson.class))).thenAnswer(c->found(Document.parse(input.path("rule").toString())));
            var waitlists=collections.get(Collections.WAITLISTS);when(waitlists.countDocuments(any(Bson.class))).thenReturn(input.path("count").asLong());
            when(waitlists.find(any(Bson.class))).thenAnswer(c->{markerReads.add(new Document((Document)c.getArgument(0)));return found(input.path("extended").asBoolean()?new Document("_id",new ObjectId()):null);});
            for(String name:List.of(Collections.USER_OFFER_STATES,Collections.USER_COUPON_STATES)){
                var col=collections.get(name);
                when(col.updateMany(any(Bson.class),any(Bson.class))).thenAnswer(c->{record(name,"updateMany",c.getArgument(0),c.getArgument(1),null);return UpdateResult.acknowledged(1,1L,null);});
                when(col.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(c->{record(name,"updateOne",c.getArgument(0),c.getArgument(1),null);return UpdateResult.acknowledged(1,1L,null);});
                when(col.find(any(Bson.class))).thenAnswer(c->found(returned(name,"findOne")));
                when(col.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(c->{
                    var options=(FindOneAndUpdateOptions)c.getArgument(2);assertEquals(ReturnDocument.AFTER,options.getReturnDocument());
                    record(name,"findOneAndUpdate",c.getArgument(0),c.getArgument(1),options.isUpsert());return returned(name,"findOneAndUpdate");});
            }
            service=new OfferConsumeService(mongo,locks,mock(UserSegmentService.class),mock(AdminCouponsV2Service.class));
        }
        Map<String,Object> run(){return service.consumeOffer(ROOT.path("actor").asText(),ROOT.path("rule").asText(),ROOT.path("variant").asText());}
        void record(String collection,String op,Object filter,Object update,Boolean upsert){var row=new Document("collection",collection).append("op",op).append("filter",filter).append("update",update);if(upsert!=null)row.put("upsert",upsert);writes.add(row);}
        Document returned(String collection,String op){var matches=new ArrayList<JsonNode>();for(var q:input.path("queries"))if(q.path("compiled").asBoolean()&&collection.equals(q.path("collection").asText())&&op.equals(q.path("op").asText()))matches.add(q);
            String key=collection+":"+op;int n=offsets.getOrDefault(key,0);offsets.put(key,n+1);if(n>=matches.size())throw new AssertionError("Unexpected storage read: "+key);
            var result=matches.get(n).path("returned");return result.isNull()||result.isMissingNode()?null:Document.parse(result.toString());}
        FindIterable<Document> found(Document row){var found=(FindIterable<Document>)mock(FindIterable.class);when(found.first()).thenReturn(row);return found;}
    }
}
