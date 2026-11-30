package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.notification.internal.ActivityEvent;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutbox;
import com.rizkysiregar.narrativ.notification.internal.ActivityEventPublisher;
import com.rizkysiregar.narrativ.notification.internal.NotificationType;
import com.rizkysiregar.narrativ.engagement.internal.CommentResponse;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.engagement.events.CommentRepliedEvent;
import com.rizkysiregar.narrativ.engagement.internal.CommentEventPublisher;
import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.social.internal.UserBlockRepository;
import com.rizkysiregar.narrativ.post.internal.PostCrudRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.engagement.internal.CommentService;
import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.util.AfterCommit;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.common.util.Paging;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    private final CommentRepository commentRepository;
    private final UserBlockRepository userBlockRepository;
    private final PostCrudRepository postCrudRepository;
    private final UserRepository userRepository;
    private final CommentEventPublisher commentEventPublisher;
    private final ProfileImageUrlResolver profileImageUrlResolver;
    private final ActivityEventPublisher activityEventPublisher;
    private final EngagementOutbox engagementOutbox;

    private static final int NOTIFICATION_PREVIEW_LENGTH = 100;
    private static final int MAX_QUOTE_LENGTH = 300;

    @Override
    @Transactional
    public Operation addComment(UUID postId, UUID userId, String rawContent, UUID parentId, String rawQuote) {
        // the controller validates the request; this keeps a blank comment out for any other caller too
        if (rawContent == null || rawContent.isBlank()) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
        String content = rawContent.trim();
        String quote = rawQuote == null || rawQuote.isBlank() ? null : rawQuote.trim();
        // a quote answers the post, so only a top-level comment carries one
        if (quote != null && (parentId != null || quote.length() > MAX_QUOTE_LENGTH)) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        // add new comment
        PostEntity post = postCrudRepository.findInteractableById(postId)
                .orElseThrow(() -> new EntityNotFoundException("Post Not Found"));
        // a block hides the post for both sides, so it answers like a post that is gone
        if (userBlockRepository.existsBetween(userId, post.getUser().getId())) {
            throw new EntityNotFoundException("Post Not Found");
        }

        // replies are one level deep: parent is always the top-level comment, replyTo is the comment answered
        CommentEntity replyTo = null;
        CommentEntity parentComment = null;
        if (parentId != null) {
            replyTo = commentRepository.findById(parentId)
                    .orElseThrow(() -> new EntityNotFoundException("Parent comment not found"));
            if (replyTo.getModerationStatus() == ModerationStatus.TAKEN_DOWN
                    || !post.getId().equals(replyTo.getPost().getId())) {
                throw new EntityNotFoundException("Parent comment not found");
            }
            // no reply, and so no notification, to someone on either side of a block
            if (userBlockRepository.existsBetween(userId, replyTo.getUser().getId())) {
                throw new EntityNotFoundException("Parent comment not found");
            }
            parentComment = replyTo.getParent() != null ? replyTo.getParent() : replyTo;
        }

        // the words must really be in the caption, so a quote can never put words in the author's mouth
        if (quote != null && (post.getCaption() == null || !post.getCaption().contains(quote))) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        UserEntity user = userRepository.findById(userId).orElseThrow(() -> new EntityNotFoundException("User not found"));
        CommentEntity comment = CommentEntity.builder()
                .post(post)
                .user(user)
                .content(content)
                .parent(parentComment)
                .replyTo(replyTo)
                .quoteText(quote)
                .build();

        commentRepository.save(comment);
        engagementOutbox.record(EngagementType.COMMENTED, post.getId(), post.getUser().getId(), userId);

        // the post owner is always told, the owner of the answered comment too; nobody is told about themselves
        UUID postOwnerId = post.getUser().getId();
        UUID answeredOwnerId = replyTo != null && !replyTo.getUser().getId().equals(userId)
                ? replyTo.getUser().getId() : null;
        if (answeredOwnerId != null || !postOwnerId.equals(userId)) {
            CommentRepliedEvent event = CommentRepliedEvent.builder()
                    .commentId(comment.getId())
                    .postId(post.getId())
                    .replierId(userId)
                    .replierUsername(user.getUsername())
                    .recipientId(answeredOwnerId)
                    .postOwnerId(postOwnerId)
                    .contentPreview(preview(content))
                    .createdAt(comment.getCreatedAt())
                    .build();
            AfterCommit.run("comment reply event " + comment.getId(),
                    () -> commentEventPublisher.publishCommentReplied(event));
        }

        return Operation.CREATED;
    }

    @Override
    public PaginatedResponse<CommentResponse> getComment(UUID postId, int page, int size, UUID viewerId) {
        Pageable pageable = Paging.of(page, size);
        UUID postOwnerId = postCrudRepository.findInteractableById(postId)
                .orElseThrow(() -> new EntityNotFoundException("Post Not Found"))
                .getUser().getId();
        if (userBlockRepository.existsBetween(viewerId, postOwnerId)) {
            throw new EntityNotFoundException("Post Not Found");
        }
        Page<CommentResponse> commentPage = commentRepository.findTopLevelCommentResponses(postId, viewerId, pageable);

        return new PaginatedResponse<>(
                commentPage.getContent().stream().map(comment -> prepare(comment, viewerId, postOwnerId)).toList(),
                commentPage.getNumber(),
                commentPage.getSize(),
                commentPage.getTotalElements(),
                commentPage.getTotalPages(),
                commentPage.isLast()
        );
    }

    @Override
    public List<CommentResponse> getReplies(UUID commentId, UUID viewerId) {
        UUID postOwnerId = commentRepository.findPostOwnerId(commentId).orElse(null);
        return commentRepository.findReplyResponses(commentId, viewerId).stream()
                .map(reply -> prepare(reply, viewerId, postOwnerId))
                .toList();
    }

    @Override
    public PaginatedResponse<CommentResponse> getRepliesPage(UUID commentId, int page, int size, UUID viewerId) {
        Pageable pageable = Paging.of(page, size);
        UUID postOwnerId = commentRepository.findPostOwnerId(commentId).orElse(null);
        Page<CommentResponse> replyPage = commentRepository.findReplyResponsePage(commentId, viewerId, pageable);
        return new PaginatedResponse<>(
                replyPage.getContent().stream().map(reply -> prepare(reply, viewerId, postOwnerId)).toList(),
                replyPage.getNumber(),
                replyPage.getSize(),
                replyPage.getTotalElements(),
                replyPage.getTotalPages(),
                replyPage.isLast()
        );
    }

    /**
     * The author may delete their own comment and the owner of the post may delete any comment on it.
     * Deleting a top-level comment takes its replies along; deleting a reply only clears the @tag of
     * the replies that answered it.
     */
    @Override
    @Transactional
    public Operation deleteComment(UUID commentId, UUID requesterId) {
        CommentEntity comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new EntityNotFoundException("Comment not found"));
        boolean isAuthor = comment.getUser().getId().equals(requesterId);
        boolean isPostOwner = comment.getPost().getUser().getId().equals(requesterId);
        if (!isAuthor && !isPostOwner) {
            throw new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN);
        }

        // every comment that goes away is one comment less in post_stats: this one, and for a top-level comment
        // also each of its replies, so their authors are read before the replies are deleted
        List<UUID> removedCommentAuthors = new ArrayList<>();
        removedCommentAuthors.add(comment.getUser().getId());
        if (comment.getParent() == null) {
            removedCommentAuthors.addAll(commentRepository.findReplyAuthorIds(commentId));
            commentRepository.deleteAllByParentId(commentId);
        } else {
            commentRepository.clearReplyTo(commentId);
        }
        commentRepository.delete(comment);
        commentRepository.flush();
        UUID postId = comment.getPost().getId();
        UUID postAuthorId = comment.getPost().getUser().getId();
        removedCommentAuthors.forEach(authorId ->
                engagementOutbox.record(EngagementType.COMMENT_DELETED, postId, postAuthorId, authorId));
        log.info("COMMENT.DELETED commentId={} requesterId={} asPostOwner={}", commentId, requesterId, !isAuthor);
        return Operation.DELETED;
    }

    @Override
    @Transactional
    public Operation pinComment(UUID postId, UUID commentId, UUID requesterId) {
        PostEntity post = ownPost(postId, requesterId);
        CommentEntity comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new EntityNotFoundException("Comment not found"));
        // a reply sits under its comment, so only a top-level comment that is still shown can go on top
        if (!post.getId().equals(comment.getPost().getId()) || comment.getParent() != null
                || comment.getModerationStatus() != ModerationStatus.ACTIVE) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
        // one pin per post: pinning another comment replaces it
        post.setPinnedCommentId(comment.getId());
        postCrudRepository.save(post);
        log.info("COMMENT.PINNED postId={} commentId={}", postId, commentId);
        UUID commenterId = comment.getUser().getId();
        if (!commenterId.equals(requesterId)) {
            ActivityEvent event = ActivityEvent.builder()
                    .type(NotificationType.COMMENT_PINNED)
                    .recipientId(commenterId)
                    .actorId(requesterId)
                    .actorUsername(post.getUser().getUsername())
                    .postId(postId)
                    .commentId(commentId)
                    .preview(preview(comment.getContent()))
                    .build();
            AfterCommit.run("pin activity " + commentId, () -> activityEventPublisher.publish(event));
        }
        return Operation.UPDATED;
    }

    @Override
    @Transactional
    public Operation unpinComment(UUID postId, UUID requesterId) {
        PostEntity post = ownPost(postId, requesterId);
        post.setPinnedCommentId(null);
        postCrudRepository.save(post);
        log.info("COMMENT.UNPINNED postId={}", postId);
        return Operation.UPDATED;
    }

    private PostEntity ownPost(UUID postId, UUID requesterId) {
        PostEntity post = postCrudRepository.findInteractableById(postId)
                .orElseThrow(() -> new EntityNotFoundException("Post Not Found"));
        if (!post.getUser().getId().equals(requesterId)) {
            throw new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN);
        }
        return post;
    }

    @Override
    public long getCountByPostId(UUID postId, UUID viewerId) {
        return commentRepository.contByPostId(postId, viewerId);
    }

    private CommentResponse prepare(CommentResponse comment, UUID viewerId, UUID postOwnerId) {
        return withResolvedImage(comment.forViewer(viewerId).withDeletePermission(viewerId, postOwnerId));
    }

    private CommentResponse withResolvedImage(CommentResponse comment) {
        comment.setProfileImageUrl(profileImageUrlResolver.resolve(comment.getProfileImageUrl()));
        return comment;
    }

    private static String preview(String content) {
        if (content == null || content.length() <= NOTIFICATION_PREVIEW_LENGTH) {
            return content;
        }
        return content.substring(0, NOTIFICATION_PREVIEW_LENGTH) + "...";
    }
}
