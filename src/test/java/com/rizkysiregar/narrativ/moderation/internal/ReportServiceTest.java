package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.user.UserManagementService;
import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutbox;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.moderation.internal.AdminPostDTO;
import com.rizkysiregar.narrativ.moderation.internal.AdminReportDTO;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.moderation.internal.ReportEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.moderation.internal.ReportAction;
import com.rizkysiregar.narrativ.moderation.internal.ReportReason;
import com.rizkysiregar.narrativ.moderation.ReportStatus;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.moderation.internal.AdminReportSearchRequest;
import com.rizkysiregar.narrativ.user.BanUserRequest;
import com.rizkysiregar.narrativ.moderation.internal.CreateReportRequest;
import com.rizkysiregar.narrativ.moderation.internal.DismissReportRequest;
import com.rizkysiregar.narrativ.moderation.internal.ModerationReasonRequest;
import com.rizkysiregar.narrativ.moderation.internal.ResolveReportRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.post.internal.PostCrudRepository;
import com.rizkysiregar.narrativ.post.internal.PostMediaRepository;
import com.rizkysiregar.narrativ.moderation.internal.ReportRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.common.util.Operation;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock
    private ReportRepository reportRepository;
    @Mock
    private PostCrudRepository postRepository;
    @Mock
    private PostMediaRepository postMediaRepository;
    @Mock
    private CommentRepository commentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AdminContentModerationService moderationService;
    @Mock
    private UserManagementService userManagementService;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private EngagementOutbox engagementOutbox;

    @InjectMocks
    private ReportService service;

    private final UUID reporterId = UUID.randomUUID();
    private final UUID adminId = UUID.randomUUID();

    private UserEntity user(String name) {
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername(name);
        user.setRole(Role.USER);
        return user;
    }

    private PostEntity post(UserEntity author) {
        return PostEntity.builder().id(UUID.randomUUID()).user(author).caption("caption")
                .createdAt(LocalDateTime.now()).build();
    }

    private CommentEntity comment(UserEntity author, PostEntity post) {
        return CommentEntity.builder().id(UUID.randomUUID()).user(author).post(post).content("text").build();
    }

    private ReportEntity openReport(ReportTargetType type, UUID targetId) {
        return ReportEntity.builder().id(UUID.randomUUID()).reporterId(reporterId).targetType(type)
                .targetId(targetId).reason(ReportReason.SPAM).build();
    }

    private void assertFails(GlobalMessage expected, HttpStatus status, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(expected.getMessage(), exception.getMessage());
        assertEquals(status, exception.getHttpStatus());
    }

    // ----------------------------------------------------------------- creating

    @Test
    void createReport_savesAnOpenReportForAVisiblePostOfSomeoneElse() {
        PostEntity post = post(user("author"));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        Operation result = service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.POST, post.getId().toString(), ReportReason.SPAM, "  buy now  "));

        assertEquals(Operation.CREATED, result);
        ArgumentCaptor<ReportEntity> saved = ArgumentCaptor.forClass(ReportEntity.class);
        verify(reportRepository).saveAndFlush(saved.capture());
        assertEquals(reporterId, saved.getValue().getReporterId());
        assertEquals(ReportTargetType.POST, saved.getValue().getTargetType());
        assertEquals(post.getId(), saved.getValue().getTargetId());
        assertEquals("buy now", saved.getValue().getDescription());
        // an open report on a post counts in the ranking, so Kafka hears about it
        verify(engagementOutbox).record(EngagementType.REPORTED, post.getId(), post.getUser().getId(), reporterId);
        assertEquals(ReportStatus.OPEN, saved.getValue().getStatus());
    }

    @Test
    void createReport_aReportOnACommentDoesNotTouchThePostCounters() {
        UserEntity commenter = user("commenter");
        PostEntity post = post(user("author"));
        CommentEntity comment = comment(commenter, post);
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        when(postRepository.existsInteractableById(post.getId())).thenReturn(true);

        service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.COMMENT, comment.getId().toString(), ReportReason.SPAM, null));

        verifyNoInteractions(engagementOutbox);
    }

    @Test
    void createReport_cannotReportYourselfOrYourOwnContent() {
        UserEntity me = new UserEntity();
        me.setId(reporterId);
        PostEntity mine = post(me);
        when(postRepository.findById(mine.getId())).thenReturn(Optional.of(mine));
        CommentEntity myComment = comment(me, post(user("other")));
        when(commentRepository.findById(myComment.getId())).thenReturn(Optional.of(myComment));
        when(postRepository.existsInteractableById(myComment.getPost().getId())).thenReturn(true);
        when(userRepository.findActiveById(reporterId)).thenReturn(Optional.of(me));

        assertFails(GlobalMessage.CANNOT_REPORT_OWN, HttpStatus.BAD_REQUEST, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.POST, mine.getId().toString(), ReportReason.SPAM, null)));
        assertFails(GlobalMessage.CANNOT_REPORT_OWN, HttpStatus.BAD_REQUEST, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.COMMENT, myComment.getId().toString(), ReportReason.SPAM, null)));
        assertFails(GlobalMessage.CANNOT_REPORT_OWN, HttpStatus.BAD_REQUEST, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.USER, reporterId.toString(), ReportReason.SPAM, null)));

        verify(reportRepository, never()).saveAndFlush(any());
    }

    @Test
    void createReport_targetsOtherUsersCannotSeeAreNotFound() {
        UserEntity banned = user("banned");
        banned.setStatus(UserStatus.BANNED);
        PostEntity deleted = post(user("a")); deleted.setDeleted(true);
        PostEntity takenDown = post(user("b")); takenDown.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        PostEntity ofBanned = post(banned);
        for (PostEntity p : new PostEntity[]{deleted, takenDown, ofBanned}) {
            when(postRepository.findById(p.getId())).thenReturn(Optional.of(p));
            assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> service.createReport(reporterId,
                    new CreateReportRequest(ReportTargetType.POST, p.getId().toString(), ReportReason.SPAM, null)));
        }

        CommentEntity onHiddenPost = comment(user("c"), post(user("d")));
        when(commentRepository.findById(onHiddenPost.getId())).thenReturn(Optional.of(onHiddenPost));
        when(postRepository.existsInteractableById(onHiddenPost.getPost().getId())).thenReturn(false);
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.COMMENT, onHiddenPost.getId().toString(), ReportReason.SPAM, null)));

        UUID bannedUserId = UUID.randomUUID();
        when(userRepository.findActiveById(bannedUserId)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.USER, bannedUserId.toString(), ReportReason.SPAM, null)));

        verify(reportRepository, never()).saveAndFlush(any());
    }

    @Test
    void createReport_duplicatesAreConflictsAlsoWhenTheyRaceThroughTheUniqueConstraint() {
        PostEntity post = post(user("author"));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        CreateReportRequest request = new CreateReportRequest(ReportTargetType.POST, post.getId().toString(), ReportReason.SPAM, null);

        when(reportRepository.existsByReporterIdAndTargetTypeAndTargetId(reporterId, ReportTargetType.POST, post.getId())).thenReturn(true);
        assertFails(GlobalMessage.REPORT_ALREADY_EXISTS, HttpStatus.CONFLICT, () -> service.createReport(reporterId, request));
        verify(reportRepository, never()).saveAndFlush(any());

        when(reportRepository.existsByReporterIdAndTargetTypeAndTargetId(reporterId, ReportTargetType.POST, post.getId())).thenReturn(false);
        when(reportRepository.saveAndFlush(any(ReportEntity.class))).thenThrow(new DataIntegrityViolationException("uk_reports_reporter_target"));
        assertFails(GlobalMessage.REPORT_ALREADY_EXISTS, HttpStatus.CONFLICT, () -> service.createReport(reporterId, request));
    }

    @Test
    void createReport_otherNeedsADescriptionAndABadIdIsBadRequest() {
        assertFails(GlobalMessage.REPORT_DESCRIPTION_REQUIRED, HttpStatus.BAD_REQUEST, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.USER, UUID.randomUUID().toString(), ReportReason.OTHER, "   ")));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.createReport(reporterId,
                new CreateReportRequest(ReportTargetType.POST, "not-a-uuid", ReportReason.SPAM, null)));
        verifyNoInteractions(postRepository, userRepository);
    }

    // ---------------------------------------------------------------- resolving

    @Test
    void resolve_none_closesTheReportWithoutTouchingTheTarget() {
        ReportEntity report = openReport(ReportTargetType.POST, UUID.randomUUID());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));

        AdminReportDTO result = service.resolve(report.getId().toString(), new ResolveReportRequest(ReportAction.NONE, null), adminId);

        assertEquals(ReportStatus.RESOLVED, report.getStatus());
        assertEquals(ReportAction.NONE, report.getResolutionAction());
        assertEquals(adminId, report.getResolvedBy());
        assertNotNull(report.getResolvedAt());
        assertEquals(ReportStatus.RESOLVED, result.status());
        verifyNoInteractions(moderationService, userManagementService);
        verify(auditLogService).record(eq(AdminAuditAction.REPORT_RESOLVE), eq(AuditTargetType.REPORT),
                eq(report.getId().toString()), isNull(), any());
    }

    @Test
    void resolve_aPostReportClosedIsOneOpenReportLessForKafka() {
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ReportEntity report = openReport(ReportTargetType.POST, postId);
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findAuthorIdById(postId)).thenReturn(Optional.of(authorId));

        service.resolve(report.getId().toString(), new ResolveReportRequest(ReportAction.NONE, null), adminId);

        verify(engagementOutbox).record(EngagementType.REPORT_CLOSED, postId, authorId, adminId);
    }

    @Test
    void resolve_aCommentReportClosedRecordsNothingForKafka() {
        ReportEntity report = openReport(ReportTargetType.COMMENT, UUID.randomUUID());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));

        service.resolve(report.getId().toString(), new ResolveReportRequest(ReportAction.NONE, null), adminId);

        verifyNoInteractions(engagementOutbox);
    }

    @Test
    void resolve_takedownClosesTheReportBeforeRunningTheActionWithTheNoteAsReason() {
        UUID postId = UUID.randomUUID();
        ReportEntity report = openReport(ReportTargetType.POST, postId);
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));

        service.resolve(report.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "  spam jelas  "), adminId);

        assertEquals("spam jelas", report.getResolutionNote());
        InOrder order = inOrder(reportRepository, moderationService, auditLogService);
        order.verify(reportRepository).saveAndFlush(report);
        order.verify(moderationService).takedownPost(postId.toString(), new ModerationReasonRequest("spam jelas"), adminId);
        order.verify(auditLogService).record(eq(AdminAuditAction.REPORT_RESOLVE), eq(AuditTargetType.REPORT), any(), eq("spam jelas"), any());
    }

    @Test
    void resolve_eachActionGoesToTheRightService() {
        UUID id = UUID.randomUUID();

        ReportEntity comment = openReport(ReportTargetType.COMMENT, id);
        when(reportRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        service.resolve(comment.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "kata kasar"), adminId);
        verify(moderationService).takedownComment(id.toString(), new ModerationReasonRequest("kata kasar"), adminId);

        ReportEntity hardDelete = openReport(ReportTargetType.POST, id);
        when(reportRepository.findById(hardDelete.getId())).thenReturn(Optional.of(hardDelete));
        service.resolve(hardDelete.getId().toString(), new ResolveReportRequest(ReportAction.HARD_DELETE, "konten ilegal"), adminId);
        verify(moderationService).hardDeletePost(id.toString(), new ModerationReasonRequest("konten ilegal"), adminId);

        ReportEntity banUser = openReport(ReportTargetType.USER, id);
        when(reportRepository.findById(banUser.getId())).thenReturn(Optional.of(banUser));
        service.resolve(banUser.getId().toString(), new ResolveReportRequest(ReportAction.BAN, "akun spam"), adminId);
        verify(userManagementService).banUserForAdmin(id.toString(), new BanUserRequest("akun spam"), adminId);
    }

    @Test
    void resolve_banOnAPostOrCommentReportBansItsAuthor() {
        UserEntity author = user("author");
        PostEntity post = post(author);
        ReportEntity report = openReport(ReportTargetType.POST, post.getId());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        service.resolve(report.getId().toString(), new ResolveReportRequest(ReportAction.BAN, "pelanggar berulang"), adminId);
        verify(userManagementService).banUserForAdmin(author.getId().toString(), new BanUserRequest("pelanggar berulang"), adminId);

        CommentEntity comment = comment(author, post);
        ReportEntity commentReport = openReport(ReportTargetType.COMMENT, comment.getId());
        when(reportRepository.findById(commentReport.getId())).thenReturn(Optional.of(commentReport));
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        service.resolve(commentReport.getId().toString(), new ResolveReportRequest(ReportAction.BAN, "pelanggar berulang"), adminId);
        verify(userManagementService, org.mockito.Mockito.times(2)).banUserForAdmin(author.getId().toString(), new BanUserRequest("pelanggar berulang"), adminId);
    }

    @Test
    void resolve_rejectsActionsThatDoNotFitTheTargetAndMissingNotes() {
        UUID id = UUID.randomUUID();
        ReportEntity userReport = openReport(ReportTargetType.USER, id);
        ReportEntity commentReport = openReport(ReportTargetType.COMMENT, id);
        ReportEntity postReport = openReport(ReportTargetType.POST, id);
        when(reportRepository.findById(userReport.getId())).thenReturn(Optional.of(userReport));
        when(reportRepository.findById(commentReport.getId())).thenReturn(Optional.of(commentReport));
        when(reportRepository.findById(postReport.getId())).thenReturn(Optional.of(postReport));

        assertFails(GlobalMessage.REPORT_ACTION_NOT_APPLICABLE, HttpStatus.BAD_REQUEST, () -> service.resolve(
                userReport.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "alasan cukup"), adminId));
        assertFails(GlobalMessage.REPORT_ACTION_NOT_APPLICABLE, HttpStatus.BAD_REQUEST, () -> service.resolve(
                commentReport.getId().toString(), new ResolveReportRequest(ReportAction.HARD_DELETE, "alasan cukup"), adminId));
        assertFails(GlobalMessage.REPORT_NOTE_REQUIRED, HttpStatus.BAD_REQUEST, () -> service.resolve(
                postReport.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, null), adminId));
        assertFails(GlobalMessage.REPORT_NOTE_REQUIRED, HttpStatus.BAD_REQUEST, () -> service.resolve(
                postReport.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "abc"), adminId));

        assertEquals(ReportStatus.OPEN, postReport.getStatus());
        verify(reportRepository, never()).saveAndFlush(any());
        verifyNoInteractions(moderationService, userManagementService, auditLogService);
    }

    @Test
    void resolve_aClosedReportIsAConflictAndAnUnknownOneNotFound() {
        ReportEntity closed = openReport(ReportTargetType.POST, UUID.randomUUID());
        closed.setStatus(ReportStatus.DISMISSED);
        when(reportRepository.findById(closed.getId())).thenReturn(Optional.of(closed));
        assertFails(GlobalMessage.REPORT_ALREADY_CLOSED, HttpStatus.CONFLICT, () -> service.resolve(
                closed.getId().toString(), new ResolveReportRequest(ReportAction.NONE, null), adminId));

        UUID unknown = UUID.randomUUID();
        when(reportRepository.findById(unknown)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> service.resolve(
                unknown.toString(), new ResolveReportRequest(ReportAction.NONE, null), adminId));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.resolve(
                "not-a-uuid", new ResolveReportRequest(ReportAction.NONE, null), adminId));
    }

    // ---------------------------------------------------------------- dismissing

    @Test
    void dismiss_closesWithoutActionAndAudits() {
        ReportEntity report = openReport(ReportTargetType.COMMENT, UUID.randomUUID());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));

        service.dismiss(report.getId().toString(), new DismissReportRequest("tidak melanggar"), adminId);

        assertEquals(ReportStatus.DISMISSED, report.getStatus());
        assertNull(report.getResolutionAction());
        assertEquals("tidak melanggar", report.getResolutionNote());
        assertEquals(adminId, report.getResolvedBy());
        verifyNoInteractions(moderationService, userManagementService);
        verify(auditLogService).record(eq(AdminAuditAction.REPORT_DISMISS), eq(AuditTargetType.REPORT),
                eq(report.getId().toString()), eq("tidak melanggar"), any());
    }

    @Test
    void dismiss_aPostReportClosedIsOneOpenReportLessForKafka() {
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        ReportEntity report = openReport(ReportTargetType.POST, postId);
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findAuthorIdById(postId)).thenReturn(Optional.of(authorId));

        service.dismiss(report.getId().toString(), new DismissReportRequest("tidak melanggar"), adminId);

        verify(engagementOutbox).record(EngagementType.REPORT_CLOSED, postId, authorId, adminId);
    }

    @Test
    void dismiss_worksWithoutABodyButNotOnAClosedReport() {
        ReportEntity report = openReport(ReportTargetType.USER, UUID.randomUUID());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));

        service.dismiss(report.getId().toString(), null, adminId);
        assertEquals(ReportStatus.DISMISSED, report.getStatus());

        assertFails(GlobalMessage.REPORT_ALREADY_CLOSED, HttpStatus.CONFLICT,
                () -> service.dismiss(report.getId().toString(), null, adminId));
    }

    // -------------------------------------------------------------------- detail

    @Test
    void getReport_showsTheTargetAsItIsNowAndTheCounts() {
        UserEntity author = user("author");
        PostEntity post = post(author);
        post.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        ReportEntity report = openReport(ReportTargetType.POST, post.getId());
        UserEntity reporter = new UserEntity();
        reporter.setId(reporterId);
        reporter.setUsername("reporter");
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(userRepository.findById(reporterId)).thenReturn(Optional.of(reporter));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(reportRepository.countByTargetTypeAndTargetId(ReportTargetType.POST, post.getId())).thenReturn(3L);
        when(reportRepository.countByTargetTypeAndTargetIdAndStatus(ReportTargetType.POST, post.getId(), ReportStatus.OPEN)).thenReturn(2L);

        AdminReportDTO result = service.getReport(report.getId().toString());

        assertEquals("reporter", result.reporterUsername());
        assertTrue(result.target().exists());
        assertEquals("author", result.target().authorUsername());
        assertEquals("caption", result.target().text());
        assertEquals("TAKEN_DOWN", result.target().moderationStatus());
        assertEquals(new AdminReportDTO.Counts(3, 2), result.counts());
    }

    @Test
    void getReport_ofAHardDeletedTargetSaysItIsGone() {
        UUID postId = UUID.randomUUID();
        ReportEntity report = openReport(ReportTargetType.POST, postId);
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findById(postId)).thenReturn(Optional.empty());

        AdminReportDTO result = service.getReport(report.getId().toString());

        assertFalse(result.target().exists());
        assertNull(result.target().text());
    }

    // ------------------------------------------------------------------- filters

    @Test
    void search_rejectsInvalidFilters() {
        PageRequest page = PageRequest.of(0, 20);

        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.search(
                new AdminReportSearchRequest("PENDING", null, null, null, null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.search(
                new AdminReportSearchRequest(null, "SHOP", null, null, null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.search(
                new AdminReportSearchRequest(null, null, "RUDE", null, null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.search(
                new AdminReportSearchRequest(null, null, null, "not-a-uuid", null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.search(
                new AdminReportSearchRequest(null, null, null, null, null, LocalDate.of(2026, 11, 8), LocalDate.of(2026, 11, 7)), page));

        verifyNoInteractions(reportRepository);
    }

    @SuppressWarnings("unchecked")
    private Specification<ReportEntity> searchedSpecification(AdminReportSearchRequest request) {
        ReportEntity report = openReport(ReportTargetType.POST, UUID.randomUUID());
        UserEntity reporter = new UserEntity();
        reporter.setId(reporterId);
        reporter.setUsername("reporter");
        when(reportRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(report), PageRequest.of(2, 10), 21));
        when(userRepository.findAllById(Set.of(reporterId))).thenReturn(List.of(reporter));

        PaginatedResponse<AdminReportDTO> result = service.search(request, PageRequest.of(2, 10));

        assertEquals(1, result.getContent().size());
        assertEquals("reporter", result.getContent().get(0).reporterUsername());
        assertEquals(2, result.getPageNumber());
        assertEquals(10, result.getPageSize());
        assertEquals(21, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
        assertTrue(result.isLast());

        ArgumentCaptor<Specification<ReportEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(reportRepository).findAll(spec.capture(), any(Pageable.class));
        return spec.getValue();
    }

    @SuppressWarnings("unchecked")
    private Predicate[] predicatesBuiltBy(Specification<ReportEntity> specification, CriteriaBuilder cb) {
        Root<ReportEntity> root = mock(Root.class, RETURNS_MOCKS);
        specification.toPredicate(root, mock(CriteriaQuery.class), cb);
        ArgumentCaptor<Predicate[]> predicates = ArgumentCaptor.forClass(Predicate[].class);
        verify(cb).and(predicates.capture());
        return predicates.getValue();
    }

    @Test
    void search_withoutFiltersAddsNoCondition() {
        Specification<ReportEntity> specification = searchedSpecification(
                new AdminReportSearchRequest(null, null, null, " ", null, null, null));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(0, predicatesBuiltBy(specification, cb).length);
    }

    @Test
    void search_everyFilterBecomesOneCondition() {
        UUID targetId = UUID.randomUUID();
        Specification<ReportEntity> specification = searchedSpecification(new AdminReportSearchRequest(
                "open", "post", "spam", reporterId.toString(), targetId.toString(),
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(7, predicatesBuiltBy(specification, cb).length);
        verify(cb).equal(any(), eq(ReportStatus.OPEN));
        verify(cb).equal(any(), eq(ReportTargetType.POST));
        verify(cb).equal(any(), eq(ReportReason.SPAM));
        verify(cb).equal(any(), eq(reporterId));
        verify(cb).equal(any(), eq(targetId));
    }

    @Test
    void search_theDateRangeCoversWholeAdminDaysFromTheStartOfTheFirstToTheStartOfTheDayAfterTheLast() {
        Specification<ReportEntity> specification = searchedSpecification(new AdminReportSearchRequest(
                null, null, null, null, null, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(2, predicatesBuiltBy(specification, cb).length);
        // Jakarta is UTC+7, so the admin day starts at 17:00 UTC of the day before
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(Instant.parse("2026-10-31T17:00:00Z")));
        verify(cb).lessThan(any(Expression.class), eq(Instant.parse("2026-11-07T17:00:00Z")));
    }

    // ------------------------------------------------------- detail per target type

    @Test
    void getReport_aPostShowsItsMediaWithPresignedUrls() throws Exception {
        PostEntity post = post(user("author"));
        ReportEntity report = openReport(ReportTargetType.POST, post.getId());
        PostMediaEntity photo = PostMediaEntity.builder().id(UUID.randomUUID()).postId(post.getId())
                .mediaType(MediaType.IMAGE).mediaKey("photo.jpg").build();
        PostMediaEntity video = PostMediaEntity.builder().id(UUID.randomUUID()).postId(post.getId())
                .mediaType(MediaType.VIDEO).mediaKey("clip.mp4").thumbnailKey("clip.jpg").build();
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(post.getId())).thenReturn(List.of(photo, video));
        when(fileStorageService.getPresignUrl("photo.jpg")).thenReturn("https://s/photo");
        when(fileStorageService.getPresignUrl("clip.mp4")).thenReturn("https://s/clip");
        when(fileStorageService.getPresignUrl("clip.jpg")).thenReturn("https://s/clip-thumb");

        List<AdminPostDTO.Media> media = service.getReport(report.getId().toString()).target().media();

        assertEquals(2, media.size());
        assertEquals("https://s/photo", media.get(0).url());
        assertNull(media.get(0).thumbnailUrl());
        assertEquals(MediaType.VIDEO, media.get(1).type());
        assertEquals("https://s/clip-thumb", media.get(1).thumbnailUrl());
    }

    @Test
    void getReport_aFailingPresignLeavesThatUrlEmptyInsteadOfFailingTheWholeDetail() throws Exception {
        PostEntity post = post(user("author"));
        ReportEntity report = openReport(ReportTargetType.POST, post.getId());
        PostMediaEntity photo = PostMediaEntity.builder().id(UUID.randomUUID()).postId(post.getId())
                .mediaType(MediaType.IMAGE).mediaKey("photo.jpg").build();
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(post.getId())).thenReturn(List.of(photo));
        when(fileStorageService.getPresignUrl("photo.jpg")).thenThrow(new IllegalStateException("storage down"));

        AdminReportDTO result = service.getReport(report.getId().toString());

        assertTrue(result.target().exists());
        assertNull(result.target().media().get(0).url());
    }

    @Test
    void getReport_aDeletedPostShowsNoMedia() {
        PostEntity post = post(user("author"));
        post.setDeleted(true);
        ReportEntity report = openReport(ReportTargetType.POST, post.getId());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        AdminReportDTO result = service.getReport(report.getId().toString());

        assertTrue(result.target().deletedByOwner());
        assertTrue(result.target().media().isEmpty());
        verifyNoInteractions(postMediaRepository, fileStorageService);
    }

    @Test
    void getReport_aCommentShowsItsTextAndThePostItBelongsTo() {
        PostEntity post = post(user("author"));
        CommentEntity comment = comment(user("commenter"), post);
        ReportEntity report = openReport(ReportTargetType.COMMENT, comment.getId());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));

        AdminReportDTO.Target target = service.getReport(report.getId().toString()).target();

        assertTrue(target.exists());
        assertEquals("commenter", target.authorUsername());
        assertEquals("text", target.text());
        assertEquals(post.getId().toString(), target.postId());
        assertEquals("ACTIVE", target.moderationStatus());
    }

    @Test
    void getReport_aUserShowsTheAccountStatus() {
        UserEntity reported = user("reported");
        reported.setStatus(UserStatus.BANNED);
        ReportEntity report = openReport(ReportTargetType.USER, reported.getId());
        when(reportRepository.findById(report.getId())).thenReturn(Optional.of(report));
        when(userRepository.findById(reported.getId())).thenReturn(Optional.of(reported));
        when(userRepository.findById(reporterId)).thenReturn(Optional.empty());

        AdminReportDTO.Target target = service.getReport(report.getId().toString()).target();

        assertTrue(target.exists());
        assertEquals("reported", target.authorUsername());
        assertEquals("BANNED", target.userStatus());
        assertNull(target.text());
    }

    @Test
    void getReport_aCommentOrUserThatIsGoneIsReportedAsMissing() {
        ReportEntity commentReport = openReport(ReportTargetType.COMMENT, UUID.randomUUID());
        ReportEntity userReport = openReport(ReportTargetType.USER, UUID.randomUUID());
        when(reportRepository.findById(commentReport.getId())).thenReturn(Optional.of(commentReport));
        when(reportRepository.findById(userReport.getId())).thenReturn(Optional.of(userReport));
        when(commentRepository.findById(commentReport.getTargetId())).thenReturn(Optional.empty());
        when(userRepository.findById(userReport.getTargetId())).thenReturn(Optional.empty());
        when(userRepository.findById(reporterId)).thenReturn(Optional.empty());

        assertFalse(service.getReport(commentReport.getId().toString()).target().exists());
        assertFalse(service.getReport(userReport.getId().toString()).target().exists());
    }

    // ------------------------------------------------------------ remaining branches

    @Test
    void resolve_aNoteMustBeBetweenFiveAndFiveHundredCharacters() {
        ReportEntity tooShort = openReport(ReportTargetType.POST, UUID.randomUUID());
        ReportEntity tooLong = openReport(ReportTargetType.POST, UUID.randomUUID());
        when(reportRepository.findById(tooShort.getId())).thenReturn(Optional.of(tooShort));
        when(reportRepository.findById(tooLong.getId())).thenReturn(Optional.of(tooLong));

        assertFails(GlobalMessage.REPORT_NOTE_REQUIRED, HttpStatus.BAD_REQUEST, () -> service.resolve(
                tooShort.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "four"), adminId));
        assertFails(GlobalMessage.REPORT_NOTE_REQUIRED, HttpStatus.BAD_REQUEST, () -> service.resolve(
                tooLong.getId().toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "x".repeat(501)), adminId));

        verifyNoInteractions(moderationService);
        verify(reportRepository, never()).saveAndFlush(any());
    }
}
