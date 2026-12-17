package com.vedicmeet.appserver.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves the double-run guard: a background-execution flag ON without its ownership variable set to
 * "java" must refuse startup, and the safe defaults (all flags false) must start cleanly.
 */
class OwnershipGuardTest {

    /** Builds a guard with all flags off and no ownership declared, overridden per test. */
    private static OwnershipGuard guard(boolean cron, boolean callTimer, boolean callOutbox,
                                        boolean liveEventTimer, boolean taskReminder,
                                        String cronOwner, String callOwner, String liveEventOwner,
                                        String taskReminderOwner) {
        return new OwnershipGuard(cron, callTimer, callOutbox, liveEventTimer, taskReminder,
                cronOwner, callOwner, liveEventOwner, taskReminderOwner);
    }

    @Test
    void safeDefaultsStartCleanly() {
        OwnershipGuard g = guard(false, false, false, false, false, "", "", "", "");
        assertDoesNotThrow(g::verify);
    }

    @Test
    void cronEnabledWithoutOwnerRefusesToStart() {
        OwnershipGuard g = guard(true, false, false, false, false, "", "", "", "");
        IllegalStateException ex = assertThrows(IllegalStateException.class, g::verify);
        assertThat(ex.getMessage()).contains("VEDICMEET_OWNERSHIP_CRON");
    }

    @Test
    void cronEnabledWithNodeOwnerRefusesToStart() {
        OwnershipGuard g = guard(true, false, false, false, false, "node", "", "", "");
        assertThrows(IllegalStateException.class, g::verify);
    }

    @Test
    void cronEnabledWithJavaOwnerStarts() {
        OwnershipGuard g = guard(true, false, false, false, false, "java", "", "", "");
        assertDoesNotThrow(g::verify);
    }

    @Test
    void ownerValueIsCaseAndWhitespaceInsensitive() {
        OwnershipGuard g = guard(true, false, false, false, false, "  Java ", "", "", "");
        assertDoesNotThrow(g::verify);
    }

    @Test
    void callTimerWorkerWithoutOwnerRefusesToStart() {
        OwnershipGuard g = guard(false, true, false, false, false, "", "", "", "");
        IllegalStateException ex = assertThrows(IllegalStateException.class, g::verify);
        assertThat(ex.getMessage()).contains("VEDICMEET_OWNERSHIP_CALL");
    }

    @Test
    void callOutboxWorkerWithoutOwnerRefusesToStart() {
        OwnershipGuard g = guard(false, false, true, false, false, "", "", "", "");
        assertThrows(IllegalStateException.class, g::verify);
    }

    @Test
    void callWorkersWithJavaOwnerStart() {
        OwnershipGuard g = guard(false, true, true, false, false, "", "java", "", "");
        assertDoesNotThrow(g::verify);
    }

    @Test
    void liveEventTimerWorkerWithoutOwnerRefusesToStart() {
        OwnershipGuard g = guard(false, false, false, true, false, "", "", "", "");
        IllegalStateException ex = assertThrows(IllegalStateException.class, g::verify);
        assertThat(ex.getMessage()).contains("VEDICMEET_OWNERSHIP_LIVE_EVENT");
    }

    @Test
    void taskReminderWorkerWithoutOwnerRefusesToStart() {
        OwnershipGuard g = guard(false, false, false, false, true, "", "", "", "");
        IllegalStateException ex = assertThrows(IllegalStateException.class, g::verify);
        assertThat(ex.getMessage()).contains("VEDICMEET_OWNERSHIP_TASK_REMINDER");
    }

    @Test
    void allWorkersOnWithAllJavaOwnersStart() {
        OwnershipGuard g = guard(true, true, true, true, true, "java", "java", "java", "java");
        assertDoesNotThrow(g::verify);
    }

    @Test
    void everyUndeclaredConcernIsReportedTogether() {
        OwnershipGuard g = guard(true, true, false, true, true, "", "", "", "");
        IllegalStateException ex = assertThrows(IllegalStateException.class, g::verify);
        assertThat(ex.getMessage())
                .contains("VEDICMEET_OWNERSHIP_CRON")
                .contains("VEDICMEET_OWNERSHIP_CALL")
                .contains("VEDICMEET_OWNERSHIP_LIVE_EVENT")
                .contains("VEDICMEET_OWNERSHIP_TASK_REMINDER");
    }

    // --- Spring wiring: the @PostConstruct guard must actually abort context startup. ---

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(OwnershipGuard.class);

    @Test
    void contextStartsWithSafeDefaults() {
        contextRunner.run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void contextFailsWhenCronEnabledWithoutOwnership() {
        contextRunner.withPropertyValues("vedicmeet.cron.enabled=true")
                .run(context -> assertThat(context)
                        .hasFailed()
                        .getFailure()
                        .hasRootCauseInstanceOf(IllegalStateException.class));
    }

    @Test
    void contextStartsWhenCronEnabledWithJavaOwnership() {
        contextRunner.withPropertyValues("vedicmeet.cron.enabled=true", "vedicmeet.ownership.cron=java")
                .run(context -> assertThat(context).hasNotFailed());
    }
}
