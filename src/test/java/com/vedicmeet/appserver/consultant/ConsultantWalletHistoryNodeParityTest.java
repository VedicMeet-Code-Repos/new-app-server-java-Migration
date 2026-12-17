package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual pinned method + authenticated callbacks; controlled typed rows, not Mongo execution. */
@SuppressWarnings("unchecked")
class ConsultantWalletHistoryNodeParityTest {
    static final Document FIXTURE=load();
    static Document load(){try(var in=ConsultantWalletHistoryNodeParityTest.class.getResourceAsStream("/consultant-wallet-history-node-735a12d.json")){
        assertNotNull(in);return Document.parse(new String(in.readAllBytes(),StandardCharsets.UTF_8));
    }catch(Exception error){throw new ExceptionInInitializerError(error);}}
    static Stream<Arguments> cases(){return FIXTURE.getList("cases",Document.class).stream().map(value->Arguments.of(value.getString("name"),value));}

    @ParameterizedTest(name="{0}") @MethodSource("cases")
    void completeSourceResultAndOrderedReadsMatch(String name,Document fixture){
        Bench bench=new Bench();bench.rows.addAll((List<Document>)typed(fixture.get("rows")));bench.master=(Document)typed(fixture.get("master"));
        Clock clock=Clock.fixed(Instant.parse(fixture.getString("when")),ZoneId.of(fixture.getString("tz")));
        var service=new ConsultantWalletReadService(bench.mongo,clock);Map<String,Object> body=new LinkedHashMap<>();
        boolean wallet="wallet".equals(fixture.getString("scope"));
        try{
            Object result=wallet?service.walletHistoryQuery(actor(),(Document)typed(fixture.get("input"))):service.payoutHistory(actor());
            body.put("code",200);body.put("success",true);body.put("message",wallet?"Wallet history fetched successfully":"Consultant payout history fetched successfully");body.put("result",result);
        }catch(RuntimeException failure){body.put("code",500);body.put("success",false);body.put("message",failure.getMessage());body.put("result",Map.of());}
        assertEquals(ConsultantWalletOverviewNodeParityTest.tree(fixture.get("expected")),ConsultantWalletOverviewNodeParityTest.tree(body),name+" complete response");
        assertEquals(ConsultantWalletOverviewNodeParityTest.tree(typed(fixture.get("queries"))),ConsultantWalletOverviewNodeParityTest.tree(bench.queries),name+" ordered reads");
        if(wallet){verify(bench.masters).find();verify(bench.ledger).find(any(Bson.class));verifyNoInteractions(bench.payouts);}
        else {verify(bench.payouts).find(any(Bson.class));verifyNoInteractions(bench.masters,bench.ledger);}
        verifyNoMoreInteractions(bench.masters,bench.ledger,bench.payouts);
        verify(bench.mongo,never()).getCollection(Collections.USERS);
    }

    @Test void actualSourceProvenanceAndCaseCountsCannotShrink(){
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",FIXTURE.getString("sourceCommit"));
        assertEquals(ConsultantHistoryReadPlan.METHOD_HASH,FIXTURE.getString("methodSha256"));
        assertEquals(ConsultantHistoryReadPlan.PAYOUT_HASH,FIXTURE.getString("payoutCallbackSha256"));
        assertEquals("22382c5d2c03f715ddaa8ae68e88a5e260dfa50702f2fd74825a7dcf9eab8cb2",FIXTURE.getString("walletCallbackSha256"));
        assertEquals("8.9.3",FIXTURE.getString("mongoose"));assertEquals(298,FIXTURE.getList("cases",Document.class).size());
        assertEquals(261,FIXTURE.getList("cases",Document.class).stream().filter(row->"wallet".equals(row.getString("scope"))).count());
        assertEquals(37,FIXTURE.getList("cases",Document.class).stream().filter(row->"payout".equals(row.getString("scope"))).count());
        assertEquals(List.of(Collections.MASTERS,Collections.WALLET_TRANSACTIONS,Collections.CONSULTANT_PAYOUTS),
                FIXTURE.getList("models",Document.class).stream().map(row->row.getString("collection")).toList());
    }
    static Document actor(){return new Document("_id",new ObjectId(FIXTURE.getString("actor")));}
    static Object typed(Object value){
        if(value instanceof Map<?,?> map){
            if(map.size()==1&&map.containsKey("$date"))return Date.from(Instant.parse(String.valueOf(map.get("$date"))));
            if(map.size()==1&&map.containsKey("$oid"))return new ObjectId(String.valueOf(map.get("$oid")));
            if(map.size()==1&&map.containsKey("$number"))return Double.parseDouble(String.valueOf(map.get("$number")));
            Document result=new Document();map.forEach((key,item)->result.put(String.valueOf(key),typed(item)));return result;
        }
        if(value instanceof List<?> list)return list.stream().map(ConsultantWalletHistoryNodeParityTest::typed).toList();return value;
    }
    static class Bench {
        final MongoTemplate mongo=mock(MongoTemplate.class);
        final MongoCollection<Document> ledger=mock(MongoCollection.class),masters=mock(MongoCollection.class),payouts=mock(MongoCollection.class);
        final FindIterable<Document> ledgerRows=mock(FindIterable.class),masterRows=mock(FindIterable.class),payoutRows=mock(FindIterable.class);
        final List<Document> rows=new ArrayList<>(),queries=new ArrayList<>();Document master=new Document("payment",new Document("PG",2.5).append("TDS",10));
        Bench(){
            when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(ledger);when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
            when(mongo.getCollection(Collections.CONSULTANT_PAYOUTS)).thenReturn(payouts);
            when(masters.find()).thenAnswer(call->{queries.add(new Document("collection","masters").append("operation","findOne").append("filter",Map.of()));return masterRows;});
            when(masterRows.first()).thenAnswer(call->master);
            when(ledger.find(any(Bson.class))).thenAnswer(call->{queries.add(new Document("collection","wallet_transactions").append("operation","find").append("filter",call.getArgument(0)));return ledgerRows;});
            when(payouts.find(any(Bson.class))).thenAnswer(call->{queries.add(new Document("collection",Collections.CONSULTANT_PAYOUTS).append("operation","find").append("filter",call.getArgument(0)));return payoutRows;});
            for(FindIterable<Document> iterable:List.of(ledgerRows,payoutRows))when(iterable.into(any())).thenAnswer(call->{Collection<Document> out=call.getArgument(0);out.addAll(rows);return out;});
        }
    }
}
