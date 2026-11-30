package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.engagement.CommentCommands;
import com.rizkysiregar.narrativ.engagement.RemovedEngagement;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/** The engagement module's change API: what moderation triggers on comments and likes. */
@Service
@RequiredArgsConstructor
class CommentCommandsImpl implements CommentCommands {

    private final CommentRepository commentRepository;
    private final LikeRepository likeRepository;

    @Override
    @Transactional
    public CommentEntity takeDown(UUID commentId, UUID adminId, String reason) {
        CommentEntity comment = find(commentId);
        if (comment.getModerationStatus() == ModerationStatus.TAKEN_DOWN) {
            throw new BusinessException(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT);
        }
        comment.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        comment.setModeratedAt(Instant.now());
        comment.setModeratedBy(adminId);
        comment.setModerationReason(reason);
        return commentRepository.save(comment);
    }

    @Override
    @Transactional
    public CommentEntity restore(UUID commentId) {
        CommentEntity comment = find(commentId);
        if (comment.getModerationStatus() != ModerationStatus.TAKEN_DOWN) {
            throw new BusinessException(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT);
        }
        comment.setModerationStatus(ModerationStatus.ACTIVE);
        comment.setModeratedAt(null);
        comment.setModeratedBy(null);
        comment.setModerationReason(null);
        return commentRepository.save(comment);
    }

    @Override
    @Transactional
    public RemovedEngagement deleteAllOfPost(UUID postId) {
        int likes = likeRepository.deleteAllByPostId(postId);
        int comments = commentRepository.deleteAllByPostId(postId);
        return new RemovedEngagement(likes, comments);
    }

    private CommentEntity find(UUID commentId) {
        return commentRepository.findById(commentId)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
    }
}
