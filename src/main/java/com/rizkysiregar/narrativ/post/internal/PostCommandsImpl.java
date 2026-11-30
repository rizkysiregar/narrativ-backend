package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.util.AfterCommit;
import com.rizkysiregar.narrativ.post.HardDeletedPost;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.PostCommands;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The post module's change API: what moderation and engagement trigger on posts. */
@Service
@RequiredArgsConstructor
class PostCommandsImpl implements PostCommands {

    private final PostCrudRepository postCrudRepository;
    private final PostMediaRepository postMediaRepository;
    private final FileStorageService fileStorageService;

    @Override
    @Transactional
    public void setPinnedComment(UUID postId, UUID commentId) {
        PostEntity post = find(postId);
        post.setPinnedCommentId(commentId);
        postCrudRepository.save(post);
    }

    @Override
    @Transactional
    public PostEntity takeDown(UUID postId, UUID adminId, String reason) {
        PostEntity post = find(postId);
        if (post.isDeleted()) {
            throw new BusinessException(GlobalMessage.POST_ALREADY_DELETED, HttpStatus.CONFLICT);
        }
        if (post.getModerationStatus() == ModerationStatus.TAKEN_DOWN) {
            throw new BusinessException(GlobalMessage.CONTENT_ALREADY_TAKEN_DOWN, HttpStatus.CONFLICT);
        }
        post.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        post.setModeratedAt(Instant.now());
        post.setModeratedBy(adminId);
        post.setModerationReason(reason);
        return postCrudRepository.save(post);
    }

    @Override
    @Transactional
    public PostEntity restore(UUID postId) {
        PostEntity post = find(postId);
        if (post.isDeleted()) {
            // the owner deleted it after the takedown: the media is gone, there is nothing left to restore
            throw new BusinessException(GlobalMessage.POST_ALREADY_DELETED, HttpStatus.CONFLICT);
        }
        if (post.getModerationStatus() != ModerationStatus.TAKEN_DOWN) {
            throw new BusinessException(GlobalMessage.CONTENT_NOT_TAKEN_DOWN, HttpStatus.CONFLICT);
        }
        post.setModerationStatus(ModerationStatus.ACTIVE);
        post.setModeratedAt(null);
        post.setModeratedBy(null);
        post.setModerationReason(null);
        return postCrudRepository.save(post);
    }

    @Override
    @Transactional
    public HardDeletedPost hardDelete(UUID postId) {
        PostEntity post = find(postId);
        List<PostMediaEntity> media = postMediaRepository.findByPostIdOrderByPositionAsc(postId);
        List<String> mediaKeys = media.stream().map(PostMediaEntity::getMediaKey).toList();
        List<String> thumbnailKeys = media.stream().map(PostMediaEntity::getThumbnailKey).filter(Objects::nonNull).toList();

        // the media rows have a foreign key to the post, so they are removed with it (PostModuleTest fails without this)
        postMediaRepository.deleteAllByPostId(postId);
        postCrudRepository.delete(post);

        // only after the commit, so a rolled back delete never loses the media. deleteObject logs its own failure.
        AfterCommit.run("delete media of post " + postId, () -> {
            mediaKeys.forEach(fileStorageService::deleteObject);
            thumbnailKeys.forEach(fileStorageService::deleteObject);
        });
        return new HardDeletedPost(post, media);
    }

    private PostEntity find(UUID postId) {
        return postCrudRepository.findById(postId)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
    }
}
