package com.vedicmeet.appserver.call;

import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Command/fault tests, not replica-set rollback proof. */
class CompletionBusyAccountingTest {
    CompletionDeliveryStoreTest fixture;
    Date end=Date.from(Instant.parse("2026-11-13T06:00:00Z"));

    @BeforeEach void setup(){
        fixture=new CompletionDeliveryStoreTest();fixture.setup();
        fixture.row.append("timeLap",new Document("startTime",new Date(end.getTime()-120_000)).append("endTime",end))
                .append("onCompletion",new Document("callDurationInSeconds",120));
    }
    void execute(){fixture.store.recordBusy(fixture.job);}

    @ParameterizedTest @CsvSource({"chat,BUSY_CHAT,chat","audio,BUSY_CALL,call","call,BUSY_CALL,call","voice,BUSY_CALL,call","video,BUSY_VIDEO,video","unknown,BUSY_CHAT,chat"})
    void everySourceModeRecordsOriginalElapsedMinutesAndOneCount(String mode,String type,String prefix){
        fixture.row.get("session_info",Document.class).put("mode",mode);execute();
        var record=ArgumentCaptor.forClass(Document.class);
        verify(fixture.collection(Collections.ONLINE_RECORDS)).insertOne(record.capture());
        assertEquals(type,record.getValue().get("type"));assertEquals(2.0,record.getValue().get("durationMinutes"));
        assertEquals(end,record.getValue().get("endTime"));assertEquals("R",record.getValue().get("meta",Document.class).get("waitlistId"));
        var changes=ArgumentCaptor.forClass(Bson.class);
        verify(fixture.collection(Collections.CONSULTANT_ONLINE_DAILY),times(2)).updateOne(any(Bson.class),changes.capture(),any(UpdateOptions.class));
        assertEquals(2.0,((Document)changes.getAllValues().get(0)).get("$inc",Document.class).get(prefix+"BusyMinutes"));
        assertEquals(1,((Document)changes.getAllValues().get(1)).get("$inc",Document.class).get(prefix+"BusyCount"));
        verify(fixture.outbox).fenceClaim(fixture.job);
        verify(fixture.collection(Collections.WAITLISTS)).updateOne(argThat(v->fixture.job.id().equals(((Document)v).get("session_info.completionId"))&&"A".equals(((Document)v).get("session_info.callAttemptId"))),
                eq(new Document("$set",new Document("session_info.completionBusyId",fixture.job.id()))));
        verifyNoInteractions(fixture.collection(Collections.USERS),fixture.collection(Collections.CONSULTANTS),fixture.collection(Collections.WALLET_TRANSACTIONS),fixture.collection(Collections.STATS));
    }
    @Test void retryAfterMetricsCommitCannotDuplicateBusyHistoryOrDailyCounts(){
        fixture.row.get("session_info",Document.class).put("completionBusyId",fixture.job.id());execute();
        verifyNoInteractions(fixture.collection(Collections.ONLINE_RECORDS),fixture.collection(Collections.CONSULTANT_ONLINE_DAILY));
    }
    @Test void anOlderAttemptMarkerCannotSkipTheCurrentReceipt(){
        fixture.row.get("session_info",Document.class).put("completionBusyId","CALL_COMPLETION:old");execute();
        verify(fixture.collection(Collections.ONLINE_RECORDS)).insertOne(any(Document.class));
    }
    @Test void changedAttemptOrLeaseCannotWriteAnyReporting(){
        fixture.row.get("session_info",Document.class).put("callAttemptId","B");
        assertThrows(CallCompletionDeliveryStore.Superseded.class,this::execute);
        verifyNoInteractions(fixture.collection(Collections.ONLINE_RECORDS),fixture.collection(Collections.CONSULTANT_ONLINE_DAILY));
        fixture.row.get("session_info",Document.class).put("callAttemptId","A");
        doThrow(new IllegalStateException("lease lost")).when(fixture.outbox).fenceClaim(fixture.job);
        assertThrows(IllegalStateException.class,this::execute);
        verifyNoInteractions(fixture.collection(Collections.ONLINE_RECORDS),fixture.collection(Collections.CONSULTANT_ONLINE_DAILY));
    }
    @Test void dailyWriteFailureCannotMarkMetricsAsDelivered(){
        doThrow(new IllegalStateException("daily failure")).when(fixture.collection(Collections.CONSULTANT_ONLINE_DAILY)).updateOne(any(Bson.class),any(Bson.class),any(UpdateOptions.class));
        assertThrows(IllegalStateException.class,this::execute);
        verify(fixture.collection(Collections.WAITLISTS),never()).updateOne(any(Bson.class),argThat((Bson v)->((Document)v).containsKey("$set")));
    }
    @Test void lostReceiptMarkerIsAnErrorNotSuccessfulAccounting(){
        when(fixture.collection(Collections.WAITLISTS).updateOne(any(Bson.class),argThat((Bson v)->v instanceof Document d&&d.containsKey("$set")))).thenReturn(UpdateResult.acknowledged(0,0L,null));
        assertThrows(CallCompletionDeliveryStore.Superseded.class,this::execute);
    }
    @Test void missingOriginalEndCannotTurnRetryTimeIntoBusyMinutes(){
        fixture.row.get("timeLap",Document.class).remove("endTime");assertThrows(IllegalStateException.class,this::execute);
        verifyNoInteractions(fixture.collection(Collections.ONLINE_RECORDS),fixture.collection(Collections.CONSULTANT_ONLINE_DAILY));
    }
    @ParameterizedTest @ValueSource(strings={"NaN","Infinity","-1"})
    void invalidFinancialDurationCannotEnterDailyMetrics(String input){
        fixture.row.get("onCompletion",Document.class).put("callDurationInSeconds",Double.valueOf(input));
        assertThrows(IllegalStateException.class,this::execute);verifyNoInteractions(fixture.collection(Collections.ONLINE_RECORDS));
    }
    @Test void zeroDurationRecordsOnlyTheReceiptNotAnInventedBusySession(){
        fixture.row.put("timeLap",new Document("startTime",end).append("endTime",end));fixture.row.put("onCompletion",new Document("callDurationInSeconds",0));execute();
        verifyNoInteractions(fixture.collection(Collections.ONLINE_RECORDS),fixture.collection(Collections.CONSULTANT_ONLINE_DAILY));
    }
    @Test void busyHistoryAndReceiptHaveAnExternallyAppliedTransactionBoundary()throws Exception{
        assertNotNull(CallCompletionDeliveryStore.class.getMethod("recordBusy",CallIntegrationOutboxService.ClaimedJob.class).getAnnotation(Transactional.class));
    }
}
