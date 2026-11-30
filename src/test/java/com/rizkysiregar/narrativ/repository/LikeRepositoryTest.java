package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.model.dto.PostAuthorRef;
import com.rizkysiregar.narrativ.model.dto.PostCountDTO;
import com.rizkysiregar.narrativ.model.entity.PostEntity;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LikeRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private LikeRepository likeRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity author;
    private UserEntity fan;
    private UserEntity other;
    private PostEntity post;
    private PostEntity otherPost;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        author = data.user("author");
        fan = data.user("fan_one");
        other = data.user("fan_two");
        post = data.post(author, "first");
        otherPost = data.post(author, "second");
    }

    @Test
    void aLikeIsFoundByItsUserAndPostAndNotByAnotherPair() {
        data.like(fan, post);

        assertTrue(likeRepository.existsByUserIdAndPostId(fan.getId(), post.getId()));
        assertFalse(likeRepository.existsByUserIdAndPostId(fan.getId(), otherPost.getId()));
        assertFalse(likeRepository.existsByUserIdAndPostId(other.getId(), post.getId()));
        assertTrue(likeRepository.findByUserIdAndPostId(fan.getId(), post.getId()).isPresent());
        assertTrue(likeRepository.findByUserIdAndPostId(other.getId(), post.getId()).isEmpty());
    }

    @Test
    void likesAreCountedPerPostAndAPostWithoutLikesIsLeftOutOfTheGroupedCount() {
        data.like(fan, post);
        data.like(other, post);
        data.like(fan, otherPost);
        PostEntity unliked = data.post(author, "unliked");

        Map<UUID, Long> counts = likeRepository.countByPostIds(List.of(post.getId(), otherPost.getId(), unliked.getId())).stream()
                .collect(Collectors.toMap(PostCountDTO::postId, PostCountDTO::count));

        assertEquals(Map.of(post.getId(), 2L, otherPost.getId(), 1L), counts);
        assertEquals(2, likeRepository.countByPostId(post.getId()));
        assertEquals(0, likeRepository.countByPostId(unliked.getId()));
    }

    @Test
    void ofTheGivenPostsOnlyTheOnesThisUserLikedAreReturned() {
        data.like(fan, post);
        data.like(other, otherPost);

        assertEquals(List.of(post.getId()), likeRepository.findLikedPostIds(fan.getId(), List.of(post.getId(), otherPost.getId())));
    }

    @Test
    void theLikesOfAPostAreDeletedWithoutTouchingOtherPosts() {
        data.like(fan, post);
        data.like(other, post);
        data.like(fan, otherPost);

        assertEquals(2, likeRepository.deleteAllByPostId(post.getId()));

        assertEquals(0, likeRepository.countByPostId(post.getId()));
        assertEquals(1, likeRepository.countByPostId(otherPost.getId()));
    }

    @Test
    void anUnlikeDeletesExactlyOnePairAndReportsWhetherItFoundOne() {
        data.like(fan, post);
        data.like(fan, otherPost);
        data.like(other, post);

        assertEquals(1, likeRepository.deleteDirectly(fan.getId(), post.getId()));
        assertEquals(0, likeRepository.deleteDirectly(fan.getId(), post.getId()));

        assertTrue(likeRepository.existsByUserIdAndPostId(fan.getId(), otherPost.getId()), "the same user's like of another post stays");
        assertTrue(likeRepository.existsByUserIdAndPostId(other.getId(), post.getId()), "another user's like of the same post stays");
    }

    @Test
    void theLikesAUserGaveToOtherPeoplesPostsAreListedButNotTheOnesOnTheirOwnPosts() {
        PostEntity fansOwn = data.post(fan, "mine");
        data.like(fan, post);
        data.like(fan, otherPost);
        data.like(fan, fansOwn);          // a like on one's own post does not count in post_stats
        data.like(other, post);

        List<PostAuthorRef> liked = likeRepository.findPostsLikedOfOthers(fan.getId());

        assertEquals(2, liked.size());
        assertTrue(liked.stream().allMatch(ref -> ref.authorId().equals(author.getId())));
        assertEquals(List.of(post.getId(), otherPost.getId()).stream().sorted().toList(),
                liked.stream().map(PostAuthorRef::postId).sorted().toList());
    }

    @Test
    void deletingAnAccountRemovesAllItsLikesAndNobodyElses() {
        data.like(fan, post);
        data.like(fan, otherPost);
        data.like(other, post);

        assertEquals(2, likeRepository.deleteAllByUserId(fan.getId()));

        assertEquals(1, likeRepository.countByPostId(post.getId()));
    }
}
