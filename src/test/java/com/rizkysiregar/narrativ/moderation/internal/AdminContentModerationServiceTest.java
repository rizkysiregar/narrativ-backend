package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.moderation.internal.AdminCommentDTO;
import com.rizkysiregar.narrativ.moderation.internal.AdminPostDTO;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.moderation.internal.ReportAction;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.moderation.internal.AdminCommentSearchRequest;
import com.rizkysiregar.narrativ.moderation.internal.AdminPostSearchRequest;
import com.rizkysiregar.narrativ.moderation.internal.ModerationReasonRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.engagement.internal.LikeRepository;
import com.rizkysiregar.narrativ.post.internal.PostCrudRepository;
import com.rizkysiregar.narrativ.post.internal.PostMediaRepository;
import com.rizkysiregar.narrativ.common.util.AdminDates;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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
class AdminContentModerationServiceTest {

    @Mock
    private PostCrudRepository postRepository;
    @Mock
    private PostMediaRepository postMediaRepository;
    @Mock
    private CommentRepository commentRepository;
    @Mock
    private LikeRepository likeRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private ContentModerationNotifier notifier;
    @Mock
    private ReportClosingService reportClosingService;

    @InjectMocks
    private AdminContentModerationService service;

    private final UUID adminId = UUID.randomUUID();
    private final ModerationReasonRequest reason = new ModerationReasonRequest("  melanggar aturan  ");

    private UserEntity author() {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        return author;
    }

    private PostEntity post(UserEntity author) {
        return PostEntity.builder().id(UUID.randomUUID()).user(author).caption("a caption")
                .createdAt(LocalDateTime.of(2026, 11, 7, 10, 0)).build();
    }

    private PostMediaEntity media(PostEntity post, int position, String key, MediaType type, String thumbnailKey) {
        return PostMediaEntity.builder().id(UUID.randomUUID()).postId(post.getId()).position(position)
                .mediaKey(key).mediaType(type).thumbnailKey(thumbnailKey).createdAt(LocalDateTime.now()).build();
    }

    private CommentEntity comment(UserEntity author, PostEntity post) {
        return CommentEntity.builder().id(UUID.randomUUID()).user(author).post(post).content("rude").build();
    }

    private void assertFails(GlobalMessage expected, HttpStatus status, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(expected.getMessage(), exception.getMessage());
        assertEquals(status, exception.getHttpStatus());
    }

    // --------------------------------------------------------- post takedown

    @Test
    void takedownPost_hidesItKeepsTheMediaAuditsAndNotifiesTheOwner() {
        PostEntity post = post(author());
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postRepository.save(any(PostEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AdminPostDTO result = service.takedownPost(post.getId().toString(), reason, adminId);

        assertEquals(ModerationStatus.TAKEN_DOWN, post.getModerationStatus());
        assertEquals("melanggar aturan", post.getModerationReason());
        assertEquals(adminId, post.getModeratedBy());
        assertNotNull(post.getModeratedAt());
        assertEquals(ModerationStatus.TAKEN_DOWN, result.moderationStatus());
        assertEquals("melanggar aturan", result.moderationReason());
        verify(fileStorageService, never()).deleteObject(any());
        verify(auditLogService).record(eq(AdminAuditAction.POST_TAKEDOWN), eq(AuditTargetType.POST),
                eq(post.getId().toString()), eq("melanggar aturan"), any());
        verify(notifier).postTakenDown(post.getUser().getId(), "melanggar aturan");
        verify(reportClosingService).closeOpenReports(ReportTargetType.POST, post.getId(), adminId, ReportAction.TAKEDOWN);
    }

    @Test
    void takedownPost_rejectsDeletedAlreadyTakenDownUnknownAndInvalidId() {
        PostEntity deleted = post(author());
        deleted.setDeleted(true);
        when(postRepository.findById(deleted.getId())).thenReturn(Optional.of(deleted));
        assertFails(GlobalMessage.POST_ALREADY_DELETED, HttpStatus.CONFLICT,
                () -> service.takedownPost(deleted.getId().toString(), reason, adminId));

        PostEntity taken = post(author());
        taken.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        when(postRepository.findById(taken.getId())).thenReturn(Optional.of(taken));
        assertFails(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT,
                () -> service.takedownPost(taken.getId().toString(), reason, adminId));

        UUID unknown = UUID.randomUUID();
        when(postRepository.findById(unknown)).thenReturn(Optional.empty());
        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND,
                () -> service.takedownPost(unknown.toString(), reason, adminId));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST,
                () -> service.takedownPost("not-a-uuid", reason, adminId));

        verify(postRepository, never()).save(any());
        verifyNoInteractions(auditLogService, notifier);
    }

    @Test
    void restorePost_clearsTheModerationAndAudits() {
        PostEntity post = post(author());
        post.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        post.setModerationReason("melanggar");
        post.setModeratedBy(adminId);
        post.setModeratedAt(Instant.now());
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postRepository.save(any(PostEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AdminPostDTO result = service.restorePost(post.getId().toString());

        assertEquals(ModerationStatus.ACTIVE, post.getModerationStatus());
        assertNull(post.getModerationReason());
        assertNull(post.getModeratedBy());
        assertNull(post.getModeratedAt());
        assertEquals(ModerationStatus.ACTIVE, result.moderationStatus());
        verify(auditLogService).record(eq(AdminAuditAction.POST_RESTORE), eq(AuditTargetType.POST),
                eq(post.getId().toString()), isNull(), any());
    }

    @Test
    void restorePost_rejectsNotTakenDownAndTheOnesTheOwnerDeletedMeanwhile() {
        PostEntity active = post(author());
        when(postRepository.findById(active.getId())).thenReturn(Optional.of(active));
        assertFails(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT,
                () -> service.restorePost(active.getId().toString()));

        PostEntity deletedAfterTakedown = post(author());
        deletedAfterTakedown.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        deletedAfterTakedown.setDeleted(true);
        when(postRepository.findById(deletedAfterTakedown.getId())).thenReturn(Optional.of(deletedAfterTakedown));
        assertFails(GlobalMessage.POST_ALREADY_DELETED, HttpStatus.CONFLICT,
                () -> service.restorePost(deletedAfterTakedown.getId().toString()));

        verify(postRepository, never()).save(any());
        verifyNoInteractions(auditLogService);
    }

    // ------------------------------------------------------- post hard delete

    @Test
    @SuppressWarnings("unchecked")
    void hardDeletePost_removesLikesCommentsAndRowThenAuditsASnapshotThenDeletesTheMedia() {
        PostEntity post = post(author());
        post.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        post.setModerationReason("melanggar");
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(post.getId())).thenReturn(List.of(
                media(post, 0, "media.jpg", MediaType.IMAGE, null),
                media(post, 1, "clip.mp4", MediaType.VIDEO, "thumb.jpg")));
        when(likeRepository.deleteAllByPostId(post.getId())).thenReturn(3);
        when(commentRepository.deleteAllByPostId(post.getId())).thenReturn(2);
        when(reportClosingService.closeOpenReports(ReportTargetType.POST, post.getId(), adminId, ReportAction.HARD_DELETE)).thenReturn(2);
        when(reportClosingService.closeOpenReportsOfCommentsOnPost(post.getId(), adminId, ReportAction.HARD_DELETE)).thenReturn(1);

        Operation result = service.hardDeletePost(post.getId().toString(), reason, adminId);

        assertEquals(Operation.DELETED, result);
        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        InOrder order = inOrder(reportClosingService, likeRepository, commentRepository, postMediaRepository, postRepository, auditLogService, fileStorageService);
        // the reports are closed before the comments they may point at are deleted
        order.verify(reportClosingService).closeOpenReportsOfCommentsOnPost(post.getId(), adminId, ReportAction.HARD_DELETE);
        order.verify(likeRepository).deleteAllByPostId(post.getId());
        order.verify(commentRepository).deleteAllByPostId(post.getId());
        // the media rows reference the post, so they go before it
        order.verify(postMediaRepository).deleteAllByPostId(post.getId());
        order.verify(postRepository).delete(post);
        order.verify(auditLogService).record(eq(AdminAuditAction.POST_HARD_DELETE), eq(AuditTargetType.POST),
                eq(post.getId().toString()), eq("melanggar aturan"), metadata.capture());
        order.verify(fileStorageService).deleteObject("media.jpg");
        order.verify(fileStorageService).deleteObject("clip.mp4");
        order.verify(fileStorageService).deleteObject("thumb.jpg");

        Map<String, Object> snapshot = metadata.getValue();
        assertEquals("author", snapshot.get("authorUsername"));
        assertEquals("a caption", snapshot.get("caption"));
        assertEquals(List.of("media.jpg", "clip.mp4"), snapshot.get("mediaKeys"));
        assertEquals(List.of("thumb.jpg"), snapshot.get("thumbnailKeys"));
        assertEquals(List.of("IMAGE", "VIDEO"), snapshot.get("mediaTypes"));
        assertEquals(3, snapshot.get("likesRemoved"));
        assertEquals(2, snapshot.get("commentsRemoved"));
        assertEquals(3, snapshot.get("reportsClosed"));
        assertEquals("TAKEN_DOWN", snapshot.get("moderationStatus"));
        assertEquals(false, snapshot.get("deletedByOwner"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void hardDeletePost_worksOnAPostTheOwnerAlreadyDeletedAndSkipsAMissingThumbnail() {
        PostEntity post = post(author());
        post.setDeleted(true);
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(post.getId()))
                .thenReturn(List.of(media(post, 0, "media.jpg", MediaType.IMAGE, null)));

        service.hardDeletePost(post.getId().toString(), reason, adminId);

        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq(AdminAuditAction.POST_HARD_DELETE), eq(AuditTargetType.POST),
                any(), any(), metadata.capture());
        assertEquals(true, metadata.getValue().get("deletedByOwner"));
        verify(fileStorageService).deleteObject("media.jpg");
        verify(fileStorageService, never()).deleteObject("thumb.jpg");
    }

    @Test
    void hardDeletePost_unknownPostChangesNothing() {
        UUID unknown = UUID.randomUUID();
        when(postRepository.findById(unknown)).thenReturn(Optional.empty());

        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> service.hardDeletePost(unknown.toString(), reason, adminId));

        verifyNoInteractions(likeRepository, auditLogService, fileStorageService);
        verify(commentRepository, never()).deleteAllByPostId(any());
    }

    // ----------------------------------------------------------- admin detail

    @Test
    void getPost_includesRawCountsAndNoMediaUrlsForAPostTheOwnerDeleted() throws Exception {
        PostEntity post = post(author());
        post.setDeleted(true);
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(likeRepository.countByPostId(post.getId())).thenReturn(4L);
        when(commentRepository.countByPostId(post.getId())).thenReturn(6L);

        AdminPostDTO result = service.getPost(post.getId().toString());

        assertEquals(new AdminPostDTO.Stats(4, 6), result.stats());
        assertTrue(result.media().isEmpty());
        verify(fileStorageService, never()).getPresignUrl(any());
    }

    @Test
    void getPost_aFailedPresignDoesNotBreakTheDetail() throws Exception {
        PostEntity post = post(author());
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post, 0, "media.jpg", MediaType.IMAGE, null)));
        when(fileStorageService.getPresignUrl(any())).thenThrow(new RuntimeException("storage down"));

        AdminPostDTO result = service.getPost(post.getId().toString());

        assertNull(result.media().get(0).url());
        assertEquals("a caption", result.caption());
    }

    @Test
    void getPost_returnsEveryMediaInOrderWithPresignedUrls() throws Exception {
        PostEntity post = post(author());
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any())).thenReturn(List.of(
                media(post, 0, "a.jpg", MediaType.IMAGE, null),
                media(post, 1, "b.mp4", MediaType.VIDEO, "b_thumb.jpg")));
        when(fileStorageService.getPresignUrl(anyString())).thenAnswer(inv -> "signed-" + inv.getArgument(0));

        AdminPostDTO result = service.getPost(post.getId().toString());

        assertEquals(2, result.media().size());
        assertEquals("signed-a.jpg", result.media().get(0).url());
        assertNull(result.media().get(0).thumbnailUrl());
        assertEquals(MediaType.VIDEO, result.media().get(1).type());
        assertEquals("signed-b_thumb.jpg", result.media().get(1).thumbnailUrl());
    }

    @Test
    void getPost_captionOnlyPostHasNoMedia() {
        PostEntity post = post(author());
        when(postRepository.findById(post.getId())).thenReturn(Optional.of(post));

        assertTrue(service.getPost(post.getId().toString()).media().isEmpty());
    }

    // ------------------------------------------------------------- comments

    @Test
    void takedownComment_hidesItAuditsAndNotifiesTheAuthor() {
        UserEntity author = author();
        CommentEntity comment = comment(author, post(author));
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        when(commentRepository.save(any(CommentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AdminCommentDTO result = service.takedownComment(comment.getId().toString(), reason, adminId);

        assertEquals(ModerationStatus.TAKEN_DOWN, comment.getModerationStatus());
        assertEquals("melanggar aturan", comment.getModerationReason());
        assertEquals(adminId, comment.getModeratedBy());
        assertEquals("rude", result.content());
        verify(auditLogService).record(eq(AdminAuditAction.COMMENT_TAKEDOWN), eq(AuditTargetType.COMMENT),
                eq(comment.getId().toString()), eq("melanggar aturan"), any());
        verify(notifier).commentTakenDown(author.getId(), "melanggar aturan");
        verify(reportClosingService).closeOpenReports(ReportTargetType.COMMENT, comment.getId(), adminId, ReportAction.TAKEDOWN);
    }

    @Test
    void takedownAndRestoreComment_rejectTheWrongState() {
        UserEntity author = author();
        CommentEntity taken = comment(author, post(author));
        taken.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        when(commentRepository.findById(taken.getId())).thenReturn(Optional.of(taken));
        assertFails(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT,
                () -> service.takedownComment(taken.getId().toString(), reason, adminId));

        CommentEntity active = comment(author, post(author));
        when(commentRepository.findById(active.getId())).thenReturn(Optional.of(active));
        assertFails(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT,
                () -> service.restoreComment(active.getId().toString()));

        verify(commentRepository, never()).save(any());
        verifyNoInteractions(auditLogService, notifier);
    }

    @Test
    void restoreComment_clearsTheModerationAndAudits() {
        UserEntity author = author();
        CommentEntity comment = comment(author, post(author));
        comment.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        comment.setModerationReason("kasar");
        comment.setModeratedBy(adminId);
        when(commentRepository.findById(comment.getId())).thenReturn(Optional.of(comment));
        when(commentRepository.save(any(CommentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.restoreComment(comment.getId().toString());

        assertEquals(ModerationStatus.ACTIVE, comment.getModerationStatus());
        assertNull(comment.getModerationReason());
        assertNull(comment.getModeratedBy());
        verify(auditLogService).record(eq(AdminAuditAction.COMMENT_RESTORE), eq(AuditTargetType.COMMENT),
                eq(comment.getId().toString()), isNull(), any());
    }

    // --------------------------------------------------------------- filters

    @Test
    void search_rejectsInvalidFilters() {
        PageRequest page = PageRequest.of(0, 20);

        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.searchPosts(
                new AdminPostSearchRequest("not-a-uuid", null, null, null, null, null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.searchPosts(
                new AdminPostSearchRequest(null, "AUDIO", null, null, null, null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.searchPosts(
                new AdminPostSearchRequest(null, null, null, "HIDDEN", null, null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.searchPosts(
                new AdminPostSearchRequest(null, null, null, null, null, null, LocalDate.of(2026, 11, 8), LocalDate.of(2026, 11, 7)), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.searchComments(
                new AdminCommentSearchRequest("not-a-uuid", null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> service.searchComments(
                new AdminCommentSearchRequest(null, null, "HIDDEN", null), page));

        verifyNoInteractions(postRepository, commentRepository);
    }

    // ------------------------------------------------------------ searching posts

    private <T> Predicate[] predicatesBuiltBy(Specification<T> specification, CriteriaBuilder cb) {
        @SuppressWarnings("unchecked")
        Root<T> root = mock(Root.class, RETURNS_MOCKS);
        specification.toPredicate(root, mock(CriteriaQuery.class, RETURNS_MOCKS), cb);
        ArgumentCaptor<Predicate[]> predicates = ArgumentCaptor.forClass(Predicate[].class);
        verify(cb).and(predicates.capture());
        return predicates.getValue();
    }

    @SuppressWarnings("unchecked")
    private Specification<PostEntity> searchedPostSpecification(AdminPostSearchRequest request) {
        when(postRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.<PostEntity>of(), PageRequest.of(0, 10), 0));
        service.searchPosts(request, PageRequest.of(0, 10));
        ArgumentCaptor<Specification<PostEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(postRepository).findAll(spec.capture(), any(Pageable.class));
        return spec.getValue();
    }

    @Test
    void searchPosts_listsEachPostWithItsOwnMediaAndThePageInfo() throws Exception {
        PostEntity withMedia = post(author());
        PostEntity captionOnly = post(author());
        PostMediaEntity photo = media(withMedia, 0, "photo.jpg", MediaType.IMAGE, null);
        when(postRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(withMedia, captionOnly), PageRequest.of(1, 2), 5));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(List.of(withMedia.getId(), captionOnly.getId())))
                .thenReturn(List.of(photo));
        when(fileStorageService.getPresignUrl("photo.jpg")).thenReturn("https://s/photo");

        PaginatedResponse<AdminPostDTO> result = service.searchPosts(
                new AdminPostSearchRequest(null, null, null, null, null, null, null, null), PageRequest.of(1, 2));

        assertEquals(2, result.getContent().size());
        assertEquals(1, result.getContent().get(0).media().size());
        assertEquals("https://s/photo", result.getContent().get(0).media().get(0).url());
        assertTrue(result.getContent().get(1).media().isEmpty());
        assertEquals(1, result.getPageNumber());
        assertEquals(2, result.getPageSize());
        assertEquals(5, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
        assertFalse(result.isLast());
    }

    @Test
    void searchPosts_anEmptyPageDoesNotAskForMedia() {
        when(postRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.<PostEntity>of(), PageRequest.of(0, 10), 0));

        PaginatedResponse<AdminPostDTO> result = service.searchPosts(
                new AdminPostSearchRequest(null, null, null, null, null, null, null, null), PageRequest.of(0, 10));

        assertTrue(result.getContent().isEmpty());
        verifyNoInteractions(postMediaRepository);
    }

    @Test
    void searchPosts_withoutFiltersAddsNoConditionAndABlankKeywordIsIgnored() {
        Specification<PostEntity> specification = searchedPostSpecification(
                new AdminPostSearchRequest(" ", null, null, " ", null, "  ", null, null));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(0, predicatesBuiltBy(specification, cb).length);
    }

    @Test
    void searchPosts_everyFilterBecomesOneCondition() {
        UUID authorId = UUID.randomUUID();
        Specification<PostEntity> specification = searchedPostSpecification(new AdminPostSearchRequest(
                authorId.toString(), "video", true, "taken_down", false, "50%_off",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        // author, media type, has media, moderation status, deleted, keyword, from, to
        assertEquals(8, predicatesBuiltBy(specification, cb).length);
        verify(cb).equal(any(), eq(authorId));
        verify(cb).equal(any(), eq(MediaType.VIDEO));
        verify(cb).equal(any(), eq(ModerationStatus.TAKEN_DOWN));
        verify(cb).isFalse(any());
        verify(cb, never()).not(any());
        // the range is whole admin days: from the start of the first, up to (excluding) the start of the day after the last
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(AdminDates.startInclusive(LocalDate.of(2026, 11, 1))));
        verify(cb).lessThan(any(Expression.class), eq(AdminDates.endExclusive(LocalDate.of(2026, 11, 7))));
        // the keyword reaches the LIKE with its wildcards escaped, never as a pattern of its own
        verify(cb).like(any(Expression.class), eq("%50\\%\\_off%"), eq('\\'));
    }

    @Test
    void searchPosts_postsWithoutMediaAndDeletedOnesUseTheOppositeConditions() {
        Specification<PostEntity> specification = searchedPostSpecification(new AdminPostSearchRequest(
                null, null, false, null, true, null, null, null));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(2, predicatesBuiltBy(specification, cb).length);
        verify(cb).not(any());
        verify(cb).isTrue(any());
        verify(cb, never()).isFalse(any());
    }

    // --------------------------------------------------------- searching comments

    @SuppressWarnings("unchecked")
    private Specification<CommentEntity> searchedCommentSpecification(AdminCommentSearchRequest request) {
        when(commentRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.<CommentEntity>of(), PageRequest.of(0, 10), 0));
        service.searchComments(request, PageRequest.of(0, 10));
        ArgumentCaptor<Specification<CommentEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(commentRepository).findAll(spec.capture(), any(Pageable.class));
        return spec.getValue();
    }

    @Test
    void searchComments_listsTheCommentsOfThePage() {
        CommentEntity rude = comment(author(), post(author()));
        when(commentRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(rude), PageRequest.of(0, 10), 1));

        PaginatedResponse<AdminCommentDTO> result = service.searchComments(
                new AdminCommentSearchRequest(null, null, null, null), PageRequest.of(0, 10));

        assertEquals(1, result.getContent().size());
        assertEquals(rude.getId().toString(), result.getContent().get(0).id());
        assertEquals("rude", result.getContent().get(0).content());
        assertEquals(1, result.getTotalElements());
        assertTrue(result.isLast());
    }

    @Test
    void searchComments_everyFilterBecomesOneCondition() {
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        Specification<CommentEntity> specification = searchedCommentSpecification(new AdminCommentSearchRequest(
                postId.toString(), authorId.toString(), "taken_down", "rude"));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(4, predicatesBuiltBy(specification, cb).length);
        verify(cb).equal(any(), eq(postId));
        verify(cb).equal(any(), eq(authorId));
        verify(cb).equal(any(), eq(ModerationStatus.TAKEN_DOWN));
        verify(cb).like(any(Expression.class), eq("%rude%"), eq('\\'));
    }

    @Test
    void searchComments_withoutFiltersAddsNoCondition() {
        Specification<CommentEntity> specification = searchedCommentSpecification(
                new AdminCommentSearchRequest(null, " ", null, " "));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(0, predicatesBuiltBy(specification, cb).length);
    }
}
