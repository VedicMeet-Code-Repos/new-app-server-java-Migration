package com.vedicmeet.appserver.cron;

import com.vedicmeet.appserver.admin.WaitlistEntryTrackingService;
import com.vedicmeet.appserver.consultant.ConsultantStatisticsService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

class LegacyCronSchedulerTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(LegacyCronScheduler.class)
            .withBean(LegacyCronService.class, () -> mock(LegacyCronService.class))
            .withBean(ConsultantStatisticsService.class, () -> mock(ConsultantStatisticsService.class))
            .withBean(WaitlistEntryTrackingService.class, () -> mock(WaitlistEntryTrackingService.class))
            .withBean(RedisLockService.class, () -> mock(RedisLockService.class));

    @Test
    void absentWithSafeDefaults() {
        context.run(c -> assertFalse(c.containsBean("legacyCronScheduler")));
    }

    @Test
    void absentWhenCronOnButWritesOff() {
        context.withPropertyValues("vedicmeet.cron.enabled=true",
                "vedicmeet.migration.writes-enabled=false")
                .run(c -> assertFalse(c.containsBean("legacyCronScheduler")));
    }

    @Test
    void existsOnlyAfterBothMasterGatesAreOn() {
        context.withPropertyValues("vedicmeet.cron.enabled=true",
                "vedicmeet.migration.writes-enabled=true")
                .run(c -> assertNotNull(c.getBean(LegacyCronScheduler.class)));
    }

    @Test
    void legacyNodeLocalTriggersRunInUtc() throws Exception {
        assertEquals("UTC", triggerZone("dailyMaintenance"));
        assertEquals("UTC", triggerZone("monthlyMaintenance"));
        assertEquals("UTC", triggerZone("pabblyNewUsers"));
        assertEquals("UTC", triggerZone("uninstallDetection"));
        assertEquals("UTC", triggerZone("interaktUnconsulted"));
        assertEquals("UTC", triggerZone("interaktOneConsult"));
        assertEquals("Asia/Kolkata", triggerZone("pabblyFreeConsultsNoon"));
        assertEquals("UTC", triggerZone("consultantDailyStats"));
        assertEquals("UTC", triggerZone("consultantWeeklyStats"));
    }

    private String triggerZone(String method) throws Exception {
        return LegacyCronScheduler.class.getDeclaredMethod(method).getAnnotation(Scheduled.class).zone();
    }
}
