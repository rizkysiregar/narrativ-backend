package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.post.PostCountDTO;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.engagement.internal.CommentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommentRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private CommentRepository commentRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity author;
    private UserEntity viewer;
    private UserEntity ann;
    private UserEntity ben;
    private PostEntity post;
    private int clock;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        author = data.user("author");
        viewer = data.user("viewer");
        ann = data.user("ann_one");
        ben = data.user("ben_one");
        post = data.post(author, "a post");
    }

    /** A comment written {@code minutesAgo} minutes ago (comments get their time from the database, so it is moved after). */
    private CommentEntity comment(UserEntity by, PostEntity on, String text, CommentEntity parent, CommentEntity replyTo, int minutesAgo) {
        CommentEntity comment = em.persistAndFlush(CommentEntity.builder().user(by).post(on).content(text).parent(parent).replyTo(replyTo).build());
        em.getEntityManager().createNativeQuery("UPDATE comments SET created_at = now() - make_interval(mins => ?1) WHERE id = ?2")
                .setParameter(1, minutesAgo).setParameter(2, comment.getId()).executeUpdate();
        em.clear();
        return comment;
    }

    private CommentEntity top(UserEntity by, String text, int minutesAgo) {
        return comment(by, post, text, null, null, minutesAgo);
    }

    private List<String> texts(Page<CommentResponse> page) {
        return page.getContent().stream().map(CommentResponse::getCommentContent).toList();
    }

    // ------------------------------------------------------------------ top level comments

    @Test
    void topLevelCommentsComeOldestFirstAndRepliesAreNotAmongThem() {
        CommentEntity first = top(ann, "first", 30);
        top(ben, "second", 20);
        comment(ben, post, "a reply", first, first, 10);

        Page<CommentResponse> page = commentRepository.findTopLevelCommentResponses(post.getId(), viewer.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("first", "second"), texts(page));
        assertEquals(2, page.getTotalElements());
    }

    @Test
    void thePinnedCommentComesFirstAndIsFlaggedWhateverItsAge() {
        top(ann, "oldest", 30);
        CommentEntity newer = top(ben, "pinned though newer", 5);
        PostEntity pinning = em.find(PostEntity.class, post.getId());
        pinning.setPinnedCommentId(newer.getId());
        em.persistAndFlush(pinning);
        em.clear();

        Page<CommentResponse> page = commentRepository.findTopLevelCommentResponses(post.getId(), viewer.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("pinned though newer", "oldest"), texts(page));
        assertTrue(page.getContent().get(0).isPinned());
        assertFalse(page.getContent().get(1).isPinned());
    }

    @Test
    void commentsOfBannedDeletedAndBlockedAuthorsAreHiddenInEitherDirection() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity gone = data.deletedUser("gone_one");
        UserEntity blockedByViewer = data.user("blockedbyme");
        UserEntity blockingViewer = data.user("blockingme");
        data.block(viewer, blockedByViewer);
        data.block(blockingViewer, viewer);
        top(ann, "visible", 50);
        top(banned, "banned", 40);
        top(gone, "deleted", 30);
        top(blockedByViewer, "blocked by me", 20);
        top(blockingViewer, "blocking me", 10);

        Page<CommentResponse> page = commentRepository.findTopLevelCommentResponses(post.getId(), viewer.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("visible"), texts(page));
        assertEquals(1, page.getTotalElements());
    }

    @Test
    void theReplyCountOfACommentCountsOnlyTheRepliesTheViewerMaySee() {
        CommentEntity parent = top(ann, "parent", 60);
        comment(ben, post, "visible reply", parent, parent, 50);
        comment(data.bannedUser("banned"), post, "banned reply", parent, parent, 40);
        UserEntity blocked = data.user("blockedbyme");
        data.block(viewer, blocked);
        comment(blocked, post, "blocked reply", parent, parent, 30);

        CommentResponse response = commentRepository.findTopLevelCommentResponses(post.getId(), viewer.getId(), PageRequest.of(0, 10))
                .getContent().get(0);

        assertEquals(1, response.getReplyCount());
    }

    @Test
    void theCommentsArePaged() {
        for (int i = 0; i < 5; i++) {
            top(ann, "comment " + i, 100 - i);
        }

        Page<CommentResponse> second = commentRepository.findTopLevelCommentResponses(post.getId(), viewer.getId(), PageRequest.of(1, 2));

        assertEquals(List.of("comment 2", "comment 3"), texts(second));
        assertEquals(5, second.getTotalElements());
    }

    // ------------------------------------------------------------------ replies

    @Test
    void repliesComeOldestFirstWithTheNameOfThePersonTheyAnswer() {
        CommentEntity parent = top(ann, "parent", 60);
        CommentEntity firstReply = comment(ben, post, "first reply", parent, parent, 50);
        comment(viewer, post, "second reply", parent, firstReply, 40);

        List<CommentResponse> replies = commentRepository.findReplyResponses(parent.getId(), author.getId());

        assertEquals(List.of("first reply", "second reply"), replies.stream().map(CommentResponse::getCommentContent).toList());
        assertEquals("ann_one", replies.get(0).getReplyToUsername());
        assertEquals("ben_one", replies.get(1).getReplyToUsername());
    }

    @Test
    void repliesAreHiddenWhenTheirAuthorIsBannedOrTheirPostIsDeleted() {
        CommentEntity parent = top(ann, "parent", 60);
        comment(ben, post, "visible", parent, parent, 50);
        comment(data.bannedUser("banned"), post, "banned author", parent, parent, 40);

        assertEquals(1, commentRepository.findReplyResponses(parent.getId(), viewer.getId()).size());
        assertEquals(1, commentRepository.findReplyResponsePage(parent.getId(), viewer.getId(), PageRequest.of(0, 10)).getTotalElements());

        PostEntity closed = em.find(PostEntity.class, post.getId());
        closed.setDeleted(true);
        em.persistAndFlush(closed);
        em.clear();
        assertTrue(commentRepository.findReplyResponses(parent.getId(), viewer.getId()).isEmpty(), "a deleted post shows no replies");
    }

    @Test
    void repliesOfAnAuthorBlockedInEitherDirectionAreHidden() {
        CommentEntity parent = top(ann, "parent", 60);
        UserEntity blockedByViewer = data.user("blockedbyme");
        UserEntity blockingViewer = data.user("blockingme");
        data.block(viewer, blockedByViewer);
        data.block(blockingViewer, viewer);
        comment(ben, post, "visible", parent, parent, 50);
        comment(blockedByViewer, post, "blocked by me", parent, parent, 40);
        comment(blockingViewer, post, "blocking me", parent, parent, 30);

        assertEquals(List.of("visible"), commentRepository.findReplyResponses(parent.getId(), viewer.getId()).stream()
                .map(CommentResponse::getCommentContent).toList());
        assertEquals(1, commentRepository.findReplyResponsePage(parent.getId(), viewer.getId(), PageRequest.of(0, 10)).getTotalElements());
    }

    @Test
    void repliesOfATakenDownPostAreHidden() {
        CommentEntity parent = top(ann, "parent", 60);
        comment(ben, post, "reply", parent, parent, 50);

        PostEntity taken = em.find(PostEntity.class, post.getId());
        taken.setModerationStatus(com.rizkysiregar.narrativ.post.ModerationStatus.TAKEN_DOWN);
        em.persistAndFlush(taken);
        em.clear();

        assertTrue(commentRepository.findReplyResponsePage(parent.getId(), viewer.getId(), PageRequest.of(0, 10)).isEmpty());
    }

    @Test
    void theReplyPageIsPagedInStableOrder() {
        CommentEntity parent = top(ann, "parent", 100);
        for (int i = 0; i < 3; i++) {
            comment(ben, post, "reply " + i, parent, parent, 90 - i);
        }

        Page<CommentResponse> page = commentRepository.findReplyResponsePage(parent.getId(), viewer.getId(), PageRequest.of(1, 2));

        assertEquals(List.of("reply 2"), texts(page));
        assertEquals(3, page.getTotalElements());
    }

    // ------------------------------------------------------------------ counts

    @Test
    void visibleCommentsAreCountedPerPostForTheViewer() {
        PostEntity other = data.post(author, "another post");
        top(ann, "one", 30);
        top(ben, "two", 20);
        comment(ann, other, "other post", null, null, 10);
        UserEntity blocked = data.user("blockedbyme");
        data.block(viewer, blocked);
        top(blocked, "hidden from the viewer", 5);

        Map<UUID, Long> counts = commentRepository.countByPostIds(List.of(post.getId(), other.getId()), viewer.getId()).stream()
                .collect(Collectors.toMap(PostCountDTO::postId, PostCountDTO::count));

        assertEquals(Map.of(post.getId(), 2L, other.getId(), 1L), counts);
        assertEquals(2, commentRepository.contByPostId(post.getId(), viewer.getId()));
        assertEquals(3, commentRepository.contByPostId(post.getId(), author.getId()), "the author has not blocked anyone");
        assertEquals(3, commentRepository.countByPostId(post.getId()), "the raw count ignores who is blocked");
    }

    // ------------------------------------------------------------------ ownership, replies and clean-up

    @Test
    void theOwnerOfTheCommentedPostAndTheAuthorsOfRepliesAreFound() {
        CommentEntity parent = top(ann, "parent", 60);
        comment(ben, post, "r1", parent, parent, 50);
        comment(viewer, post, "r2", parent, parent, 40);

        assertEquals(author.getId(), commentRepository.findPostOwnerId(parent.getId()).orElseThrow());
        assertTrue(commentRepository.findPostOwnerId(UUID.randomUUID()).isEmpty());
        assertEquals(2, commentRepository.findReplyAuthorIds(parent.getId()).size());
        assertTrue(commentRepository.findReplyAuthorIds(parent.getId()).containsAll(List.of(ben.getId(), viewer.getId())));
    }

    @Test
    void deletingATopLevelCommentsRepliesInOneStatementWorksEvenWhenTheyAnswerEachOther() {
        CommentEntity parent = top(ann, "parent", 60);
        CommentEntity r1 = comment(ben, post, "r1", parent, parent, 50);
        comment(viewer, post, "r2 answers r1", parent, r1, 40);
        CommentEntity unrelated = top(ann, "unrelated", 30);
        comment(ben, post, "reply of the unrelated one", unrelated, unrelated, 20);

        assertEquals(2, commentRepository.deleteAllByParentId(parent.getId()));
        em.clear();

        assertEquals(3, commentRepository.countByPostId(post.getId()), "the parent, the unrelated comment and its reply stay");
    }

    @Test
    void aDeletedCommentOnlyLosesItsTagOnTheRepliesThatAnsweredIt() {
        CommentEntity parent = top(ann, "parent", 60);
        CommentEntity r1 = comment(ben, post, "r1", parent, parent, 50);
        CommentEntity r2 = comment(viewer, post, "r2 answers r1", parent, r1, 40);

        assertEquals(1, commentRepository.clearReplyTo(r1.getId()));
        em.clear();

        assertNull(commentRepository.findById(r2.getId()).orElseThrow().getReplyTo());
        assertEquals(parent.getId(), commentRepository.findById(r1.getId()).orElseThrow().getReplyTo().getId(), "other tags stay");
    }

    @Test
    void theCommentsOfAPostAreDeletedWithoutTouchingAnotherPost() {
        PostEntity other = data.post(author, "another post");
        top(ann, "one", 30);
        top(ben, "two", 20);
        comment(ann, other, "stays", null, null, 10);

        assertEquals(2, commentRepository.deleteAllByPostId(post.getId()));

        assertEquals(1, commentRepository.countByPostId(other.getId()));
    }

    @Test
    void anErasedAccountKeepsItsCommentsButNotItsWords() {
        top(ann, "private words", 30);
        top(ann, "more private words", 20);
        top(ben, "someone else's", 10);

        assertEquals(2, commentRepository.overwriteContentByUserId(ann.getId(), "[deleted]"));
        em.clear();

        assertEquals(2, commentRepository.countByUserId(ann.getId()), "the rows stay so threads do not break");
        Page<CommentResponse> page = commentRepository.findTopLevelCommentResponses(post.getId(), viewer.getId(), PageRequest.of(0, 10));
        assertEquals(List.of("[deleted]", "[deleted]", "someone else's"), texts(page));
    }
}
