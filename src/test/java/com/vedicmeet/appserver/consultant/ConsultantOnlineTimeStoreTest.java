package com.vedicmeet.appserver.consultant;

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
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SuppressWarnings("unchecked") class ConsultantOnlineTimeStoreTest {
    MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> actors=mock(MongoCollection.class),online=mock(MongoCollection.class),daily=mock(MongoCollection.class),waitlists=mock(MongoCollection.class);ObjectId actor=new ObjectId();Date now=Date.from(Instant.parse("2026-11-16T12:00:00Z"));ConsultantOnlineTimeStore store=new ConsultantOnlineTimeStore(mongo);FindIterable<Document> sessions=mock(FindIterable.class,RETURNS_SELF),progress=mock(FindIterable.class,RETURNS_SELF);
    @BeforeEach void setup(){when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(actors);when(mongo.getCollection(Collections.ONLINE_RECORDS)).thenReturn(online);when(mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY)).thenReturn(daily);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);when(actors.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id",actor));when(online.find(any(Bson.class))).thenReturn(sessions);when(waitlists.find(any(Bson.class))).thenReturn(progress);when(sessions.into(any())).thenAnswer(i->i.getArgument(0));when(progress.into(any())).thenAnswer(i->i.getArgument(0));}
    @Test void accountFenceLossPreventsEveryTrackingReadAndWrite(){when(actors.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(null);assertThrows(IllegalStateException.class,()->store.dashboard(actor,"today",now));verifyNoInteractions(online,daily,waitlists);}
    @Test void projectionAndRangesRemainOwnerBoundWithNoMoneyFields(){store.dashboard(actor,"7d",now);ArgumentCaptor<Bson> oq=ArgumentCaptor.forClass(Bson.class),wq=ArgumentCaptor.forClass(Bson.class);verify(online).find(oq.capture());verify(waitlists).find(wq.capture());assertEquals(actor,((Document)oq.getValue()).get("consultantId"));assertEquals(new Document("consultant_id",actor.toHexString()).append("status","progress"),wq.getValue());verify(sessions).limit(10001);verify(progress).limit(1001);verify(sessions).maxTime(5,TimeUnit.SECONDS);verify(progress).maxTime(5,TimeUnit.SECONDS);verify(progress).projection(new Document("session_info.mode",1).append("timeLap.startTime",1));verify(mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);}
    @Test void tooManyRowsFailsRatherThanTruncatingTotals(){when(sessions.into(any())).thenAnswer(i->{Collection<Document> rows=i.getArgument(0);rows.addAll(java.util.Collections.nCopies(10001,new Document()));return rows;});assertThrows(IllegalStateException.class,()->store.dashboard(actor,"today",now));}
    @Test void tooManyProgressRowsFailsRatherThanTruncatingBusyTime(){when(progress.into(any())).thenAnswer(i->{Collection<Document> rows=i.getArgument(0);rows.addAll(java.util.Collections.nCopies(1001,new Document()));return rows;});assertThrows(IllegalStateException.class,()->store.dashboard(actor,"today",now));}
    @Test void lostConditionalCloseEscapesForTransactionRollback(){when(actors.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id",actor).append("sessionsStatus",new Document()));when(sessions.first()).thenReturn(new Document("_id",new ObjectId()).append("startTime",new Date(now.getTime()-60000)));when(online.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));assertEquals("ONLINE_TIME_CLOSE_AUTHORITY_CHANGED",assertThrows(IllegalStateException.class,()->store.dashboard(actor,"today",now)).getMessage());var order=inOrder(daily,online);order.verify(daily).updateOne(any(Bson.class),any(Bson.class),any(UpdateOptions.class));order.verify(online).updateOne(any(Bson.class),any(Bson.class));/* Real rollback is asserted in the separate datastore profile, not by a mock. */}
    @Test void corruptedBusyTimeIsNotReportedAsAValidZero(){when(progress.into(any())).thenAnswer(i->{Collection<Document> rows=i.getArgument(0);rows.add(new Document("session_info",new Document("mode","audio")).append("timeLap",new Document("startTime","invalid")));return rows;});assertThrows(IllegalStateException.class,()->store.dashboard(actor,"today",now));}
    @Test void repairAndProjectionRunInsideTheSameMongoTransaction()throws Exception{var tx=ConsultantOnlineTimeStore.class.getMethod("dashboard",ObjectId.class,String.class,Date.class).getAnnotation(Transactional.class);assertNotNull(tx);assertEquals("mongoTransactionManager",tx.transactionManager());}
    @Test void dailyFlushAddsOnlyUnflushedMinutesAndLeavesAvailabilityOpen(){
        Date start=new Date(now.getTime()-120_000L),lastFlush=new Date(now.getTime()-60_000L);
        ObjectId sessionId=new ObjectId();
        when(sessions.into(any())).thenAnswer(i->{Collection<Document> rows=i.getArgument(0);rows.add(new Document("_id",sessionId)
                .append("consultantId",actor).append("type","CHAT").append("startTime",start)
                .append("lastFlushedAt",lastFlush).append("endTime",null));return rows;});
        when(online.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));

        assertEquals(1,store.flushOpenSessions(now));

        ArgumentCaptor<Bson> query=ArgumentCaptor.forClass(Bson.class),update=ArgumentCaptor.forClass(Bson.class);
        verify(online).updateOne(query.capture(),update.capture());
        assertEquals(new Document("_id",sessionId).append("endTime",null),query.getValue());
        Document set=((Document)update.getValue()).get("$set",Document.class);
        assertEquals(now,set.getDate("lastFlushedAt"));
        assertEquals(2.0,((Number)set.get("durationMinutes")).doubleValue());
        assertFalse(set.containsKey("endTime"));

        ArgumentCaptor<Bson> dailyUpdate=ArgumentCaptor.forClass(Bson.class);
        verify(daily).updateOne(eq(new Document("consultantId",actor)
                        .append("date",now.toInstant().atZone(ConsultantOnlineTimeDashboard.IST).toLocalDate().toString())),
                dailyUpdate.capture(),any(UpdateOptions.class));
        assertEquals(1.0,((Number)((Document)dailyUpdate.getValue()).get("$inc",Document.class)
                .get("chatOnlineMinutes")).doubleValue());
    }
}
