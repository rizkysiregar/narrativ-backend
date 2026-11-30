package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.notification.internal.UserNotificationEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.notification.internal.NotificationType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserNotificationRepositoryTest extends PostgresRepositoryTest {

    private static final long FIRST_PAGE = Long.MAX_VALUE;

    @Autowired
    private UserNotificationRepository notifications;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity me;
    private UserEntity ann;
    private UserEntity ben;
    private PostEntity myPost;
    private final Instant base = Instant.parse("2026-11-29T10:00:00Z");
    private int sequence;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        me = data.user("myself");
        ann = data.user("ann_one");
        ben = data.user("ben_one");
        myPost = data.post(me, "my post");
    }

    private UserNotificationEntity notification(UserEntity actor, String groupKey, PostEntity post, UUID commentId, int minutesAfterBase, Instant readAt) {
        UserNotificationEntity row = new UserNotificationEntity();
        row.setId(UUID.randomUUID());
        row.setRecipientId(me.getId());
        row.setType(NotificationType.POST_LIKED);
        row.setActor(actor);
        row.setPostId(post == null ? null : post.getId());
        row.setCommentId(commentId);
        row.setDedupKey("dedup-" + (++sequence));
        row.setGroupKey(groupKey);
        row.setCreatedAt(base.plusSeconds(minutesAfterBase * 60L));
        row.setReadAt(readAt);
        return em.persistAndFlush(row);
    }

    private UserNotificationEntity like(UserEntity actor, String groupKey, int minutesAfterBase) {
        return notification(actor, groupKey, myPost, null, minutesAfterBase, null);
    }

    private List<String> groupKeys(long beforeMicros, String beforeKey, int limit) {
        return notifications.findGroups(me.getId(), beforeMicros, beforeKey, limit).stream()
                .map(UserNotificationRepository.GroupRow::getGroupKey).toList();
    }

    // ------------------------------------------------------------------ the groups of the inbox

    @Test
    void rowsOfTheSameGroupBecomeOneEntryWithTheNewestAndSecondNewestAndTheCount() {
        UserNotificationEntity older = like(ann, "like:post-1", 1);
        UserNotificationEntity newer = like(ben, "like:post-1", 5);
        like(ann, "follow:ann", 3);

        List<UserNotificationRepository.GroupRow> groups = notifications.findGroups(me.getId(), FIRST_PAGE, "", 10);

        assertEquals(List.of("like:post-1", "follow:ann"), groups.stream().map(UserNotificationRepository.GroupRow::getGroupKey).toList());
        UserNotificationRepository.GroupRow likes = groups.get(0);
        assertEquals(2, likes.getActorCount());
        assertEquals(newer.getId(), likes.getLatestId());
        assertEquals(older.getId(), likes.getSecondId());
        assertEquals(newer.getCreatedAt().getEpochSecond() * 1_000_000, likes.getLastAtMicros());
        assertNull(groups.get(1).getSecondId(), "a group of one row has no second");
    }

    @Test
    void anEntryIsUnreadWhileAnyOfItsRowsIsUnread() {
        notification(ann, "like:post-1", myPost, null, 1, base);
        like(ben, "like:post-1", 2);
        notification(ann, "follow:ann", null, null, 3, base);

        List<UserNotificationRepository.GroupRow> groups = notifications.findGroups(me.getId(), FIRST_PAGE, "", 10);

        assertEquals(List.of("follow:ann", "like:post-1"), groups.stream().map(UserNotificationRepository.GroupRow::getGroupKey).toList());
        assertFalse(groups.get(0).getUnread(), "every row of the follow entry was read");
        assertTrue(groups.get(1).getUnread(), "one unread row keeps the entry unread");
    }

    @Test
    void thePagesFollowACursorOfTimeAndKeyWithoutRepeatingOrSkippingAnEntry() {
        like(ann, "g1", 1);
        like(ann, "g2", 2);
        like(ann, "g3", 3);
        like(ann, "g4", 4);

        List<UserNotificationRepository.GroupRow> first = notifications.findGroups(me.getId(), FIRST_PAGE, "", 2);
        UserNotificationRepository.GroupRow last = first.get(1);
        List<String> second = groupKeys(last.getLastAtMicros(), last.getGroupKey(), 2);

        assertEquals(List.of("g4", "g3"), first.stream().map(UserNotificationRepository.GroupRow::getGroupKey).toList());
        assertEquals(List.of("g2", "g1"), second);
    }

    @Test
    void groupsThatShareAMomentAreOrderedAndCutByKey() {
        like(ann, "a", 1);
        like(ann, "b", 1);
        like(ann, "c", 1);

        List<UserNotificationRepository.GroupRow> all = notifications.findGroups(me.getId(), FIRST_PAGE, "", 10);
        long micros = all.get(0).getLastAtMicros();

        assertEquals(List.of("c", "b", "a"), all.stream().map(UserNotificationRepository.GroupRow::getGroupKey).toList());
        assertEquals(List.of("b", "a"), groupKeys(micros, "c", 10), "same moment: only keys below the cursor key follow");
    }

    @Test
    void onlyTheRecipientsOwnNotificationsAreListed() {
        like(ann, "mine", 1);
        UserNotificationEntity others = notification(ann, "someone-elses", myPost, null, 2, null);
        others.setRecipientId(ben.getId());
        em.persistAndFlush(others);
        em.clear();

        assertEquals(List.of("mine"), groupKeys(FIRST_PAGE, "", 10));
        assertEquals(1, notifications.countUnreadGroups(me.getId()));
    }

    // ------------------------------------------------------------------ what is hidden

    @Test
    void notificationsFromBannedDeletedOrBlockedActorsAreHiddenEitherWay() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity gone = data.deletedUser("gone_one");
        UserEntity blockedByMe = data.user("blockedbyme");
        UserEntity blockingMe = data.user("blockingme");
        data.block(me, blockedByMe);
        data.block(blockingMe, me);
        like(ann, "visible", 1);
        like(banned, "banned", 2);
        like(gone, "gone", 3);
        like(blockedByMe, "blocked-by-me", 4);
        like(blockingMe, "blocking-me", 5);

        assertEquals(List.of("visible"), groupKeys(FIRST_PAGE, "", 10));
        assertEquals(1, notifications.countUnreadGroups(me.getId()));
    }

    @Test
    void notificationsAboutADeletedOrTakenDownPostOrCommentAreHiddenAndComeBackWhenRestored() {
        PostEntity deleted = data.deletedPost(me, "deleted");
        PostEntity taken = data.takenDownPost(me, "taken down");
        like(ann, "live-post", 1);
        notification(ann, "deleted-post", deleted, null, 2, null);
        notification(ann, "taken-post", taken, null, 3, null);
        CommentEntity comment = em.persistAndFlush(CommentEntity.builder().user(ben).post(myPost).content("hi").build());
        notification(ben, "live-comment", myPost, comment.getId(), 4, null);
        comment.setModerationStatus(ModerationStatus.TAKEN_DOWN);
        em.persistAndFlush(comment);

        assertEquals(List.of("live-post"), groupKeys(FIRST_PAGE, "", 10));

        comment.setModerationStatus(ModerationStatus.ACTIVE);
        em.persistAndFlush(comment);
        assertEquals(List.of("live-comment", "live-post"), groupKeys(FIRST_PAGE, "", 10), "the hidden row was kept, not deleted");
    }

    // ------------------------------------------------------------------ unread count and marking

    @Test
    void theBadgeCountsEntriesWithAnUnreadRowNotRows() {
        like(ann, "g1", 1);
        like(ben, "g1", 2);
        notification(ann, "g2", myPost, null, 3, base);
        like(ann, "g3", 4);

        assertEquals(2, notifications.countUnreadGroups(me.getId()));
    }

    @Test
    void markingEverythingReadChangesOnlyTheUnreadRowsOfTheRecipient() {
        like(ann, "g1", 1);
        like(ben, "g2", 2);
        UserNotificationEntity others = notification(ann, "other", myPost, null, 3, null);
        others.setRecipientId(ben.getId());
        em.persistAndFlush(others);

        assertEquals(2, notifications.markAllRead(me.getId(), base.plusSeconds(3600)));
        assertEquals(0, notifications.markAllRead(me.getId(), base.plusSeconds(7200)), "nothing is left to mark");
        em.clear();

        assertEquals(0, notifications.countUnreadGroups(me.getId()));
        assertNull(notifications.findById(others.getId()).orElseThrow().getReadAt(), "someone else's inbox is untouched");
    }

    @Test
    void markingOneGroupReadLeavesTheOthersUnread() {
        like(ann, "g1", 1);
        like(ben, "g1", 2);
        like(ann, "g2", 3);

        assertEquals(2, notifications.markGroupRead(me.getId(), "g1", base.plusSeconds(3600)));
        em.clear();

        assertEquals(1, notifications.countUnreadGroups(me.getId()));
    }

    // ------------------------------------------------------------------ housekeeping

    @Test
    void aDedupKeyIsKnownUntilItsRowIsDeleted() {
        UserNotificationEntity row = like(ann, "g1", 1);

        assertTrue(notifications.existsByDedupKey(row.getDedupKey()));
        assertEquals(1, notifications.deleteByDedupKey(row.getDedupKey()));
        assertFalse(notifications.existsByDedupKey(row.getDedupKey()));
        assertEquals(0, notifications.deleteByDedupKey(row.getDedupKey()));
    }

    @Test
    void rowsOlderThanTheCutoffAreDeleted() {
        UserNotificationEntity old = like(ann, "old", 1);
        UserNotificationEntity recent = like(ann, "recent", 600);

        assertEquals(1, notifications.deleteOlderThan(base.plusSeconds(3600)));
        em.clear();

        assertTrue(notifications.findById(old.getId()).isEmpty());
        assertTrue(notifications.findById(recent.getId()).isPresent());
    }

    @Test
    void rowsAreLoadedWithTheirActorInOneQuery() {
        UserNotificationEntity a = like(ann, "g1", 1);
        UserNotificationEntity b = like(ben, "g2", 2);
        em.clear();

        List<UserNotificationEntity> loaded = notifications.findWithActorByIdIn(List.of(a.getId(), b.getId()));

        assertEquals(2, loaded.size());
        assertNotNull(loaded.get(0).getActor().getUsername());
    }
}
