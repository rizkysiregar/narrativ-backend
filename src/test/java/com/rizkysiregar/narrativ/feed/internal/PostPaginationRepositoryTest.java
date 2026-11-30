package com.rizkysiregar.narrativ.feed.internal;

import com.rizkysiregar.narrativ.engagement.internal.PostStatsRepository;
import com.rizkysiregar.narrativ.social.internal.FollowRepository;
import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.feed.internal.RankingCandidate;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who may see which post: the visibility rules of the feeds, run on the real SQL. */
class PostPaginationRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private PostPaginationRepository posts;
    @Autowired
    private FollowRepository followRepository;
    @Autowired
    private PostStatsRepository statsRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity viewer;
    private UserEntity friend;
    private UserEntity stranger;
    private final LocalDateTime now = LocalDateTime.of(2026, 11, 29, 12, 0);

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        viewer = data.user("viewer");
        friend = data.user("friend");
        stranger = data.user("stranger");
        followRepository.insertIfAbsent(UUID.randomUUID(), viewer.getId(), friend.getId());
    }

    private List<UUID> ids(List<PostEntity> found) {
        return found.stream().map(PostEntity::getId).toList();
    }

    private List<String> captions(Page<PostEntity> page) {
        return page.getContent().stream().map(PostEntity::getCaption).toList();
    }

    // ------------------------------------------------------------------ the home feed

    @Test
    void theHomeFeedHoldsTheViewersOwnPostsAndThoseOfPeopleTheyFollowNewestFirst() {
        data.post(viewer, "mine", now.minusHours(3));
        data.post(friend, "friends", now.minusHours(1));
        data.post(stranger, "strangers", now.minusHours(2));

        Page<PostEntity> page = posts.findFollowingPosts(PageRequest.of(0, 10), viewer.getId());

        assertEquals(List.of("friends", "mine"), captions(page));
        assertEquals(2, page.getTotalElements());
    }

    @Test
    void theHomeFeedHidesDeletedPostsAndBannedOrDeletedAuthors() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity gone = data.deletedUser("gone_one");
        followRepository.insertIfAbsent(UUID.randomUUID(), viewer.getId(), banned.getId());
        followRepository.insertIfAbsent(UUID.randomUUID(), viewer.getId(), gone.getId());
        data.post(friend, "visible", now);
        data.deletedPost(friend, "deleted");
        data.post(banned, "by a banned author", now);
        data.post(gone, "by a deleted author", now);

        assertEquals(List.of("visible"), captions(posts.findFollowingPosts(PageRequest.of(0, 10), viewer.getId())));
    }

    @Test
    void theHomeFeedHidesAnAuthorBlockedInEitherDirection() {
        UserEntity blockedByViewer = data.user("blockedbyme");
        UserEntity blockingViewer = data.user("blockingme");
        followRepository.insertIfAbsent(UUID.randomUUID(), viewer.getId(), blockedByViewer.getId());
        followRepository.insertIfAbsent(UUID.randomUUID(), viewer.getId(), blockingViewer.getId());
        data.block(viewer, blockedByViewer);
        data.block(blockingViewer, viewer);
        data.post(friend, "visible", now);
        data.post(blockedByViewer, "blocked by me", now);
        data.post(blockingViewer, "blocking me", now);

        assertEquals(List.of("visible"), captions(posts.findFollowingPosts(PageRequest.of(0, 10), viewer.getId())));
    }

    @Test
    void postsWrittenAtTheSameMomentKeepAStableOrderByIdDescending() {
        PostEntity a = data.post(friend, "a", now);
        PostEntity b = data.post(friend, "b", now);
        PostEntity c = data.post(friend, "c", now);

        List<UUID> found = ids(posts.findFollowingPosts(PageRequest.of(0, 10), viewer.getId()).getContent());

        assertEquals(sortedByIdDescending(a, b, c), found);
    }

    private static List<UUID> sortedByIdDescending(PostEntity... all) {
        return java.util.Arrays.stream(all).map(PostEntity::getId)
                .sorted(Comparator.comparing(UUID::toString).reversed()).toList();
    }

    @Test
    void theHomeFeedContinuesStrictlyAfterACursor() {
        PostEntity newest = data.post(friend, "newest", now);
        PostEntity middle = data.post(friend, "middle", now.minusHours(1));
        data.post(friend, "oldest", now.minusHours(2));

        List<PostEntity> next = posts.findFollowingPostsAfter(viewer.getId(), newest.getCreatedAt(), newest.getId(), PageRequest.of(0, 10));
        List<PostEntity> afterMiddle = posts.findFollowingPostsAfter(viewer.getId(), middle.getCreatedAt(), middle.getId(), PageRequest.of(0, 1));

        assertEquals(List.of("middle", "oldest"), next.stream().map(PostEntity::getCaption).toList());
        assertEquals(List.of("oldest"), afterMiddle.stream().map(PostEntity::getCaption).toList());
    }

    @Test
    void theCursorBreaksATieOnTheSameMomentByIdSoNoPostIsSkippedOrRepeated() {
        List<PostEntity> sameMoment = List.of(data.post(friend, "a", now), data.post(friend, "b", now), data.post(friend, "c", now));
        List<UUID> expected = sortedByIdDescending(sameMoment.toArray(new PostEntity[0]));
        PostEntity first = sameMoment.stream().filter(p -> p.getId().equals(expected.get(0))).findFirst().orElseThrow();

        List<UUID> rest = ids(posts.findFollowingPostsAfter(viewer.getId(), first.getCreatedAt(), first.getId(), PageRequest.of(0, 10)));

        assertEquals(expected.subList(1, 3), rest);
    }

    // ------------------------------------------------------------------ one author's posts

    @Test
    void anAuthorsPostsCanBeNarrowedToThoseWithMedia() {
        PostEntity withMedia = data.post(friend, "with media", now);
        data.media(withMedia);
        data.post(friend, "text only", now.minusHours(1));

        assertEquals(List.of("with media", "text only"), captions(posts.findAllActivePostsByUserId(PageRequest.of(0, 10), friend.getId(), false, viewer.getId())));
        assertEquals(List.of("with media"), captions(posts.findAllActivePostsByUserId(PageRequest.of(0, 10), friend.getId(), true, viewer.getId())));
    }

    @Test
    void anAuthorsPostsAreHiddenWhenTheyAreBannedOrBlockedOrTheViewerIsBlockedByThem() {
        UserEntity banned = data.bannedUser("banned");
        data.post(banned, "banned author", now);
        data.post(friend, "friends", now);
        data.deletedPost(friend, "deleted");

        assertTrue(posts.findAllActivePostsByUserId(PageRequest.of(0, 10), banned.getId(), false, viewer.getId()).isEmpty());
        assertEquals(List.of("friends"), captions(posts.findAllActivePostsByUserId(PageRequest.of(0, 10), friend.getId(), false, viewer.getId())));

        data.block(friend, viewer);
        assertTrue(posts.findAllActivePostsByUserId(PageRequest.of(0, 10), friend.getId(), false, viewer.getId()).isEmpty());
    }

    @Test
    void anAuthorsPostsContinueAfterACursor() {
        PostEntity newest = data.post(friend, "newest", now);
        data.post(friend, "older", now.minusHours(1));

        List<PostEntity> next = posts.findAllActivePostsByUserIdAfter(friend.getId(), false, viewer.getId(),
                newest.getCreatedAt(), newest.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("older"), next.stream().map(PostEntity::getCaption).toList());
    }

    // ------------------------------------------------------------------ one post

    @Test
    void aPostIsVisibleExceptWhenDeletedOrByABannedAuthorOrAcrossABlock() {
        PostEntity visible = data.post(friend, "visible", now);
        PostEntity deleted = data.deletedPost(friend, "deleted");
        PostEntity byBanned = data.post(data.bannedUser("banned"), "banned", now);
        PostEntity blocked = data.post(stranger, "blocked", now);
        data.block(stranger, viewer);

        assertTrue(posts.findVisibleById(visible.getId(), viewer.getId()).isPresent());
        assertEquals(Optional.empty(), posts.findVisibleById(deleted.getId(), viewer.getId()));
        assertEquals(Optional.empty(), posts.findVisibleById(byBanned.getId(), viewer.getId()));
        assertEquals(Optional.empty(), posts.findVisibleById(blocked.getId(), viewer.getId()));
    }

    @Test
    void aTakenDownPostIsStillFoundByIdSoTheServiceCanMaskItInsteadOfAnswering404() {
        PostEntity takenDown = data.takenDownPost(friend, "taken down");

        assertTrue(posts.findVisibleById(takenDown.getId(), viewer.getId()).isPresent());
    }

    // ------------------------------------------------------------------ explore

    @Test
    void exploreShowsEveryoneButLeavesOutTakenDownDeletedAndBlockedPostsAndPagesByCursor() {
        PostEntity newest = data.post(stranger, "newest", now);
        data.post(friend, "older", now.minusHours(1));
        data.takenDownPost(stranger, "taken down");
        data.deletedPost(stranger, "deleted");
        UserEntity blocked = data.user("blocked_one");
        data.block(viewer, blocked);
        data.post(blocked, "blocked author", now.minusHours(2));

        List<PostEntity> all = posts.findExplorePostsAfter(false, viewer.getId(), now.plusDays(1), UUID.randomUUID(), PageRequest.of(0, 10));
        List<PostEntity> afterNewest = posts.findExplorePostsAfter(false, viewer.getId(), newest.getCreatedAt(), newest.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("newest", "older"), all.stream().map(PostEntity::getCaption).toList());
        assertEquals(List.of("older"), afterNewest.stream().map(PostEntity::getCaption).toList());
    }

    @Test
    void exploreCanBeNarrowedToPostsWithMedia() {
        PostEntity withMedia = data.post(stranger, "with media", now);
        data.media(withMedia);
        data.post(stranger, "text only", now.minusHours(1));

        List<PostEntity> found = posts.findExplorePostsAfter(true, viewer.getId(), now.plusDays(1), UUID.randomUUID(), PageRequest.of(0, 10));

        assertEquals(List.of("with media"), found.stream().map(PostEntity::getCaption).toList());
    }

    // ------------------------------------------------------------------ ranking

    @Test
    void rankingCandidatesCarryTheCountsOfPostStatsAndZeroWhenThereIsNoRowYet() {
        PostEntity engaged = data.post(stranger, "engaged", now);
        PostEntity quiet = data.post(stranger, "quiet", now.minusHours(1));
        statsRepository.applyDelta(engaged.getId(), 5, 3, 1);
        data.clear();

        List<RankingCandidate> candidates = posts.findRankingCandidates(viewer.getId(), now.minusDays(1), false, false, PageRequest.of(0, 10));

        assertEquals(List.of(engaged.getId(), quiet.getId()), candidates.stream().map(RankingCandidate::postId).toList());
        RankingCandidate first = candidates.get(0);
        assertEquals(List.of(5L, 3L, 1L), List.of(first.likeCount(), first.commentCount(), first.openReportCount()));
        RankingCandidate second = candidates.get(1);
        assertEquals(List.of(0L, 0L, 0L), List.of(second.likeCount(), second.commentCount(), second.openReportCount()));
    }

    @Test
    void rankingOnlyLooksAtPostsSinceTheCutoffAndLeavesOutWhatExploreWouldNotShow() {
        data.post(stranger, "recent", now);
        data.post(stranger, "too old", now.minusDays(10));
        data.takenDownPost(stranger, "taken down");
        data.deletedPost(stranger, "deleted");

        List<RankingCandidate> candidates = posts.findRankingCandidates(viewer.getId(), now.minusDays(1), false, false, PageRequest.of(0, 10));

        assertEquals(1, candidates.size());
    }

    @Test
    void theSuggestionsLeaveOutTheViewersOwnPostsAndThoseOfPeopleTheyFollow() {
        data.post(viewer, "mine", now);
        data.post(friend, "friends", now);
        PostEntity unknown = data.post(stranger, "a stranger's", now);

        List<RankingCandidate> all = posts.findRankingCandidates(viewer.getId(), now.minusDays(1), false, false, PageRequest.of(0, 10));
        List<RankingCandidate> onlyUnknown = posts.findRankingCandidates(viewer.getId(), now.minusDays(1), false, true, PageRequest.of(0, 10));

        assertEquals(3, all.size());
        assertEquals(List.of(unknown.getId()), onlyUnknown.stream().map(RankingCandidate::postId).toList());
    }

    @Test
    void rankingHonoursBlocksAndTheMediaOnlyFilter() {
        PostEntity withMedia = data.post(stranger, "with media", now);
        data.media(withMedia);
        data.post(stranger, "text only", now.minusHours(1));
        UserEntity blocker = data.user("blocker1");
        data.block(blocker, viewer);
        data.post(blocker, "from a blocker", now);

        assertEquals(2, posts.findRankingCandidates(viewer.getId(), now.minusDays(1), false, false, PageRequest.of(0, 10)).size());
        assertEquals(List.of(withMedia.getId()), posts.findRankingCandidates(viewer.getId(), now.minusDays(1), true, false, PageRequest.of(0, 10))
                .stream().map(RankingCandidate::postId).toList());
    }

    @Test
    void aRankedPageIsCheckedAgainWhenServedAndDropsWhatBecameInvisible() {
        PostEntity stillThere = data.post(stranger, "still there", now);
        PostEntity taken = data.takenDownPost(stranger, "taken down since");
        PostEntity deleted = data.deletedPost(stranger, "deleted since");
        PostEntity blocked = data.post(data.user("blocked_two"), "blocked since", now);
        data.block(viewer, blocked.getUser());

        List<PostEntity> served = posts.findRankedVisibleByIds(
                List.of(stillThere.getId(), taken.getId(), deleted.getId(), blocked.getId()), viewer.getId());

        assertEquals(List.of(stillThere.getId()), ids(served));
    }

    // ------------------------------------------------------------------ search

    @Test
    void searchFindsPostsWhoseCaptionHoldsEveryWordAndMatchesPrefixes() {
        data.post(stranger, "kopi susu enak sekali", now);
        data.post(stranger, "teh manis", now.minusHours(1));
        data.post(stranger, "kopi hitam", now.minusHours(2));

        List<String> both = posts.searchPosts("kopi:* & susu:*", viewer.getId(), now.plusDays(1), UUID.randomUUID(), 10)
                .stream().map(hit -> hit.getId().toString()).toList();
        List<?> prefix = posts.searchPosts("kop:*", viewer.getId(), now.plusDays(1), UUID.randomUUID(), 10);

        assertEquals(1, both.size());
        assertEquals(2, prefix.size());
    }

    @Test
    void searchDoesNotDropCommonWordsOrStemThem() {
        // the 'simple' text search configuration (the one idx_posts_caption_fts is built on) keeps every word as typed;
        // 'english' would drop "the" as a stop word and the caption could no longer be found by it
        data.post(stranger, "the best coffee in town", now);

        assertEquals(1, posts.searchPosts("the:*", viewer.getId(), now.plusDays(1), UUID.randomUUID(), 10).size());
        assertEquals(1, posts.searchPosts("in:*", viewer.getId(), now.plusDays(1), UUID.randomUUID(), 10).size());
    }

    @Test
    void searchAppliesTheVisibilityRulesTheLimitAndTheCursor() {
        PostEntity newest = data.post(stranger, "kopi pagi", now);
        PostEntity middle = data.post(stranger, "kopi siang", now.minusHours(1));
        data.post(stranger, "kopi malam", now.minusHours(2));
        data.takenDownPost(stranger, "kopi taken down");
        data.deletedPost(stranger, "kopi deleted");
        data.post(data.bannedUser("banned"), "kopi banned", now);
        UserEntity blocked = data.user("blocked_three");
        data.block(viewer, blocked);
        data.post(blocked, "kopi blocked", now);

        List<UUID> firstPage = posts.searchPosts("kopi:*", viewer.getId(), now.plusDays(1), UUID.randomUUID(), 2)
                .stream().map(hit -> hit.getId()).toList();
        List<UUID> afterMiddle = posts.searchPosts("kopi:*", viewer.getId(), middle.getCreatedAt(), middle.getId(), 10)
                .stream().map(hit -> hit.getId()).toList();

        assertEquals(List.of(newest.getId(), middle.getId()), firstPage);
        assertEquals(1, afterMiddle.size());
    }
}
