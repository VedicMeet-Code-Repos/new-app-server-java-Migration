package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.DoubleNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual pinned method outputs and ordered BSON plans; not a mock-Mongo execution claim. */
@SuppressWarnings("unchecked")
class ConsultantWalletOverviewNodeParityTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static final Document FIXTURES=load();
    static Document load(){try(var input=ConsultantWalletOverviewNodeParityTest.class.getResourceAsStream("/consultant-wallet-overview-node-735a12d.json")){
        assertNotNull(input);return Document.parse(new String(input.readAllBytes(),StandardCharsets.UTF_8));
    }catch(Exception error){throw new ExceptionInInitializerError(error);}}
    static Stream<Arguments> cases(){return FIXTURES.getList("cases",Document.class).stream().map(row->Arguments.of(row.getString("name"),row));}
    static Stream<Arguments> validation(){return FIXTURES.getList("validation",Document.class).stream().map(row->Arguments.of(row.get("input"),row.get("expected")));}

    @ParameterizedTest(name="{0}") @MethodSource("cases")
    void completeSourceResultAndEveryOrderedQueryMatch(String name,Document fixture){
        MongoTemplate mongo=mock(MongoTemplate.class);
        MongoCollection<Document> ledger=mock(MongoCollection.class),masters=mock(MongoCollection.class);
        FindIterable<Document> master=mock(FindIterable.class);
        when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(ledger);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        when(masters.find()).thenReturn(master);when(master.first()).thenReturn((Document)fixture.get("master"));
        List<List<Document>> captured=new ArrayList<>();List<?> responses=(List<?>)fixture.get("responses");
        when(ledger.aggregate(anyList())).thenAnswer(call->{
            List<Document> pipeline=call.getArgument(0);int index=captured.size();captured.add(pipeline);
            assertTrue(index<responses.size(),"No invented queries: "+name);
            List<Document> values=(List<Document>)responses.get(index);AggregateIterable<Document> result=mock(AggregateIterable.class);
            when(result.into(any())).thenAnswer(output->{Collection<Document> rows=output.getArgument(0);rows.addAll(values);return rows;});
            return result;
        });
        ObjectId actor=new ObjectId(FIXTURES.getString("actor"));Clock clock=Clock.fixed(Instant.parse(fixture.getString("when")),ZoneOffset.UTC);
        var service=new ConsultantWalletReadService(mongo,clock);
        Map<String,Object> actual=new java.util.LinkedHashMap<>(service.wallet(new Document("_id",actor),(Document)fixture.get("input")));
        // Node 554e0d9 appended walletPaymentInfo (not in the 735a12d fixture); with no payout-visibility row it is the hidden default.
        assertEquals(WalletPayoutVisibility.empty(),actual.remove("walletPaymentInfo"),name+" walletPaymentInfo");
        assertEquals(tree(fixture.get("expected")),tree(actual),name+" response");
        assertEquals(tree(fixture.get("pipelines")),tree(captured),name+" ordered queries");
        verify(ledger,times(captured.size())).aggregate(anyList());
        verifyNoMoreInteractions(ledger);verify(mongo,never()).getCollection(Collections.USERS);
    }

    @ParameterizedTest @MethodSource("validation")
    void actualJoiMessagesArePreserved(Document input,String error){
        var validation=new ConsultantWalletInput(null);
        if(error==null)assertDoesNotThrow(()->validation.validate(input,Map.of()));
        else{var actual=assertThrows(ConsultantWalletInput.Invalid.class,()->validation.validate(input,Map.of()));
            assertEquals(400,actual.status);assertFalse(actual.error);assertEquals(error,actual.getMessage());}
    }

    @Test void provenanceAndCaseCountsCannotSilentlyShrink(){
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",FIXTURES.getString("sourceCommit"));
        assertEquals(ConsultantWalletOverviewPlan.SOURCE_HASH,FIXTURES.getString("methodSha256"));
        assertEquals(128,FIXTURES.getList("cases",Document.class).size());assertEquals(30,FIXTURES.getList("validation",Document.class).size());
        assertEquals("8.9.3",FIXTURES.getString("mongoose"));assertEquals("17.13.3",FIXTURES.getString("joi"));
    }

    @Test void pipelinesAreFreshAndCannotLetQueryInputReplaceTheActor(){
        ObjectId actor=new ObjectId();var window=ConsultantWalletOverviewPlan.window(
                new Document("filterBy","today").append("consultantId",new ObjectId()),Instant.parse("2026-11-17T12:00:00Z"));
        List<Document> first=ConsultantWalletOverviewPlan.pipeline(0,actor,window);first.get(0).get("$match",Document.class).put("consultantId",new ObjectId());
        assertEquals(actor,ConsultantWalletOverviewPlan.pipeline(0,actor,window).get(0).get("$match",Document.class).get("consultantId"));
    }

    private static Object canonical(Object value){
        if(value instanceof ObjectId id)return id.toHexString();
        if(value instanceof Date date)return new DateTimeFormatterBuilder().appendInstant(3).toFormatter().format(date.toInstant());
        if(value instanceof Map<?,?> map){Map<String,Object> result=new LinkedHashMap<>();map.forEach((k,v)->result.put(String.valueOf(k),canonical(v)));return result;}
        if(value instanceof List<?> list)return list.stream().map(ConsultantWalletOverviewNodeParityTest::canonical).toList();
        return value;
    }
    static JsonNode tree(Object value){return numeric(JSON.valueToTree(canonical(value)));}
    private static JsonNode numeric(JsonNode node){
        if(node.isNumber())return DoubleNode.valueOf(node.doubleValue());
        if(node.isObject()){ObjectNode out=JSON.createObjectNode();node.fields().forEachRemaining(e->out.set(e.getKey(),numeric(e.getValue())));return out;}
        if(node.isArray()){var out=JSON.createArrayNode();node.forEach(v->out.add(numeric(v)));return out;}return node;
    }
}
