package com.vedicmeet.appserver.call;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallTerminalAvailabilityStoreTest {
    MongoTemplate mongo;MongoCollection<Document> online,daily,stats;CallTerminalAvailabilityStore store;
    Date end=Date.from(Instant.parse("2026-11-12T10:00:00Z"));
    @BeforeEach @SuppressWarnings("unchecked") void setup(){
        mongo=mock(MongoTemplate.class);online=mock(MongoCollection.class);daily=mock(MongoCollection.class);stats=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.ONLINE_RECORDS)).thenReturn(online);when(mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY)).thenReturn(daily);
        when(mongo.getCollection(Collections.STATS)).thenReturn(stats);store=new CallTerminalAvailabilityStore(mongo);
        when(online.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
        when(stats.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(1,1L,null));
    }
    @ParameterizedTest @CsvSource({"-1,0","0,0","299,0","300,0.01","59999,1","60000,1","90000,1.5","123456,2.06"})
    void positiveDurationRoundingMatchesNode(long milliseconds,double expected){assertEquals(expected,CallTerminalAvailabilityStore.minutes(milliseconds));}
    @Test void dailySlicesUseIstAndRoundEachSlice(){
        Date from=Date.from(Instant.parse("2026-11-11T18:29:00Z")),to=Date.from(Instant.parse("2026-11-11T18:31:00Z"));
        assertEquals(Map.of("2026-11-11",1.0,"2026-11-12",1.0),CallTerminalAvailabilityStore.minutesAcrossDays(from,to));
    }
    @Test void midnightEndIsExcludedFromPriorDayByOneMillisecond(){
        Date from=Date.from(Instant.parse("2026-11-11T18:29:59.700Z")),to=Date.from(Instant.parse("2026-11-11T18:30:00Z"));
        assertTrue(CallTerminalAvailabilityStore.minutesAcrossDays(from,to).isEmpty(),"Node's 299ms endOf(day) slice rounds to zero");
    }
    @Test void backwardsOrZeroRangeNeverAddsMinutes(){assertTrue(CallTerminalAvailabilityStore.minutesAcrossDays(end,end).isEmpty());assertTrue(CallTerminalAvailabilityStore.minutesAcrossDays(new Date(end.getTime()+1),end).isEmpty());}
    @Test void stopLatestOpenAvailabilityOnlyAndUseUnflushedDelta(){
        when(online.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenAnswer(inv->{
            Document filter=inv.getArgument(0);return "CHAT".equals(filter.get("type"))?new Document("_id","O").append("startTime",new Date(end.getTime()-600_000))
                    .append("lastFlushedAt",new Date(end.getTime()-120_000)):null;});
        store.stopAll("C",end);
        var filters=ArgumentCaptor.forClass(Bson.class);var options=ArgumentCaptor.forClass(FindOneAndUpdateOptions.class);
        verify(online,times(5)).findOneAndUpdate(filters.capture(),any(Bson.class),options.capture());
        assertEquals(5,filters.getAllValues().stream().map(v->((Document)v).get("type")).distinct().count());
        for(Bson f:filters.getAllValues()){assertNull(((Document)f).get("endTime"));assertFalse(List.of("APP","BUSY_CHAT","BUSY_CALL","BUSY_VIDEO").contains(((Document)f).get("type")));}
        for(var o:options.getAllValues())assertEquals(new Document("_id",-1),o.getSort());
        var update=ArgumentCaptor.forClass(Bson.class);verify(daily).updateOne(any(Bson.class),update.capture(),any(UpdateOptions.class));
        Document delta=(Document)update.getValue();assertEquals(2.0,delta.get("$inc",Document.class).get("chatOnlineMinutes"));
        assertFalse(delta.get("$setOnInsert",Document.class).containsKey("chatOnlineMinutes"));assertEquals(0,delta.get("$setOnInsert",Document.class).get("appSessionCount"));
        verify(online).updateOne(new Document("_id","O"),new Document("$set",new Document("lastFlushedAt",end).append("durationMinutes",10.0).append("updatedAt",end)));
    }
    @Test void noOpenRowsNeverInventTimeOrDailyDocuments(){store.stopAll("C",end);verifyNoInteractions(daily);verify(online,never()).updateOne(any(Bson.class),any(Bson.class));}
    @Test void stoppingInsightsUsesStringUserIdUtcDayAndExactRollingCutoff(){
        Date start=new Date(end.getTime()-1000);
        when(stats.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","S").append("lastActiveTime",start)
                .append("last7DaysOnlineTime",List.of(new Document("date","2026-11-05"),new Document("date","2026-11-06"),new Document("date","invalid"))));
        store.stopAll("C",end);var filter=ArgumentCaptor.forClass(Bson.class);verify(stats).findOneAndUpdate(filter.capture(),any(Bson.class),any(FindOneAndUpdateOptions.class));
        assertEquals(new Document("userType","cons").append("userID","C").append("for","app_chat_online").append("isOnline",true),filter.getValue());
        var update=ArgumentCaptor.forClass(Bson.class);verify(stats).updateOne(any(Bson.class),update.capture());
        var rows=((Document)update.getValue()).get("$set",Document.class).getList("last7DaysOnlineTime",Document.class);
        assertEquals(2,rows.size());assertEquals("2026-11-06",rows.get(0).get("date"));assertEquals(1000L,rows.get(1).get("duration"));assertEquals("2026-11-12",rows.get(1).get("date"));
    }
    @Test void missingInsightsStartTimeProducesZeroWithoutNullFailure(){
        when(stats.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","S"));
        store.stopAll("C",end);verify(stats).updateOne(eq(new Document("_id","S")),any(Bson.class));
    }
    @Test void helperRequiresAnExistingMongoTransaction() throws Exception {
        assertEquals(Propagation.MANDATORY,CallTerminalAvailabilityStore.class.getMethod("stopAll",String.class,Date.class).getAnnotation(Transactional.class).propagation());
        assertEquals("consultant_online_dailies",Collections.CONSULTANT_ONLINE_DAILY);
    }
    @Test void failedDailyIncrementMustAbortTheParentTerminalTransaction(){
        when(online.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(new Document("_id","O").append("startTime",new Date(end.getTime()-60000)));
        doThrow(new IllegalStateException("injected database failure")).when(daily).updateOne(any(Bson.class),any(Bson.class),any(UpdateOptions.class));
        assertThrows(IllegalStateException.class,()->store.stopAll("C",end));verify(stats,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void busySessionTracksOriginalElapsedTimeWithoutClosingAppOrAvailability(){
        Date started=new Date(end.getTime()-120_000);store.recordBusy("C","audio",started,end,120,"R");var record=ArgumentCaptor.forClass(Document.class);verify(online).insertOne(record.capture());
        assertEquals("BUSY_CALL",record.getValue().get("type"));assertEquals(false,record.getValue().get("status"));assertEquals(2.0,record.getValue().get("durationMinutes"));assertEquals("R",record.getValue().get("meta",Document.class).get("waitlistId"));
        var updates=ArgumentCaptor.forClass(Bson.class);verify(daily,times(2)).updateOne(any(Bson.class),updates.capture(),any(UpdateOptions.class));
        assertEquals(2.0,((Document)updates.getAllValues().get(0)).get("$inc",Document.class).get("callBusyMinutes"));assertEquals(1,((Document)updates.getAllValues().get(1)).get("$inc",Document.class).get("callBusyCount"));
        verifyNoInteractions(stats);verify(online,never()).findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class));
    }
    @Test void zeroBusyDurationDoesNotInventSessionOrCounts(){store.recordBusy("C","chat",end,end,0,"R");verifyNoInteractions(online,daily,stats);}
}
