package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.EngagementEvent;
import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Folds engagement events into post_stats. One event is one transaction: the event id is recorded and the counters
 * move together, so an event delivered twice (Kafka and the relay are both at-least-once) counts once, and a crash
 * in between leaves neither half behind.
 * <p>
 * What counts matches what the ranking always counted: a like or comment by the post author is ignored (nobody lifts
 * their own post), every open report counts.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PostStatsProjector {

    private final PostStatsRepository statsRepository;

    /**
     * Applies the event and returns false when it was applied before. An event that is broken (missing fields) is an
     * {@link IllegalArgumentException}: retrying cannot fix it, so the consumer sends it straight to the dead-letter
     * topic. A database error is not caught here: it is probably temporary, so the consumer retries.
     */
    @Transactional
    public boolean apply(EngagementEvent event) {
        validate(event);
        if (statsRepository.markEventProcessed(event.eventId()) == 0) {
            log.debug("ENGAGEMENT.PROJECT.DUPLICATE eventId={} type={} postId={}",
                    event.eventId(), event.type(), event.postId());
            return false;
        }

        boolean ownAction = event.actorId().equals(event.postAuthorId());
        long likes = 0;
        long comments = 0;
        long reports = 0;
        switch (event.type()) {
            case LIKED -> likes = ownAction ? 0 : 1;
            case UNLIKED -> likes = ownAction ? 0 : -1;
            case COMMENTED -> comments = ownAction ? 0 : 1;
            case COMMENT_DELETED -> comments = ownAction ? 0 : -1;
            case REPORTED -> reports = 1;
            case REPORT_CLOSED -> reports = -1;
        }
        if (likes != 0 || comments != 0 || reports != 0) {
            statsRepository.applyDelta(event.postId(), likes, comments, reports);
        }
        log.debug("ENGAGEMENT.PROJECT.APPLIED eventId={} type={} postId={}", event.eventId(), event.type(), event.postId());
        return true;
    }

    private static void validate(EngagementEvent event) {
        if (event == null || event.eventId() == null || event.type() == null || event.postId() == null
                || event.postAuthorId() == null || event.actorId() == null) {
            throw new IllegalArgumentException("Incomplete engagement event: " + event);
        }
    }
}
