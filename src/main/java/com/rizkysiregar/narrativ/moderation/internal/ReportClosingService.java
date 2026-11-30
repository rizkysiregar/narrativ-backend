package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutbox;
import com.rizkysiregar.narrativ.moderation.internal.ReportAction;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.post.internal.PostCrudRepository;
import com.rizkysiregar.narrativ.moderation.internal.ReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Closes the reports that are left open on a target an admin just acted on, so the queue never keeps reports
 * about content that is already gone, hidden or banned. Kept apart from {@link ReportService} because the
 * moderation services call it, while ReportService calls them.
 * <p>
 * Runs inside the transaction of the admin action it belongs to.
 */
@Service
@RequiredArgsConstructor
public class ReportClosingService {

    private final ReportRepository reportRepository;
    private final PostCrudRepository postRepository;
    private final EngagementOutbox engagementOutbox;

    @Transactional(propagation = Propagation.MANDATORY)
    public int closeOpenReports(ReportTargetType targetType, UUID targetId, UUID adminId, ReportAction action) {
        int closed = reportRepository.closeOpenForTarget(targetType, targetId, adminId, Instant.now(), action, autoNote(action));
        // each report closed on a post is one open report less in post_stats
        if (targetType == ReportTargetType.POST && closed > 0) {
            postRepository.findAuthorIdById(targetId).ifPresent(authorId -> {
                for (int i = 0; i < closed; i++) {
                    engagementOutbox.record(EngagementType.REPORT_CLOSED, targetId, authorId, adminId);
                }
            });
        }
        return closed;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int closeOpenReportsOfCommentsOnPost(UUID postId, UUID adminId, ReportAction action) {
        return reportRepository.closeOpenForCommentsOfPost(postId, adminId, Instant.now(), action, autoNote(action));
    }

    static String autoNote(ReportAction action) {
        return "Ditutup otomatis: target ditindak langsung oleh admin (" + action + ").";
    }
}
