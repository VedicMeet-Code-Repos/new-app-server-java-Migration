package com.vedicmeet.appserver.call;

import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PostCallNoticeIdentityTest {
    PostCallStoreTest f;
    @BeforeEach void setup(){f=new PostCallStoreTest();f.setup();f.job.raw().put("completedSteps",java.util.List.of(CallPostCallMoneyService.STEP));f.job.raw().put("work",new Document("verifiedReward",2.0));}
    void save(String key,String actor,String role){f.store.saveNotification(f.job,key,actor,role,"Vedic Meet","message",Map.of("screen","MyWallet"));}
    @Test void deterministicNoticeKeyIsAnObjectIdAcceptedByExistingInboxReadApis(){
        save(f.job.id()+":special-reward","U","user");save(f.job.id()+":special-reward","U","user");
        var filter=ArgumentCaptor.forClass(Bson.class);verify(f.collection(Collections.NOTIFICATIONS),times(2)).updateOne(filter.capture(),any(Bson.class),any(UpdateOptions.class));
        Object first=((Document)filter.getAllValues().get(0)).get("_id");assertInstanceOf(ObjectId.class,first);
        assertEquals(first,((Document)filter.getAllValues().get(1)).get("_id"));assertDoesNotThrow(()->new ObjectId(first.toString()));
    }
    @Test void callNotificationHistoryExpiresAfterOneDay(){
        var update=ArgumentCaptor.forClass(Bson.class);
        save(f.job.id()+":special-reward","U","user");
        verify(f.collection(Collections.NOTIFICATIONS)).updateOne(any(Bson.class),update.capture(),any(UpdateOptions.class));
        Document notice=((Document)update.getValue()).get("$setOnInsert",Document.class);
        assertEquals(new java.util.Date(notice.getDate("createdAt").getTime()+86_400_000L),notice.getDate("expireAt"));
    }
    @Test void aReceiptCannotCreateHistoryForAnotherActor(){assertThrows(PostCallEvidence.ReviewRequired.class,()->save(f.job.id()+":special-reward","OTHER","user"));
        verifyNoInteractions(f.collection(Collections.NOTIFICATIONS));}
    @Test void aNoticeKeyCannotCollideWithAnotherJobsHistory(){assertThrows(PostCallEvidence.ReviewRequired.class,()->save("other-job:reward","U","user"));verifyNoInteractions(f.collection(Collections.NOTIFICATIONS));}
    @Test void aNoticeCannotClaimWalletCreditBeforeTheRewardTransactionCommitted(){f.job.raw().put("completedSteps",java.util.List.of());assertThrows(IllegalStateException.class,()->save(f.job.id()+":special-reward","U","user"));verifyNoInteractions(f.collection(Collections.NOTIFICATIONS));}
    @Test @SuppressWarnings("unchecked") void writtenNoticeCanFlowThroughTheActualExistingMarkReadService(){
        ObjectId user=new ObjectId();f.p.put("userId",user.toHexString());f.p=PostCallEvidence.canonical(f.p);f.p.put("postCallId",PostCallEvidence.id(f.p));
        f.job=PostCallTestFixtures.job(f.p);f.row=PostCallTestFixtures.waitlist(f.p);f.job.raw().put("completedSteps",java.util.List.of(CallPostCallMoneyService.STEP));f.job.raw().put("work",new Document("verifiedReward",2.0));
        when(f.outbox.currentClaim(f.job)).thenAnswer(i->f.job.raw());f.store.saveNotification(f.job,f.job.id()+":special-reward",user,"user","Vedic Meet","earned",Map.of());
        var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Bson.class);verify(f.collection(Collections.NOTIFICATIONS)).updateOne(filter.capture(),update.capture(),any(UpdateOptions.class));
        ObjectId id=((Document)filter.getValue()).getObjectId("_id");Document notice=((Document)update.getValue()).get("$setOnInsert",Document.class).append("_id",id);
        com.mongodb.client.FindIterable<Document> found=mock(com.mongodb.client.FindIterable.class);when(found.first()).thenReturn(notice);
        when(f.collection(Collections.NOTIFICATIONS).find(new Document("_id",id))).thenReturn(found);
        when(f.collection(Collections.NOTIFICATIONS).updateOne(any(Bson.class),any(Bson.class))).thenReturn(com.mongodb.client.result.UpdateResult.acknowledged(0,0L,null));
        assertSame(notice,new com.vedicmeet.appserver.notification.NotificationService(f.mongo).markRead(new Document("_id",user),id.toHexString()));
        // Node 554e0d9: opening the notice is the atomic first-open ($addToSet read + clicked), not a bare $push
        verify(f.collection(Collections.NOTIFICATIONS)).updateOne(new Document("_id",id).append("clickedByReceiver",new Document("$ne",user)),new Document("$addToSet",new Document("clickedByReceiver",user).append("readByReceiver",user)));
    }
}
