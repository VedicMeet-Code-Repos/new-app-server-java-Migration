package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Confirmed read mismatches, not datastore/financial execution. */
@SuppressWarnings("unchecked")
class ConsultantWalletHistoryRegressionTest {
    final MongoTemplate mongo=mock(MongoTemplate.class);
    final MongoCollection<Document> ledger=mock(MongoCollection.class),masters=mock(MongoCollection.class),payouts=mock(MongoCollection.class);
    final FindIterable<Document> ledgerRows=mock(FindIterable.class),masterRows=mock(FindIterable.class),payoutRows=mock(FindIterable.class);
    final Document actor=new Document("_id",new ObjectId("000000000000000000000001"));
    final List<Document> transactions=new ArrayList<>(),payments=new ArrayList<>();
    Document master=new Document("payment",new Document("PG",0).append("TDS",0));
    final ConsultantWalletReadService service=new ConsultantWalletReadService(mongo,
            Clock.fixed(Instant.parse("2026-11-17T12:34:56.789Z"),ZoneOffset.UTC));
    @BeforeEach void setup(){
        when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(ledger);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        when(mongo.getCollection(Collections.CONSULTANT_PAYOUTS)).thenReturn(payouts);
        when(masters.find()).thenReturn(masterRows);when(masterRows.first()).thenAnswer(call->master);
        when(ledger.find(any(Bson.class))).thenReturn(ledgerRows);
        when(payouts.find(any(Bson.class))).thenReturn(payoutRows);
        when(ledgerRows.into(any())).thenAnswer(call->{Collection<Document> out=call.getArgument(0);out.addAll(transactions);return out;});
        when(payoutRows.into(any())).thenAnswer(call->{Collection<Document> out=call.getArgument(0);out.addAll(payments);return out;});
    }
    Document tx(Object type,Object coins,Object kind,Object order){return new Document("createdAt",Date.from(Instant.parse("2026-11-10T10:00:00Z")))
            .append("transactionType",type).append("coins",coins).append("transactionFor",kind)
            .append("meta",new Document("mode","chat").append("orderId",order));}
    Map<String,Object> month(){return ((List<Map<String,Object>>)service.walletHistory(actor,null).get("monthlyData")).get(0);}
    @Test void binaryDoubleRoundingMatchesSourceHistory(){
        transactions.add(tx(0,2.675,"consult","A"));assertEquals(2.67,month().get("chatEarning"));
    }
    @Test void specialRefundAndPayoutChecksRemainCaseSensitive(){
        transactions.add(tx(0,7,"WALLET_REFUND",null));transactions.add(tx(1,5,"PAYOUT",null));
        var result=month();assertEquals(0d,result.get("walletRefund"));assertEquals(5d,result.get("walletDeduct"));
    }
    @Test void fractionalTransactionTypesAreNotTruncatedIntoMoneyBuckets(){
        transactions.add(tx(0.5,100,"consult","A"));transactions.add(tx(1.5,40,"manual",null));
        var result=month();assertEquals(0d,result.get("totalEarning"));assertEquals(0d,result.get("walletDeduct"));
    }
    @Test void falsyOrderIdsAreNotCounted(){
        for(Object order:Arrays.asList(false,0,"","0"))transactions.add(tx(0,1,"consult",order));
        assertEquals(1,month().get("ordersCount"));
    }
    @Test void stringZeroRatesDoNotTriggerTheNumericZeroFallback(){
        master=new Document("payment",new Document("PG","0").append("TDS","0"));transactions.add(tx(0,100,"consult","A"));
        var result=month();assertEquals(0d,result.get("pgCharge"));assertEquals(0d,result.get("tdsCharge"));assertEquals(100d,result.get("finalPayable"));
    }
    @Test void sourceMonthParserKeepsTheLeadingYearMonthInsteadOfInventingStrictValidation(){
        transactions.add(tx(0,5,"consult","A"));
        var result=service.walletHistory(actor,"2026-11-extra");assertEquals(1,((List<?>)result.get("dayWiseData")).size());
    }
    @Test void sourceReadsMasterBeforeLedgerWithoutInventingAnyWrites(){
        service.walletHistory(actor,null);var order=inOrder(masters,masterRows,ledger,ledgerRows);
        order.verify(masters).find();order.verify(masterRows).first();order.verify(ledger).find(any(Bson.class));order.verify(ledgerRows).into(any());
        verifyNoMoreInteractions(ledger,payouts); // read order is intentional, not a transaction snapshot.
    }
    @Test void payoutFallbackAndSortKeepOriginalInstantsAndRemoveOnlyTheTemporaryField(){
        payments.add(new Document("_id","early").append("payOutDate",Date.from(Instant.parse("2026-11-17T01:00:00Z"))));
        payments.add(new Document("_id","late").append("payOutDate",Date.from(Instant.parse("2026-11-17T12:00:00Z"))).append("__sortableDate","must-not-leak"));
        payments.add(new Document("_id","fallback").append("payOutDate","").append("settlementPeriod",new Document("endDate",Date.from(Instant.parse("2026-11-10T01:00:00Z")))));
        var result=(List<Document>)service.payoutHistory(actor).get("list");assertEquals(List.of("late","early","fallback"),result.stream().map(row->row.get("_id")).toList());
        assertFalse(result.get(0).containsKey("__sortableDate"));assertTrue(payments.get(1).containsKey("__sortableDate"));
    }
}
