package com.vedicmeet.appserver.call;

import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real adapter command/fault checks. A mock is not a transaction rollback proof. */
class CompletionBoundMoneyStoreTest {
    ScheduledTerminalMoneyStoreTest fixture;CallCompletionEvidence proof;
    @BeforeEach void setup(){fixture=new ScheduledTerminalMoneyStoreTest();fixture.setup();fixture.row.put("status","progress");fixture.row.put("used_for","private_call");proof=CallCompletionEvidence.from(fixture.row,new Date(100_000));}
    CallCompletionStore.ApplyResult execute(){return fixture.store.claimBoundAndApply("R","U","C","ended","user",fixture.amounts,fixture.row,fixture.user,fixture.cons,fixture.policy,proof);}
    @Test void claimRepeatsOriginalOwnerAttemptStartAndRejoinBeforeAnyMoney(){execute();var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);
        verify(fixture.collection(Collections.WAITLISTS)).findOneAndUpdate(filter.capture(),update.capture(),any(FindOneAndUpdateOptions.class));Document f=(Document)filter.getValue(),set=((Document)update.getValue()).get("$set",Document.class);
        assertEquals("java",f.get("session_info.callOwner"));assertEquals("A",f.get("session_info.callAttemptId"));assertTrue(f.containsKey("timeLap.startTime"));assertTrue(f.containsKey("session_info.scheduledRejoin.id"));
        assertEquals(proof.id(),set.get("session_info.completionId"));assertEquals(true,set.get("session_info.completionEffectsPending"));assertEquals(proof.endedAt(),set.get("timeLap.endTime"));}
    @Test void requiredOriginalAttemptEffectsAreInsertedInTheMoneyTransaction(){execute();var update=ArgumentCaptor.forClass(Bson.class);verify(fixture.collection(Collections.JAVA_INTEGRATION_OUTBOX),times(2)).updateOne(any(Bson.class),update.capture(),any(UpdateOptions.class));
        Document completion=update.getAllValues().stream().map(v->((Document)v).get("$setOnInsert",Document.class)).filter(v->"CALL_COMPLETION_EFFECTS".equals(v.get("type"))).findFirst().orElseThrow();
        Document p=completion.get("payload",Document.class);assertEquals("A",p.get("attemptId"));assertEquals(proof.id(),p.get("completionId"));assertEquals("user",p.get("callEndedBy"));assertEquals("java",completion.get("owner"));}
    @Test void requiredDeliveryFailurePropagatesInsteadOfPretendingTheCommitSucceeded(){doAnswer(i->{Document value=((Document)i.getArgument(1)).get("$setOnInsert",Document.class);if("CALL_COMPLETION_EFFECTS".equals(value.get("type")))throw new IllegalStateException("injected required delivery failure");return null;})
            .when(fixture.collection(Collections.JAVA_INTEGRATION_OUTBOX)).updateOne(any(Bson.class),any(Bson.class),any(UpdateOptions.class));assertThrows(IllegalStateException.class,this::execute);}
    @Test void losingOriginalWaitlistCasDoesNotCreditWalletLedgerOrDelivery(){when(fixture.collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        assertFalse(execute().claimed());verifyNoInteractions(fixture.collection(Collections.USERS),fixture.collection(Collections.CONSULTANTS),fixture.collection(Collections.WALLET_TRANSACTIONS),fixture.collection(Collections.JAVA_INTEGRATION_OUTBOX));}
    @Test void changedFinancialQuoteIsRetryableNotADuplicateAndCannotMoveMoney(){
        fixture.row.put("requested_time",300.0);fixture.row.get("session_info",Document.class).put("holdAmount",100.0);
        when(fixture.collection(Collections.WAITLISTS).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);
        when(fixture.mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class),eq(Document.class),eq(Collections.WAITLISTS))).thenReturn(fixture.row);
        assertThrows(CallCompletionStore.StaleQuote.class,this::execute);
        var f=ArgumentCaptor.forClass(Bson.class);verify(fixture.collection(Collections.WAITLISTS)).findOneAndUpdate(f.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("$eq",300.0).append("$exists",true),((Document)f.getValue()).get("requested_time"));
        assertEquals(new Document("$eq",100.0).append("$exists",true),((Document)f.getValue()).get("session_info.holdAmount"));
        verifyNoInteractions(fixture.collection(Collections.USERS),fixture.collection(Collections.CONSULTANTS),fixture.collection(Collections.WALLET_TRANSACTIONS),fixture.collection(Collections.JAVA_INTEGRATION_OUTBOX));
    }
    @Test void immutableProofRejectsChangedInputSnapshotBeforeAnyCollectionIsWritten(){fixture.row.get("session_info",Document.class).put("callAttemptId","B");assertThrows(IllegalArgumentException.class,this::execute);verifyNoInteractions(fixture.mongo);}
    @Test void abandonedLegacyCleanupPortsCannotDeleteUnboundState(){assertThrows(IllegalStateException.class,()->fixture.store.clearRuntime("R","C"));assertThrows(IllegalStateException.class,()->fixture.store.deleteCallInitiated("R","U","C"));assertThrows(IllegalStateException.class,()->fixture.store.callNextWaitingUser(fixture.cons,"R","user"));verifyNoInteractions(fixture.mongo,fixture.redis);}
}
