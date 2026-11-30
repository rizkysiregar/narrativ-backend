package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.moderation.internal.ReportEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.moderation.internal.ReportAction;
import com.rizkysiregar.narrativ.moderation.internal.ReportReason;
import com.rizkysiregar.narrativ.moderation.ReportStatus;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private ReportRepository reportRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity author;
    private UserEntity reporter;
    private UserEntity admin;
    private PostEntity post;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        author = data.user("author");
        reporter = data.user("reporter");
        admin = data.user("the_admin");
        post = data.post(author, "reported post");
    }

    private ReportEntity report(UserEntity by, ReportTargetType type, UUID target, ReportStatus status) {
        return em.persistAndFlush(ReportEntity.builder().reporterId(by.getId()).targetType(type).targetId(target)
                .reason(ReportReason.SPAM).status(status).build());
    }

    private ReportEntity reload(ReportEntity report) {
        em.clear();
        return reportRepository.findById(report.getId()).orElseThrow();
    }

    @Test
    void aUserReportingTheSameTargetTwiceIsDetectedButNotAnotherUserOrAnotherTarget() {
        report(reporter, ReportTargetType.POST, post.getId(), ReportStatus.OPEN);

        assertTrue(reportRepository.existsByReporterIdAndTargetTypeAndTargetId(reporter.getId(), ReportTargetType.POST, post.getId()));
        assertFalse(reportRepository.existsByReporterIdAndTargetTypeAndTargetId(author.getId(), ReportTargetType.POST, post.getId()));
        assertFalse(reportRepository.existsByReporterIdAndTargetTypeAndTargetId(reporter.getId(), ReportTargetType.COMMENT, post.getId()));
    }

    @Test
    void reportsAreCountedByStatusAndPerTarget() {
        report(reporter, ReportTargetType.POST, post.getId(), ReportStatus.OPEN);
        report(author, ReportTargetType.POST, post.getId(), ReportStatus.DISMISSED);
        report(reporter, ReportTargetType.USER, author.getId(), ReportStatus.OPEN);

        assertEquals(2, reportRepository.countByStatus(ReportStatus.OPEN));
        assertEquals(2, reportRepository.countByTargetTypeAndTargetId(ReportTargetType.POST, post.getId()));
        assertEquals(1, reportRepository.countByTargetTypeAndTargetIdAndStatus(ReportTargetType.POST, post.getId(), ReportStatus.OPEN));
    }

    @Test
    void anAdminActionClosesOnlyTheOpenReportsOfThatTarget() {
        ReportEntity open = report(reporter, ReportTargetType.POST, post.getId(), ReportStatus.OPEN);
        ReportEntity alreadyDismissed = report(author, ReportTargetType.POST, post.getId(), ReportStatus.DISMISSED);
        PostEntity otherPost = data.post(author, "another post");
        ReportEntity otherTarget = report(reporter, ReportTargetType.POST, otherPost.getId(), ReportStatus.OPEN);
        Instant now = Instant.now();

        int closed = reportRepository.closeOpenForTarget(ReportTargetType.POST, post.getId(), admin.getId(), now, ReportAction.TAKEDOWN, "taken down");

        assertEquals(1, closed);
        ReportEntity resolved = reload(open);
        assertEquals(ReportStatus.RESOLVED, resolved.getStatus());
        assertEquals(admin.getId(), resolved.getResolvedBy());
        assertNotNull(resolved.getResolvedAt());
        assertEquals(ReportAction.TAKEDOWN, resolved.getResolutionAction());
        assertEquals("taken down", resolved.getResolutionNote());
        assertEquals(ReportStatus.DISMISSED, reload(alreadyDismissed).getStatus(), "a closed report keeps its own outcome");
        assertEquals(ReportStatus.OPEN, reload(otherTarget).getStatus());
    }

    @Test
    void closingTheReportsOfAPostsCommentsLeavesEverythingElseOpen() {
        UserEntity commenter = data.user("commenter");
        data.comment(commenter, post, "rude");
        CommentEntity comment = em.getEntityManager()
                .createQuery("SELECT c FROM CommentEntity c WHERE c.post.id = :post", CommentEntity.class)
                .setParameter("post", post.getId()).getSingleResult();
        ReportEntity onComment = report(reporter, ReportTargetType.COMMENT, comment.getId(), ReportStatus.OPEN);
        ReportEntity onPost = report(reporter, ReportTargetType.POST, post.getId(), ReportStatus.OPEN);
        // a real comment, on another post: its report must stay open when this post is hard deleted
        PostEntity otherPost = data.post(author, "another post");
        data.comment(commenter, otherPost, "also rude");
        CommentEntity commentOnOtherPost = em.getEntityManager()
                .createQuery("SELECT c FROM CommentEntity c WHERE c.post.id = :post", CommentEntity.class)
                .setParameter("post", otherPost.getId()).getSingleResult();
        ReportEntity onUnrelatedComment = report(reporter, ReportTargetType.COMMENT, commentOnOtherPost.getId(), ReportStatus.OPEN);

        int closed = reportRepository.closeOpenForCommentsOfPost(post.getId(), admin.getId(), Instant.now(), ReportAction.HARD_DELETE, "post deleted");

        assertEquals(1, closed);
        assertEquals(ReportStatus.RESOLVED, reload(onComment).getStatus());
        assertEquals(ReportAction.HARD_DELETE, reload(onComment).getResolutionAction());
        assertEquals(ReportStatus.OPEN, reload(onPost).getStatus(), "the post's own reports are closed by another call");
        assertEquals(ReportStatus.OPEN, reload(onUnrelatedComment).getStatus());
        assertNull(reload(onPost).getResolvedBy());
    }
}
