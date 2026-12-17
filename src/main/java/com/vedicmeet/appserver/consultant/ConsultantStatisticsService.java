package com.vedicmeet.appserver.consultant;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import static com.vedicmeet.appserver.consultant.ConsultantStatisticsPlan.*;

/** No public maintenance endpoint. Every invocation independently checks execution/ownership. */
@Service
public class ConsultantStatisticsService {
    private final ConsultantStatisticsStore store;
    private final ConsultantOnlineTimeService online;
    private final boolean dailyEnabled,weeklyEnabled,writes,approved;
    private final String owner;
    private final Clock clock;
    @Autowired
    public ConsultantStatisticsService(ConsultantStatisticsStore store,ConsultantOnlineTimeService online,
            @Value("${vedicmeet.cron.consultant-daily-stats-enabled:false}")boolean dailyEnabled,
            @Value("${vedicmeet.cron.consultant-weekly-stats-enabled:false}")boolean weeklyEnabled,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,
            @Value("${vedicmeet.cron.consultant-statistics-review-approved:false}")boolean approved,
            @Value("${vedicmeet.ownership.consultant-statistics:}")String owner) {
        this(store,online,dailyEnabled,weeklyEnabled,writes,approved,owner,Clock.systemUTC());
    }
    public ConsultantStatisticsService(ConsultantStatisticsStore store,ConsultantOnlineTimeService online,
            boolean dailyEnabled,boolean weeklyEnabled,boolean writes,boolean approved,String owner,Clock clock) {
        this.store=store;this.online=online;this.dailyEnabled=dailyEnabled;this.weeklyEnabled=weeklyEnabled;
        this.writes=writes;this.approved=approved;this.owner=owner;this.clock=Objects.requireNonNull(clock);
    }
    @PostConstruct public void validateActivation() {
        if((dailyEnabled||weeklyEnabled)&&!ready())throw new Disabled();
        if(dailyEnabled)online.requireStatisticsFlushReady();
    }
    public long runDaily() {
        require(dailyEnabled);online.flushForStatistics();
        Window window=window(Period.DAILY,clock.instant());
        var rows=store.waitlistRows(window);
        return store.publish(window,operations(Period.DAILY,rows,List.of()),Date.from(clock.instant()));
    }
    public long runWeekly() {
        require(weeklyEnabled);Window window=window(Period.WEEKLY,clock.instant());
        var rows=store.waitlistRows(window);var onlineRows=store.onlineRows(window);
        return store.publish(window,operations(Period.WEEKLY,rows,onlineRows),Date.from(clock.instant()));
    }
    private boolean ready(){return writes&&approved&&"java".equals(owner);}
    private void require(boolean enabled){if(!enabled||!ready())throw new Disabled();}
    public static final class Disabled extends IllegalStateException {public Disabled(){super("CONSULTANT_STATISTICS_OWNERSHIP_REVIEW_REQUIRED");}}
}
