package com.vedicmeet.appserver.admin;

import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminPayoutSettlementStoreTest {
    private final ObjectId id=new ObjectId("000000000000000000000001");
    private MongoCollection<Document> claims,consultants,ledgers,payouts,tracks;
    private AdminPayoutSettlementStore store;private Document claim,existingLedger;private Object wallet=100;
    private final Instant now=Instant.parse("2026-11-12T10:20:30Z");
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        MongoTemplate mongo=mock(MongoTemplate.class);claims=coll(mongo,Collections.JAVA_PAYOUT_CLAIMS);consultants=coll(mongo,Collections.CONSULTANTS);
        ledgers=coll(mongo,Collections.WALLET_TRANSACTIONS);payouts=coll(mongo,Collections.CONSULTANT_PAYOUTS);tracks=coll(mongo,Collections.CONSULTANT_PAYOUT_TRACKS);
        claim=new Document();existingLedger=null;store=new AdminPayoutSettlementStore(mongo);
        when(claims.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(inv->claim);
        when(consultants.find(any(Bson.class))).thenAnswer(inv->find(new Document("_id",id).append("wallet",wallet)));
        when(consultants.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("wallet",90));
        when(ledgers.find(any(Bson.class))).thenAnswer(inv->find(existingLedger));when(payouts.find(any(Bson.class))).thenAnswer(inv->find(null));
        when(payouts.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
    }
    @SuppressWarnings("unchecked") private MongoCollection<Document> coll(MongoTemplate mongo,String name){MongoCollection<Document> c=mock(MongoCollection.class);when(mongo.getCollection(name)).thenReturn(c);return c;}
    @SuppressWarnings("unchecked") private FindIterable<Document> find(Document row){FindIterable<Document> result=mock(FindIterable.class);when(result.first()).thenReturn(row);return result;}
    private PayoutWorkbookParser.SheetData data(String status){return new PayoutWorkbookParser.SheetData(List.of(new LinkedHashMap<>(Map.of("UserId",id.toHexString(),"WithdrawAmount",10,"Status",status,"TransactionId","TEST-TX","PayoutDate","12/11/2026"))),"01/11/2026 - 07/11/2026",1);}
    @Test void transactionAnnotationIsExplicitForTheMoneyBoundary()throws Exception{
        assertEquals("mongoTransactionManager",AdminPayoutSettlementStore.class.getMethod("settle",PayoutWorkbookParser.SheetData.class,String.class,Instant.class,ZoneId.class).getAnnotation(Transactional.class).transactionManager());
    }
    @Test void claimIsTakenBeforeReadsAndAtomicWalletDebitPrecedesLedgerAndPayout(){
        var result=store.settle(data("Paid"),"payout/test.xlsx",now,ZoneOffset.UTC);assertEquals(1,result.get("totalProcessed"));assertEquals(0,result.get("totalSettled"));
        var order=inOrder(claims,consultants,ledgers,payouts,tracks);
        order.verify(claims).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        order.verify(consultants).find(new Document("_id",id));
        order.verify(consultants).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
        order.verify(ledgers).insertOne(any(Document.class));order.verify(payouts).insertOne(any(Document.class));
        ArgumentCaptor<Bson> filter=ArgumentCaptor.forClass(Bson.class),update=ArgumentCaptor.forClass(Bson.class);
        verify(consultants).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));
        assertEquals(100,((Document)filter.getValue()).get("wallet"));assertTrue(((Document)filter.getValue()).containsKey("$expr"));
        assertEquals(90d,((Document)update.getValue()).get("$set",Document.class).get("wallet"));
        verify(payouts).insertOne(argThat(doc->!doc.containsKey("period")&&id.equals(doc.get("consultantId"))));
    }
    @Test void replayOfSettledClaimNeverReadsOrDebitsWallet(){
        claim.put("state","SETTLED");assertEquals(1,store.settle(data("Paid"),"payout/replay.xlsx",now,ZoneOffset.UTC).get("skippedRecords"));
        verifyNoInteractions(consultants,ledgers,payouts);
    }
    @Test void legacyLedgerWithNullDateStillBlocksAnotherDebitUsingPeriodOrBankReference(){
        existingLedger=new Document("_id",new ObjectId());store.settle(data("Paid"),"payout/replay.xlsx",now,ZoneOffset.UTC);
        verifyNoInteractions(consultants,payouts);verify(ledgers,never()).insertOne(any(Document.class));
        verify(ledgers).find(argThat((Bson query)->((Document)query).toJson().contains("meta.transactionId")));
    }
    @Test void lostWalletCompareAndSetThrowsBeforeAnyLedgerOrPayoutInsert(){
        when(consultants.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertThrows(IllegalStateException.class,()->store.settle(data("Paid"),"payout/test.xlsx",now,ZoneOffset.UTC));
        verify(ledgers,never()).insertOne(any(Document.class));verify(payouts,never()).insertOne(any(Document.class));verifyNoInteractions(tracks);
    }
    @Test void unpaidSnapshotIsRecordedWithoutDebitingOrCreatingLedger(){
        store.settle(data("-"),"payout/test.xlsx",now,ZoneOffset.UTC);verify(payouts).insertOne(any(Document.class));
        verify(consultants,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verify(ledgers,never()).insertOne(any(Document.class));
    }
    @Test void paidRetryCanUpgradeAnUnpaidSnapshotRatherThanPermanentlyBlockingPayment(){
        claim.put("payoutId",new ObjectId());claim.put("state","RECORDED");store.settle(data("Paid"),"payout/test.xlsx",now,ZoneOffset.UTC);
        verify(payouts).updateOne(any(Bson.class),any(Bson.class));verify(payouts,never()).insertOne(any(Document.class));verify(ledgers).insertOne(any(Document.class));
    }
    @Test void insufficientBalancePreservesNodeSnapshotBranchWithoutADeeperOverdraft(){
        wallet=5;store.settle(data("Paid"),"payout/test.xlsx",now,ZoneOffset.UTC);verify(payouts).insertOne(any(Document.class));
        verify(consultants,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));verify(ledgers,never()).insertOne(any(Document.class));
    }
}
