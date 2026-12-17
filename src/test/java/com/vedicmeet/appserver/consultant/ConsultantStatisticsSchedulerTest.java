package com.vedicmeet.appserver.consultant;

import com.vedicmeet.appserver.cron.*;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ConsultantStatisticsSchedulerTest {
    @Test void sourceSundayUtcScheduleReallyIsMondayIst()throws Exception{
        var annotation=LegacyCronScheduler.class.getDeclaredMethod("consultantWeeklyStats").getAnnotation(Scheduled.class);
        assertEquals("UTC",annotation.zone());assertEquals("${vedicmeet.cron.consultant-weekly-stats:0 30 21 * * SUN}",annotation.cron());
        var next=CronExpression.parse("0 30 21 * * SUN").next(ZonedDateTime.parse("2026-11-21T21:30:00Z"));
        assertNotNull(next);assertEquals(ZonedDateTime.parse("2026-11-23T03:00:00+05:30[Asia/Kolkata]"),next.withZoneSameInstant(ZoneId.of("Asia/Kolkata")));
    }
    @Test void bothActualAggregatorsAreWiredThroughTheirOwnSourceLocks(){
        var jobs=mock(LegacyCronService.class);var locks=mock(RedisLockService.class);var stats=mock(ConsultantStatisticsService.class);
        when(locks.withCronLock(anyString(),any(Runnable.class),anyLong())).thenAnswer(i->{((Runnable)i.getArgument(1)).run();return null;});
        var scheduler=new LegacyCronScheduler(jobs,locks,stats,false,false,false,false,false,false,false,true,true);
        scheduler.consultantDailyStats();scheduler.consultantWeeklyStats();verify(stats).runDaily();verify(stats).runWeekly();
        verify(locks).withCronLock(eq("update-consultant-daily-stats"),any(),eq(600L));verify(locks).withCronLock(eq("update-consultant-weekly-stats"),any(),eq(600L));verifyNoInteractions(jobs);
    }
    @Test void disabledDailyAndWeeklyNeverAcquireALockOrTouchStatistics(){
        var jobs=mock(LegacyCronService.class);var locks=mock(RedisLockService.class);var stats=mock(ConsultantStatisticsService.class);
        var scheduler=new LegacyCronScheduler(jobs,locks,stats,false,false,false,false,false,false,false,false,false);
        scheduler.consultantDailyStats();scheduler.consultantWeeklyStats();verifyNoInteractions(jobs,locks,stats);
    }
    @Test void statisticsFlushRequiresEveryExistingOnlineTimeAuthorityGate(){
        for(boolean enabled:List.of(false,true))for(boolean writes:List.of(false,true))for(boolean review:List.of(false,true))for(boolean reconcile:List.of(false,true))for(String owner:List.of("","node","java","JAVA")){
            var store=mock(ConsultantOnlineTimeStore.class);when(store.flushOpenSessions(any(Date.class))).thenReturn(2);
            var online=new ConsultantOnlineTimeService(store,enabled,writes,review,reconcile,owner);
            if(enabled&&writes&&review&&reconcile&&owner.equals("java")){assertEquals(2,online.flushForStatistics());verify(store).flushOpenSessions(any(Date.class));}
            else{assertThrows(ConsultantOnlineTimeService.Disabled.class,online::flushForStatistics);verifyNoInteractions(store);}
        }
    }
}
