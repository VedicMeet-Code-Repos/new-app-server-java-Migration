package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.realtime.MongoRedisCallSocketBackend;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CompletionIngressAndGraceTest {
    @Test void actualSocketBackendPassesTheAuthenticatedOriginalGuardSnapshot(){var completion=mock(CallCompletionService.class);Document row=new Document("_id","R");
        new MongoRedisCallSocketBackend(null,null,null,null,null,completion,null,null,null).handleCallTimeout(row,"ended","user");verify(completion).completeFromSnapshot(row,"ended","user");verify(completion,never()).complete(any(),any(),any(),any(),any());}
    @Test void callStatusReadCannotDeleteANewerRedisHash(){var redis=mock(StringRedisTemplate.class);new MongoRedisCallSocketBackend(null,redis,null,null,null,null,null,null,null).deleteCallData("R");verifyNoInteractions(redis);}
    @Test @SuppressWarnings("unchecked") void realGraceCallbackUsesPinnedNodeSystemRoleNotSelectorRole(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class),consultants=mock(MongoCollection.class);FindIterable<Document> busy=mock(FindIterable.class),found=mock(FindIterable.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(rows);when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);when(rows.find(any(Bson.class))).thenReturn(busy);when(consultants.find(any(Bson.class))).thenReturn(found);
        Document cons=new Document("_id","C");when(found.first()).thenReturn(cons);var queue=mock(CallQueueService.class);var lifecycle=mock(CallLifecycleService.class);var next=new CallQueueService.NextCaller();next.callBy="cons";next.userId="U";next.consultantId="C";next.roomId="R";next.callMode="audio";when(queue.sendCallNotificationToNextUser(cons)).thenReturn(next);
        new CallContinuationService(mongo,null,new ObjectMapper(),null,queue,lifecycle).afterReconnectWindow("C");verify(lifecycle).initiateCallAs("system","U","C","R","audio");
    }
}
