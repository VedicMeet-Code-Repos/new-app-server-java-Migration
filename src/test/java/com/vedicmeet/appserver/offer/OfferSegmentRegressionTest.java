package com.vedicmeet.appserver.offer;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Reproduces current-source discrepancies before production classes change. No native Mongo execution. */
class OfferSegmentRegressionTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final JsonNode ROOT;
    static {try(var in=OfferSegmentRegressionTest.class.getResourceAsStream("/offer-segment-node-735a12d.json")){
        ROOT=JSON.readTree(Objects.requireNonNull(in));
    }catch(Exception failure){throw new ExceptionInInitializerError(failure);}}
    static JsonNode named(String name){for(var c:ROOT.path("cases"))if(name.equals(c.path("name").asText()))return c;throw new AssertionError("Unknown source case");}
    @Test void failedAttemptsUseStoredStringUserIdAndProduceSourceSegment(){assertSegments(named("failed-2"));}
    @Test void invalidRechargeDateMustNotBecomeEpochAndGrant72HourSegments(){assertSegments(named("invalid-recharge-\"not-a-date\""));}
    @Test void nullOfflineLogRetainsSourcePartialResultInsteadOfAddingSignupSegments(){assertSegments(named("logs-[null]"));}
    @Test void sourceJavascriptNumericWalletCoercionIncludesHexStrings(){assertSegments(named("wallet-\"0x100\""));}
    @Test void eligibleFlowReusesOneUserReadAndSharedStatsInsteadOfLegacyCountQueries(){
        var f=new Fixture(named("eligible-undefined"));
        new OfferEngineService(f.mongo,new UserSegmentService(f.mongo)).getEligibleOffers(ROOT.path("actor").asText());
        verify(f.users,times(1)).find(any(Bson.class));verify(f.waitlists,never()).countDocuments(any(Bson.class));
        verify(f.waitlists,times(1)).aggregate(anyList());
    }
    static void assertSegments(JsonNode c){
        var f=new Fixture(c);assertEquals(c.path("expected"),JSON.valueToTree(new UserSegmentService(f.mongo).getUserSegments(ROOT.path("actor").asText())),c.path("name").asText());
    }
    @SuppressWarnings("unchecked") static final class Fixture {
        final MongoTemplate mongo=mock(MongoTemplate.class);
        final MongoCollection<Document> users=mock(MongoCollection.class),wallet=mock(MongoCollection.class),waitlists=mock(MongoCollection.class),rules=mock(MongoCollection.class);
        final FindIterable<Document> userFind=mock(FindIterable.class),walletFind=mock(FindIterable.class);
        final AggregateIterable<Document> stats=mock(AggregateIterable.class),offers=mock(AggregateIterable.class);
        Fixture(JsonNode c){
            when(mongo.getCollection(Collections.USERS)).thenReturn(users);when(users.find(any(Bson.class))).thenReturn(userFind);when(userFind.first()).thenReturn((Document)decode(c.path("user")));
            when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(wallet);when(wallet.find(any(Bson.class))).thenReturn(walletFind);when(walletFind.sort(any(Bson.class))).thenReturn(walletFind);when(walletFind.first()).thenReturn((Document)decode(c.path("recharge")));
            when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);when(waitlists.aggregate(anyList())).thenReturn(stats);when(stats.first()).thenReturn((Document)decode(c.path("facet")));
            when(waitlists.countDocuments(any(Bson.class))).thenAnswer(call->{Object id=((Document)call.getArgument(0)).get("user_id");return id instanceof String?c.path("facet").path("failedIn24h").path(0).path("count").asLong():0L;});
            when(mongo.getCollection(Collections.OFFER_RULES)).thenReturn(rules);when(rules.aggregate(anyList())).thenReturn(offers);
            doAnswer(call->{var out=(List<Document>)call.getArgument(0);out.addAll((List<Document>)decode(c.path("offers")));return out;}).when(offers).into(any());
        }
    }
    static Object decode(JsonNode node){
        if(node==null||node.isNull()||node.isMissingNode())return null;
        if(node.isObject()){
            if(node.size()==1){if(node.has("$oid"))return new ObjectId(node.path("$oid").asText());if(node.has("$date"))return Date.from(Instant.parse(node.path("$date").asText()));if(node.has("$number"))return Double.valueOf(node.path("$number").asText());if(node.has("$literal"))return document(node.path("$literal"));}
            return document(node);
        }
        if(node.isArray()){List<Object> out=new ArrayList<>();node.forEach(v->out.add(decode(v)));return out;}
        if(node.isBoolean())return node.booleanValue();if(node.isIntegralNumber())return node.canConvertToInt()?node.intValue():node.longValue();if(node.isNumber())return node.doubleValue();return node.asText();
    }
    static Document document(JsonNode node){var out=new Document();node.fields().forEachRemaining(e->out.put(e.getKey(),decode(e.getValue())));return out;}
}
