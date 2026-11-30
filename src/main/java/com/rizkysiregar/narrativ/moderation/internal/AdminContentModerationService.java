package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.engagement.internal.LikeRepository;
import com.rizkysiregar.narrativ.post.HardDeletedPost;
import com.rizkysiregar.narrativ.post.PostAdminCriteria;
import com.rizkysiregar.narrativ.post.PostCommands;
import com.rizkysiregar.narrativ.post.PostQueries;
import com.rizkysiregar.narrativ.common.util.AdminDates;
import com.rizkysiregar.narrativ.common.util.LikePatterns;
import com.rizkysiregar.narrativ.common.util.Operation;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Admin moderation of posts and comments.
 * <p>
 * A takedown only hides the content (status + reason, media is kept) and can be undone. The one irreversible
 * action is {@link #hardDeletePost}; the owner's own delete (is_deleted) is a different thing and stays with the owner.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AdminContentModerationService {

    private static final int AUDIT_CAPTION_MAX = 500;

    private final PostQueries postQueries;
    private final PostCommands postCommands;
    private final CommentRepository commentRepository;
    private final LikeRepository likeRepository;
    private final AuditLogService auditLogService;
    private final FileStorageService fileStorageService;
    private final ContentModerationNotifier notifier;
    private final ReportClosingService reportClosingService;

    // ------------------------------------------------------------------ posts

    @Transactional(readOnly = true)
    public PaginatedResponse<AdminPostDTO> searchPosts(AdminPostSearchRequest request, Pageable pageable) {
        UUID authorId = parseOptionalUuid(request.authorId());
        MediaType mediaType = parseEnum(MediaType.class, request.mediaType());
        ModerationStatus moderationStatus = parseEnum(ModerationStatus.class, request.moderationStatus());
        requireValidRange(request.createdFrom(), request.createdTo());
        LocalDateTime createdFrom = AdminDates.startInclusive(request.createdFrom());
        LocalDateTime createdBefore = AdminDates.endExclusive(request.createdTo());
        String keyword = request.keyword() == null || request.keyword().isBlank() ? null : request.keyword();

        Page<PostEntity> page = postQueries.searchForAdmin(new PostAdminCriteria(authorId, mediaType,
                request.hasMedia(), moderationStatus, request.deleted(), keyword, createdFrom, createdBefore), pageable);

        Map<UUID, List<AdminPostDTO.Media>> media = mediaOf(page.getContent());
        return toPage(page, post -> toDto(post, media.getOrDefault(post.getId(), List.of()), null));
    }

    @Transactional(readOnly = true)
    public AdminPostDTO getPost(String postId) {
        PostEntity post = findPost(parseUuid(postId));
        AdminPostDTO.Stats stats = new AdminPostDTO.Stats(
                likeRepository.countByPostId(post.getId()),
                commentRepository.countByPostId(post.getId()));
        return toDto(post, mediaOf(List.of(post)).getOrDefault(post.getId(), List.of()), stats);
    }

    @Transactional
    public AdminPostDTO takedownPost(String postId, ModerationReasonRequest request, UUID adminId) {
        UUID id = parseUuid(postId);
        String reason = request.reason().trim();
        PostEntity saved = postCommands.takeDown(id, adminId, reason);

        reportClosingService.closeOpenReports(ReportTargetType.POST, saved.getId(), adminId, ReportAction.TAKEDOWN);
        auditLogService.record(AdminAuditAction.POST_TAKEDOWN, AuditTargetType.POST, saved.getId().toString(),
                reason, AuditLogService.metadata("authorId", saved.getUser().getId().toString()));
        notifier.postTakenDown(saved.getUser().getId(), reason);

        return toDto(saved, mediaOf(List.of(saved)).getOrDefault(saved.getId(), List.of()), null);
    }

    @Transactional
    public AdminPostDTO restorePost(String postId) {
        PostEntity saved = postCommands.restore(parseUuid(postId));

        auditLogService.record(AdminAuditAction.POST_RESTORE, AuditTargetType.POST, saved.getId().toString(),
                null, AuditLogService.metadata("authorId", saved.getUser().getId().toString()));

        return toDto(saved, mediaOf(List.of(saved)).getOrDefault(saved.getId(), List.of()), null);
    }

    /**
     * Permanently removes a post of any state: its likes, its comments, the row and the media in object storage.
     * What was removed is kept in the audit log, including the storage keys so a file that could not be deleted
     * can be cleaned up by hand.
     */
    @Transactional
    public Operation hardDeletePost(String postId, ModerationReasonRequest request, UUID adminId) {
        UUID id = parseUuid(postId);
        findPost(id); // 404 before anything is closed or removed
        String reason = request.reason().trim();

        // close the reports first: the comments they may point at are about to disappear with the post
        int reportsClosed = reportClosingService.closeOpenReports(ReportTargetType.POST, id, adminId, ReportAction.HARD_DELETE)
                + reportClosingService.closeOpenReportsOfCommentsOnPost(id, adminId, ReportAction.HARD_DELETE);

        int likesRemoved = likeRepository.deleteAllByPostId(id);
        int commentsRemoved = commentRepository.deleteAllByPostId(id);
        // removes the media rows and the post, and the files in object storage once this transaction committed
        HardDeletedPost deleted = postCommands.hardDelete(id);
        PostEntity post = deleted.post();
        List<PostMediaEntity> media = deleted.media();
        List<String> mediaKeys = media.stream().map(PostMediaEntity::getMediaKey).toList();
        List<String> thumbnailKeys = media.stream().map(PostMediaEntity::getThumbnailKey).filter(Objects::nonNull).toList();
        String caption = post.getCaption() != null && post.getCaption().length() > AUDIT_CAPTION_MAX
                ? post.getCaption().substring(0, AUDIT_CAPTION_MAX) : post.getCaption();

        auditLogService.record(AdminAuditAction.POST_HARD_DELETE, AuditTargetType.POST, post.getId().toString(),
                reason, AuditLogService.metadata(
                        "authorId", post.getUser().getId().toString(),
                        "authorUsername", post.getUser().getUsername(),
                        "caption", caption,
                        "mediaTypes", media.stream().map(m -> m.getMediaType().name()).toList(),
                        "mediaKeys", mediaKeys,
                        "thumbnailKeys", thumbnailKeys,
                        "createdAt", post.getCreatedAt() == null ? null : post.getCreatedAt().toString(),
                        "deletedByOwner", post.isDeleted(),
                        "moderationStatus", post.getModerationStatus().name(),
                        "moderationReason", post.getModerationReason(),
                        "likesRemoved", likesRemoved,
                        "commentsRemoved", commentsRemoved,
                        "reportsClosed", reportsClosed));

        return Operation.DELETED;
    }

    // --------------------------------------------------------------- comments

    @Transactional(readOnly = true)
    public PaginatedResponse<AdminCommentDTO> searchComments(AdminCommentSearchRequest request, Pageable pageable) {
        UUID postId = parseOptionalUuid(request.postId());
        UUID authorId = parseOptionalUuid(request.authorId());
        ModerationStatus moderationStatus = parseEnum(ModerationStatus.class, request.moderationStatus());
        String keyword = request.keyword() == null || request.keyword().isBlank() ? null : request.keyword();

        Page<CommentEntity> page = commentRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (postId != null) {
                predicates.add(cb.equal(root.get("post").get("id"), postId));
            }
            if (authorId != null) {
                predicates.add(cb.equal(root.get("user").get("id"), authorId));
            }
            if (moderationStatus != null) {
                predicates.add(cb.equal(root.get("moderationStatus"), moderationStatus));
            }
            if (keyword != null) {
                predicates.add(cb.like(cb.lower(root.get("content")), LikePatterns.contains(keyword), LikePatterns.ESCAPE));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);

        return toPage(page, AdminCommentDTO::from);
    }

    @Transactional
    public AdminCommentDTO takedownComment(String commentId, ModerationReasonRequest request, UUID adminId) {
        CommentEntity comment = findComment(parseUuid(commentId));
        if (comment.getModerationStatus() == ModerationStatus.TAKEN_DOWN) {
            throw new BusinessException(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT);
        }

        String reason = request.reason().trim();
        comment.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        comment.setModeratedAt(Instant.now());
        comment.setModeratedBy(adminId);
        comment.setModerationReason(reason);
        CommentEntity saved = commentRepository.save(comment);

        reportClosingService.closeOpenReports(ReportTargetType.COMMENT, saved.getId(), adminId, ReportAction.TAKEDOWN);
        auditLogService.record(AdminAuditAction.COMMENT_TAKEDOWN, AuditTargetType.COMMENT, saved.getId().toString(),
                reason, AuditLogService.metadata(
                        "authorId", saved.getUser().getId().toString(),
                        "postId", saved.getPost().getId().toString()));
        notifier.commentTakenDown(saved.getUser().getId(), reason);

        return AdminCommentDTO.from(saved);
    }

    @Transactional
    public AdminCommentDTO restoreComment(String commentId) {
        CommentEntity comment = findComment(parseUuid(commentId));
        if (comment.getModerationStatus() != ModerationStatus.TAKEN_DOWN) {
            throw new BusinessException(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT);
        }

        clearModeration(comment);
        CommentEntity saved = commentRepository.save(comment);

        auditLogService.record(AdminAuditAction.COMMENT_RESTORE, AuditTargetType.COMMENT, saved.getId().toString(),
                null, AuditLogService.metadata(
                        "authorId", saved.getUser().getId().toString(),
                        "postId", saved.getPost().getId().toString()));

        return AdminCommentDTO.from(saved);
    }

    // ---------------------------------------------------------------- helpers

    private void clearModeration(CommentEntity comment) {
        comment.setModerationStatus(ModerationStatus.ACTIVE);
        comment.setModeratedAt(null);
        comment.setModeratedBy(null);
        comment.setModerationReason(null);
    }

    private PostEntity findPost(UUID id) {
        return postQueries.findById(id)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private CommentEntity findComment(UUID id) {
        return commentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    // media of a post the owner deleted is already gone, and a failed presign must not break the whole list
    private AdminPostDTO toDto(PostEntity post, List<AdminPostDTO.Media> media, AdminPostDTO.Stats stats) {
        return AdminPostDTO.from(post, post.isDeleted() ? List.of() : media, stats);
    }

    /** Media of the given posts in display order, presigned, loaded with one query. */
    private Map<UUID, List<AdminPostDTO.Media>> mediaOf(List<PostEntity> posts) {
        if (posts.isEmpty()) {
            return Map.of();
        }
        return postQueries
                .findMediaOfPosts(posts.stream().map(PostEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(PostMediaEntity::getPostId,
                        Collectors.mapping(m -> new AdminPostDTO.Media(m.getId().toString(), m.getMediaType(),
                                presign(m.getMediaKey()),
                                m.getThumbnailKey() == null ? null : presign(m.getThumbnailKey())),
                                Collectors.toList())));
    }

    private String presign(String objectKey) {
        try {
            return fileStorageService.getPresignUrl(objectKey);
        } catch (Exception e) {
            log.warn("ADMIN.POST.PRESIGN.SKIPPED objectKey={} reason={}", objectKey, e.getMessage());
            return null;
        }
    }

    private <E, D> PaginatedResponse<D> toPage(Page<E> page, java.util.function.Function<E, D> mapper) {
        return new PaginatedResponse<>(
                page.getContent().stream().map(mapper).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isLast());
    }

    private void requireValidRange(java.time.LocalDate from, java.time.LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
    }

    private UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
    }

    private UUID parseOptionalUuid(String value) {
        return value == null || value.isBlank() ? null : parseUuid(value);
    }

    private <E extends Enum<E>> E parseEnum(Class<E> type, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
    }
}
