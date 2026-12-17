package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.Period;
import org.bson.Document;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.*;

class ConsultantStatisticsServiceTest {
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-11-17T03:00:00Z"),ZoneOffset.UTC);
    static Stream<Arguments> gates(){List<Arguments> rows=new ArrayList<>();for(boolean daily:List.of(false,true))for(boolean weekly:List.of(false,true))for(boolean writes:List.of(false,true))for(boolean review:List.of(false,true))for(String owner:Arrays.asList(null,"","node","java","JAVA"))for(Period period:Period.values())rows.add(Arguments.of(daily,weekly,writes,review,owner,period));return rows.stream();}
    @ParameterizedTest @MethodSource("gates") void everyEntryPointRequiresItsOwnFlagAndAuthority(boolean daily,boolean weekly,boolean writes,boolean review,String owner,Period period) {
        var store=mock(ConsultantStatisticsStore.class);var online=mock(ConsultantOnlineTimeService.class);
        when(store.waitlistRows(any())).thenReturn(List.of());when(store.onlineRows(any())).thenReturn(List.of());when(store.publish(any(),anyList(),any())).thenReturn(3L);
        var service=new ConsultantStatisticsService(store,online,daily,weekly,writes,review,owner,CLOCK);
        boolean ready=(period==Period.DAILY?daily:weekly)&&writes&&review&&"java".equals(owner);
        if(ready)assertEquals(3,period==Period.DAILY?service.runDaily():service.runWeekly());
        else{assertThrows(ConsultantStatisticsService.Disabled.class,()->{if(period==Period.DAILY)service.runDaily();else service.runWeekly();});verifyNoInteractions(store,online);}
    }
    @Test void startupIsSafeByDefaultAndRejectsHalfEnabledOwnership() {
        var store=mock(ConsultantStatisticsStore.class);var online=mock(ConsultantOnlineTimeService.class);
        assertDoesNotThrow(()->new ConsultantStatisticsService(store,online,false,false,false,false,"",CLOCK).validateActivation());
        assertThrows(ConsultantStatisticsService.Disabled.class,()->new ConsultantStatisticsService(store,online,true,false,true,false,"java",CLOCK).validateActivation());verifyNoInteractions(store,online);
    }
    @Test void dailyStartupAlsoRequiresOnlineFlushOwnershipWithoutWriting() {
        var store=mock(ConsultantStatisticsStore.class);var online=mock(ConsultantOnlineTimeService.class);
        doThrow(new ConsultantOnlineTimeService.Disabled()).when(online).requireStatisticsFlushReady();
        assertThrows(ConsultantOnlineTimeService.Disabled.class,()->new ConsultantStatisticsService(store,online,true,false,true,true,"java",CLOCK).validateActivation());verifyNoInteractions(store);
    }
    @Test void dailyFlushCompletesBeforeReadingAndPublishing() {
        var f=fixture();var row=new Document("consultant_id","111111111111111111111111").append("New_Customer",2);
        when(f.store.waitlistRows(any())).thenReturn(List.of(row));f.service.runDaily();
        var order=inOrder(f.online,f.store);order.verify(f.online).flushForStatistics();order.verify(f.store).waitlistRows(any());order.verify(f.store).publish(any(),anyList(),eq(Date.from(CLOCK.instant())));
        verify(f.store,never()).onlineRows(any());
    }
    @Test void failedFlushCannotReadOrResetStatistics() {
        var f=fixture();doThrow(new IllegalStateException("synthetic flush failure")).when(f.online).flushForStatistics();
        assertThrows(IllegalStateException.class,f.service::runDaily);verifyNoInteractions(f.store);
    }
    @Test void failedDailyAggregateCannotPublishReset() {
        var f=fixture();when(f.store.waitlistRows(any())).thenThrow(new IllegalStateException("synthetic aggregation failure"));
        assertThrows(IllegalStateException.class,f.service::runDaily);verify(f.online).flushForStatistics();verify(f.store,never()).publish(any(),anyList(),any());
    }
    @Test void weeklyDoesNotInventAFlushAndRequiresBothReadResults() {
        var f=fixture();when(f.store.onlineRows(any())).thenThrow(new IllegalStateException("synthetic online failure"));
        assertThrows(IllegalStateException.class,f.service::runWeekly);verifyNoInteractions(f.online);verify(f.store,never()).publish(any(),anyList(),any());
    }
    @Test void publicationFailurePropagatesWithoutAnUnboundedRetry() {
        var f=fixture();when(f.store.publish(any(),anyList(),any())).thenThrow(new IllegalStateException("synthetic publication failure"));
        assertThrows(IllegalStateException.class,f.service::runWeekly);verify(f.store,times(1)).publish(any(),anyList(),any());
    }
    record Fixture(ConsultantStatisticsStore store,ConsultantOnlineTimeService online,ConsultantStatisticsService service){}
    Fixture fixture(){var store=mock(ConsultantStatisticsStore.class);var online=mock(ConsultantOnlineTimeService.class);when(store.waitlistRows(any())).thenReturn(List.of());when(store.onlineRows(any())).thenReturn(List.of());return new Fixture(store,online,new ConsultantStatisticsService(store,online,true,true,true,true,"java",CLOCK));}
}
