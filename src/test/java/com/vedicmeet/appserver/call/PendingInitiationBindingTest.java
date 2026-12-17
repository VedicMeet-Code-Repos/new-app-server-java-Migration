package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PendingInitiationBindingTest {
    final MongoTemplate mongo=mock(MongoTemplate.class);
    @SuppressWarnings("unchecked") final MongoCollection<Document> rows=mock(MongoCollection.class),rings=mock(MongoCollection.class);
    MongoRedisCallRuntimeStore store(boolean winner){when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.CALL_INITIATED)).thenReturn(rings);
        when(rows.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(winner?1:0,winner?1L:0L,null));
        return new MongoRedisCallRuntimeStore(mongo,null,null,null,null,null,null);}
    void create(MongoRedisCallRuntimeStore s){s.createCallInitated("U","C",Map.of("sessionId","R"),Map.of("sessionId","R"),"A");}
    @Test void recordIsBoundToOwnerRoomAttemptAndPartiesWithoutChangingMobilePayloads(){create(store(true));var filter=ArgumentCaptor.forClass(Bson.class);
        verify(rows).updateOne(filter.capture(),eq(new Document("$inc",new Document("session_info.initiationWriteRevision",1L))));
        Document f=(Document)filter.getValue();assertEquals("R",f.get("_id"));assertEquals("U",f.get("user_id"));assertEquals("C",f.get("consultant_id"));
        assertEquals("initiated",f.get("status"));assertEquals("java",f.get("session_info.callOwner"));assertEquals("A",f.get("session_info.callAttemptId"));
        var record=ArgumentCaptor.forClass(Document.class);verify(rings).insertOne(record.capture());Document d=record.getValue();assertEquals("java",d.get("owner"));assertEquals("A",d.get("attemptId"));assertEquals("R",d.get("roomId"));
        assertEquals(Map.of("sessionId","R"),d.get("userPayload"));assertEquals(Map.of("sessionId","R"),d.get("consultantPayload"));}
    @Test void lostAttemptCannotInsertAPendingRecord(){assertThrows(IllegalStateException.class,()->create(store(false)));verifyNoInteractions(rings);}
    @Test void missingAttemptCannotInferTheCurrentCall(){var s=store(true);assertThrows(IllegalArgumentException.class,()->s.createCallInitated("U","C",Map.of("sessionId","R"),Map.of("sessionId","R"),null));verifyNoInteractions(rows,rings);}
    @Test void conflictingRoomPayloadsCannotCreateARecord(){var s=store(true);assertThrows(IllegalArgumentException.class,()->s.createCallInitated("U","C",Map.of("sessionId","R"),Map.of("sessionId","other"),"A"));verifyNoInteractions(rows,rings);}
    @Test void failedInsertPropagatesSoTheMongoFenceCanRollBack(){var s=store(true);doThrow(new IllegalStateException("injected ring insert failure")).when(rings).insertOne(any(Document.class));assertThrows(IllegalStateException.class,()->create(s));}
    @Test void bindingFenceAndRecordInsertHaveTheSameMongoTransaction()throws Exception{var method=MongoRedisCallRuntimeStore.class.getMethod("createCallInitated",String.class,String.class,Map.class,Map.class,String.class);
        assertEquals("mongoTransactionManager",method.getAnnotation(Transactional.class).transactionManager());}
}
