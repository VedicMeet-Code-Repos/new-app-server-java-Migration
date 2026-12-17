package com.vedicmeet.appserver.call;

import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostCallProducerTest {
    CompletionBoundMoneyStoreTest f;
    @BeforeEach void setup(){f=new CompletionBoundMoneyStoreTest();f.setup();}
    @Test void requiredRewardJobIsBoundToTheWinningSettlementAndCanonicalAmounts(){f.execute();var updates=ArgumentCaptor.forClass(Bson.class);
        verify(f.fixture.collection(Collections.JAVA_INTEGRATION_OUTBOX),times(2)).updateOne(any(Bson.class),updates.capture(),any(UpdateOptions.class));
        Document job=updates.getAllValues().stream().map(v->((Document)v).get("$setOnInsert",Document.class)).filter(v->"CALL_POST_PROCESSING".equals(v.get("type"))).findFirst().orElseThrow();
        Document p=job.get("payload",Document.class);assertEquals(p.get("postCallId"),PostCallEvidence.id(p));assertEquals("COMPLETION",p.get("receiptKind"));assertEquals(f.proof.id(),p.get("receiptId"));assertEquals(f.proof.endedAt(),p.get("sessionTiming",Document.class).get("endTime"));
        assertEquals(f.fixture.amounts.callDurationSeconds(),p.get("callDurationSeconds"));
        verify(f.fixture.collection(Collections.WAITLISTS)).updateOne(any(Bson.class),eq(new Document("$set",new Document("session_info.postCallId",p.get("postCallId")).append("session_info.postCallPending",true))));}
    @Test void missingRequiredRewardReceiptWriteMustAbortTheSettlement(){when(f.fixture.collection(Collections.WAITLISTS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(IllegalStateException.class,()->f.execute());verifyNoInteractions(f.fixture.collection(Collections.JAVA_INTEGRATION_OUTBOX));}
    @Test void unboundEnqueueCannotBypassTheFinancialAuthority(){assertThrows(IllegalStateException.class,()->f.fixture.store.enqueuePostCallWork("U","C",f.fixture.row,f.fixture.amounts,0,"user"));verifyNoInteractions(f.fixture.mongo);}
}
