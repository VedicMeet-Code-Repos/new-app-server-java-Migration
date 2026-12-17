package com.vedicmeet.appserver.call;

import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostCallMoneyBoundaryTest {
    PostCallStoreTest f;CallPostCallMoneyService money;
    @BeforeEach void setup(){f=new PostCallStoreTest();f.setup();money=new CallPostCallMoneyService(f.mongo,f.store);
        when(f.collection(Collections.USERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));}
    @Test void rewardUsesTheVerifiedSnapshotAndPersistsTheSourceLedger(){assertEquals(2.0,money.apply(f.job));
        verify(f.collection(Collections.USERS)).updateOne(new Document("_id","U"),new Document("$inc",new Document("wallet",2.0)));
        var ledger=ArgumentCaptor.forClass(Document.class);verify(f.collection(Collections.WALLET_TRANSACTIONS)).insertOne(ledger.capture());
        assertEquals("wallet_add",ledger.getValue().get("transactionFor"));assertEquals("R",ledger.getValue().get("meta",Document.class).get("sessionId"));assertEquals(179.0/60,ledger.getValue().get("meta",Document.class).get("callDuration"));}
    @Test void aCommittedStepCanReturnItsReceiptButCannotMoveWalletAgain(){f.job.raw().put("completedSteps",java.util.List.of(CallPostCallMoneyService.STEP));f.job.raw().put("work",new Document("verifiedReward",2.0));
        assertEquals(2.0,money.apply(f.job));verifyNoInteractions(f.collection(Collections.USERS),f.collection(Collections.WALLET_TRANSACTIONS));}
    @Test void missingUserAbortsInsteadOfCreatingAPhantomRewardLedger(){when(f.collection(Collections.USERS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(PostCallEvidence.ReviewRequired.class,()->money.apply(f.job));verifyNoInteractions(f.collection(Collections.WALLET_TRANSACTIONS));}
    @Test void ledgerFailurePropagatesSoTheParentTransactionCanRollBackTheRewardMarker(){doThrow(new IllegalStateException("injected ledger failure")).when(f.collection(Collections.WALLET_TRANSACTIONS)).insertOne(any(Document.class));assertThrows(IllegalStateException.class,()->money.apply(f.job));}
    @Test void staleTokenCannotTouchWalletOrLedger(){doThrow(new IllegalStateException("claim lost")).when(f.outbox).fenceClaim(f.job);assertThrows(IllegalStateException.class,()->money.apply(f.job));verifyNoInteractions(f.collection(Collections.USERS),f.collection(Collections.WALLET_TRANSACTIONS));}
    @Test void applyIsAnExternalMoneyTransactionBoundary()throws Exception{assertEquals("mongoTransactionManager",CallPostCallMoneyService.class.getMethod("apply",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class).transactionManager());}
}
