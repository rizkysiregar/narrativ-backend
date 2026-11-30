package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.model.entity.PostEntity;
import com.rizkysiregar.narrativ.model.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.model.enums.MediaType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostCrudAndMediaRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private PostCrudRepository postRepository;
    @Autowired
    private PostMediaRepository mediaRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity author;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        author = data.user("author");
    }

    private PostMediaEntity media(PostEntity post, int position, String key, String thumbnailKey) {
        return em.persistAndFlush(PostMediaEntity.builder().postId(post.getId()).position(position).mediaKey(key)
                .mediaType(thumbnailKey == null ? MediaType.IMAGE : MediaType.VIDEO).thumbnailKey(thumbnailKey)
                .createdAt(LocalDateTime.now()).build());
    }

    // ------------------------------------------------------------------ posts

    @Test
    void aDeletedPostIsNotFoundByTheNonDeletedLookups() {
        PostEntity live = data.post(author, "live");
        PostEntity deleted = data.deletedPost(author, "deleted");

        assertTrue(postRepository.findByIdAndIsDeletedFalse(live.getId()).isPresent());
        assertTrue(postRepository.findByIdAndIsDeletedFalse(deleted.getId()).isEmpty());
        assertTrue(postRepository.existsByIdAndIsDeletedFalse(live.getId()));
        assertFalse(postRepository.existsByIdAndIsDeletedFalse(deleted.getId()));
    }

    @Test
    void softDeletingAUsersPostsMarksTheLiveOnesOnlyAndReportsHowMany() {
        data.post(author, "one");
        data.post(author, "two");
        data.deletedPost(author, "already gone");
        UserEntity other = data.user("other_one");
        PostEntity othersPost = data.post(other, "not mine");

        assertEquals(2, postRepository.softDeleteAllByUserId(author.getId()));
        em.clear();

        assertEquals(0, postRepository.countByUserIdAndIsDeletedFalse(author.getId()));
        assertTrue(postRepository.findByIdAndIsDeletedFalse(othersPost.getId()).isPresent());
    }

    @Test
    void theAuthorOfAPostIsFoundWhateverItsState() {
        PostEntity taken = data.takenDownPost(author, "taken down");
        PostEntity deleted = data.deletedPost(author, "deleted");

        assertEquals(author.getId(), postRepository.findAuthorIdById(taken.getId()).orElseThrow());
        assertEquals(author.getId(), postRepository.findAuthorIdById(deleted.getId()).orElseThrow());
        assertTrue(postRepository.findAuthorIdById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void aPostCanBeInteractedWithOnlyWhenLiveActiveAndByAnActiveAuthor() {
        PostEntity live = data.post(author, "live");
        PostEntity deleted = data.deletedPost(author, "deleted");
        PostEntity taken = data.takenDownPost(author, "taken down");
        PostEntity byBanned = data.post(data.bannedUser("banned"), "by a banned author");

        assertTrue(postRepository.existsInteractableById(live.getId()));
        assertTrue(postRepository.findInteractableById(live.getId()).isPresent());
        for (PostEntity blocked : List.of(deleted, taken, byBanned)) {
            assertFalse(postRepository.existsInteractableById(blocked.getId()), blocked.getCaption());
            assertTrue(postRepository.findInteractableById(blocked.getId()).isEmpty(), blocked.getCaption());
        }
    }

    // ------------------------------------------------------------------ media

    @Test
    void theMediaOfPostsComeInPositionOrderAndGroupedByPost() {
        PostEntity first = data.post(author, "first");
        PostEntity second = data.post(author, "second");
        media(first, 1, "b.jpg", null);
        media(first, 0, "a.jpg", null);
        media(second, 0, "c.jpg", null);

        assertEquals(List.of("a.jpg", "b.jpg"), mediaRepository.findByPostIdOrderByPositionAsc(first.getId()).stream()
                .map(PostMediaEntity::getMediaKey).toList());
        List<PostMediaEntity> both = mediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(List.of(first.getId(), second.getId()));
        assertEquals(3, both.size());
        // all rows of one post are together, and in position order within it
        assertEquals(first.getId().toString().compareTo(second.getId().toString()) < 0 ? List.of("a.jpg", "b.jpg", "c.jpg") : List.of("c.jpg", "a.jpg", "b.jpg"),
                both.stream().map(PostMediaEntity::getMediaKey).toList());
    }

    @Test
    void keysStillInUseAreReportedSoTheOrphanCleanupDoesNotDeleteThem() {
        PostEntity post = data.post(author, "post");
        media(post, 0, "in-use.jpg", null);
        media(post, 1, "clip.mp4", "clip-thumb.jpg");

        assertEquals(List.of("clip.mp4", "in-use.jpg"), mediaRepository.findReferencedMediaKeys(List.of("in-use.jpg", "clip.mp4", "orphan.jpg"))
                .stream().sorted().toList());
        assertEquals(List.of("clip-thumb.jpg"), mediaRepository.findReferencedThumbnailKeys(List.of("clip-thumb.jpg", "orphan-thumb.jpg")));
    }

    @Test
    void onlyThePostsThatAreNotDeletedYetContributeTheirMediaOfAUser() {
        PostEntity live = data.post(author, "live");
        PostEntity deleted = data.deletedPost(author, "deleted");
        PostEntity othersPost = data.post(data.user("other_one"), "others");
        media(live, 0, "live.jpg", "live-thumb.jpg");
        media(live, 1, "live2.jpg", null);
        media(deleted, 0, "deleted.jpg", "deleted-thumb.jpg");
        media(othersPost, 0, "others.jpg", null);

        assertEquals(List.of("live.jpg", "live2.jpg"), mediaRepository.findMediaKeysOfLivePosts(author.getId()).stream().sorted().toList());
        assertEquals(List.of("live-thumb.jpg"), mediaRepository.findThumbnailKeysOfLivePosts(author.getId()));
    }

    @Test
    void deletingTheMediaOfALiveUserLeavesDeletedPostsAndOtherUsersAlone() {
        PostEntity live = data.post(author, "live");
        PostEntity deleted = data.deletedPost(author, "deleted");
        PostEntity othersPost = data.post(data.user("other_one"), "others");
        media(live, 0, "live.jpg", null);
        media(deleted, 0, "deleted.jpg", null);
        media(othersPost, 0, "others.jpg", null);

        assertEquals(1, mediaRepository.deleteAllOfLivePosts(author.getId()));
        em.clear();

        assertTrue(mediaRepository.findByPostIdOrderByPositionAsc(live.getId()).isEmpty());
        assertEquals(1, mediaRepository.findByPostIdOrderByPositionAsc(deleted.getId()).size());
        assertEquals(1, mediaRepository.findByPostIdOrderByPositionAsc(othersPost.getId()).size());
    }

    @Test
    void deletingTheMediaOfOnePostLeavesTheOthers() {
        PostEntity one = data.post(author, "one");
        PostEntity two = data.post(author, "two");
        media(one, 0, "a.jpg", null);
        media(one, 1, "b.jpg", null);
        media(two, 0, "c.jpg", null);

        assertEquals(2, mediaRepository.deleteAllByPostId(one.getId()));
        em.clear();

        assertEquals(1, mediaRepository.findByPostIdOrderByPositionAsc(two.getId()).size());
    }
}
