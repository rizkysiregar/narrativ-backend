package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Recomputes post_stats of recent posts from the likes, comments and reports themselves and fixes what differs. It is
 * the safety net for a change that did not go through an event (a manual fix in the database, a bug), and it logs how
 * many posts were wrong, which is a measure of how far the projection can be trusted.
 * <p>
 * Off by default: an event that is committed but not yet projected when the job runs is counted twice (once by the
 * job, once by the projector), so the job is meant to run when the consumer has no lag. The next run puts it right.
 */
@Component
@Slf4j
@ConditionalOnProperty(name = "app.engagement.reconcile.enabled", havingValue = "true")
public class PostStatsReconcileJob {

    private final PostStatsRepository statsRepository;
    private final Clock clock;
    private final Duration window;

    public PostStatsReconcileJob(PostStatsRepository statsRepository, Clock clock,
                                 @Value("${app.engagement.reconcile.window:P7D}") Duration window) {
        this.statsRepository = statsRepository;
        this.clock = clock;
        this.window = window;
    }

    @Scheduled(initialDelayString = "${app.engagement.reconcile.initial-delay:PT30M}",
            fixedDelayString = "${app.engagement.reconcile.interval:PT24H}")
    @Transactional
    public void run() {
        try {
            // posts.created_at is a timestamp without zone, written with the server clock
            LocalDateTime since = LocalDateTime.now(clock.withZone(ZoneId.systemDefault())).minus(window);
            int fixed = statsRepository.reconcileSince(since);
            log.info("ENGAGEMENT.RECONCILE fixedPosts={} window={}", fixed, window);
        } catch (Exception e) {
            log.error("ENGAGEMENT.RECONCILE.FAILED reason={}", e.getMessage(), e);
        }
    }
}
