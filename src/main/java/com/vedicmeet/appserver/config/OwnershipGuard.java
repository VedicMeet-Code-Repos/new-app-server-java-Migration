package com.vedicmeet.appserver.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Startup guard against Node/Java <b>double-run</b> of background execution owners.
 *
 * <p>Context (see OWNERSHIP_AND_FLAGS.md): this service runs ALONGSIDE the Node service against the
 * SAME MongoDB and Redis. Node registers every cron and BullMQ worker in each eligible process and
 * relies on a shared Redis lock ({@code cron:lock:<name>}) for single-runner. The Java workers are
 * additionally protected cross-instance by an atomic Mongo claim on Java-only queues. Neither of those
 * mechanisms stops an operator from <i>flipping a Java background flag ON while Node still owns that
 * concern</i> — a split-brain where both runtimes sweep/settle the same data.</p>
 *
 * <p>This guard closes that operational gap: when a background-execution flag is ON, the matching
 * ownership variable MUST explicitly declare Java as the owner, otherwise the application refuses to
 * start. The ownership variables default to empty, so with every flag at its safe default (all false)
 * this guard is a no-op and does not change default startup or any flag.</p>
 *
 * <p>Scope is deliberately limited to the scheduled timer/cron/queue workers named in the prompt:
 * the cron schedulers, the call timer/outbox workers, the live-event replay timer worker and the
 * task-reminder worker. Request-driven concerns (REST writes, money routes, socket writes) are
 * mutually excluded by the gateway routing one upstream per request and are not guarded here.</p>
 */
@Component
public class OwnershipGuard {

    private static final Logger log = LoggerFactory.getLogger(OwnershipGuard.class);
    private static final String JAVA = "java";

    private final boolean cronEnabled;
    private final boolean callTimerWorkerEnabled;
    private final boolean callOutboxWorkerEnabled;
    private final boolean liveEventTimerWorkerEnabled;
    private final boolean taskReminderWorkerEnabled;

    private final String cronOwner;
    private final String callOwner;
    private final String liveEventOwner;
    private final String taskReminderOwner;

    public OwnershipGuard(
            @Value("${vedicmeet.cron.enabled:false}") boolean cronEnabled,
            @Value("${vedicmeet.call.timer-worker-enabled:false}") boolean callTimerWorkerEnabled,
            @Value("${vedicmeet.call.outbox-worker-enabled:false}") boolean callOutboxWorkerEnabled,
            @Value("${vedicmeet.live-event.timer-worker-enabled:false}") boolean liveEventTimerWorkerEnabled,
            @Value("${vedicmeet.task-reminder.worker-enabled:false}") boolean taskReminderWorkerEnabled,
            @Value("${vedicmeet.ownership.cron:}") String cronOwner,
            @Value("${vedicmeet.ownership.call:}") String callOwner,
            @Value("${vedicmeet.ownership.live-event:}") String liveEventOwner,
            @Value("${vedicmeet.ownership.task-reminder:}") String taskReminderOwner) {
        this.cronEnabled = cronEnabled;
        this.callTimerWorkerEnabled = callTimerWorkerEnabled;
        this.callOutboxWorkerEnabled = callOutboxWorkerEnabled;
        this.liveEventTimerWorkerEnabled = liveEventTimerWorkerEnabled;
        this.taskReminderWorkerEnabled = taskReminderWorkerEnabled;
        this.cronOwner = cronOwner;
        this.callOwner = callOwner;
        this.liveEventOwner = liveEventOwner;
        this.taskReminderOwner = taskReminderOwner;
    }

    /**
     * Fail fast if a background-execution flag is ON without the matching ownership declaration.
     * Package-private so unit tests can invoke it directly; also invoked by Spring at startup.
     */
    @PostConstruct
    void verify() {
        List<String> violations = new ArrayList<>();

        if (cronEnabled && !ownedByJava(cronOwner)) {
            violations.add(violation("vedicmeet.cron.enabled", "VEDICMEET_OWNERSHIP_CRON",
                    "cron schedulers (CronScheduler, LegacyCronScheduler)"));
        }
        if ((callTimerWorkerEnabled || callOutboxWorkerEnabled) && !ownedByJava(callOwner)) {
            String flag = callTimerWorkerEnabled
                    ? "vedicmeet.call.timer-worker-enabled"
                    : "vedicmeet.call.outbox-worker-enabled";
            violations.add(violation(flag, "VEDICMEET_OWNERSHIP_CALL",
                    "call timer/outbox workers (JavaCallTimerWorker, CallIntegrationOutboxWorker)"));
        }
        if (liveEventTimerWorkerEnabled && !ownedByJava(liveEventOwner)) {
            violations.add(violation("vedicmeet.live-event.timer-worker-enabled",
                    "VEDICMEET_OWNERSHIP_LIVE_EVENT",
                    "live-event replay timer worker (LiveEventReplayTimerWorker)"));
        }
        if (taskReminderWorkerEnabled && !ownedByJava(taskReminderOwner)) {
            violations.add(violation("vedicmeet.task-reminder.worker-enabled",
                    "VEDICMEET_OWNERSHIP_TASK_REMINDER",
                    "task-reminder worker (TaskReminderWorker)"));
        }

        if (!violations.isEmpty()) {
            throw new IllegalStateException(
                    "Refusing to start: a background-execution flag is ON but its ownership variable does "
                    + "not declare Java as the owner. This stops Node and Java from running the same "
                    + "timer/cron/queue at once. Set the ownership variable to 'java' ONLY after Node has "
                    + "stopped owning that concern (see OWNERSHIP_AND_FLAGS.md). Violations:\n - "
                    + String.join("\n - ", violations));
        }

        log.info("OwnershipGuard OK: background owners cron={} call={} liveEvent={} taskReminder={}",
                ownerState(cronEnabled, cronOwner),
                ownerState(callTimerWorkerEnabled || callOutboxWorkerEnabled, callOwner),
                ownerState(liveEventTimerWorkerEnabled, liveEventOwner),
                ownerState(taskReminderWorkerEnabled, taskReminderOwner));
    }

    private static boolean ownedByJava(String owner) {
        return owner != null && JAVA.equalsIgnoreCase(owner.trim());
    }

    private static String violation(String flag, String envVar, String what) {
        return flag + "=true requires " + envVar + "=java (Java would own " + what + ")";
    }

    private static String ownerState(boolean flagOn, String owner) {
        if (!flagOn) {
            return "node";
        }
        return ownedByJava(owner) ? "java" : "UNDECLARED";
    }
}
