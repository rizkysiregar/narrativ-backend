package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.support.RepositoryTestData;
import com.rizkysiregar.narrativ.support.PostgresRepositoryTest;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.social.internal.FollowUserResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FollowRepositoryTest extends PostgresRepositoryTest {

    @Autowired
    private FollowRepository followRepository;
    @Autowired
    private TestEntityManager em;

    private RepositoryTestData data;
    private UserEntity me;
    private UserEntity target;

    @BeforeEach
    void setUp() {
        data = new RepositoryTestData(em);
        me = data.user("myself");
        target = data.user("target");
    }

    private int follow(UserEntity follower, UserEntity followed) {
        return followRepository.insertIfAbsent(UUID.randomUUID(), follower.getId(), followed.getId());
    }

    // ------------------------------------------------------------------- insert and delete

    @Test
    void followingTwiceIsOneRowAndTheSecondInsertReportsNothingChanged() {
        assertEquals(1, follow(me, target));
        assertEquals(0, follow(me, target));

        assertEquals(1, followRepository.countByFollowedId(target.getId()));
    }

    @Test
    void followingIsOneWayNotMutual() {
        follow(me, target);

        assertTrue(followRepository.existsActiveFollow(me.getId(), target.getId()));
        assertFalse(followRepository.existsActiveFollow(target.getId(), me.getId()));
    }

    @Test
    void unfollowingDeletesTheRowOnceAndThenReportsNothingToDelete() {
        follow(me, target);

        assertEquals(1, followRepository.deleteByFollowerIdAndFollowedId(me.getId(), target.getId()));
        assertEquals(0, followRepository.deleteByFollowerIdAndFollowedId(me.getId(), target.getId()));
        assertFalse(followRepository.existsActiveFollow(me.getId(), target.getId()));
    }

    @Test
    void deletingAnAccountRemovesItsFollowsInBothDirections() {
        UserEntity third = data.user("third");
        follow(me, target);
        follow(target, me);
        follow(third, target);

        assertEquals(2, followRepository.deleteAllByUserId(me.getId()));
        data.clear();

        assertEquals(1, followRepository.countByFollowedId(target.getId()));
        assertEquals(0, followRepository.countByFollowerId(me.getId()));
        assertEquals(0, followRepository.countByFollowedId(me.getId()));
    }

    // ------------------------------------------------------------------- who counts as active

    @Test
    void aBannedOrDeletedUserIsNotAnActiveFollowerButIsStillInTheRawCount() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity deleted = data.deletedUser("gone");
        UserEntity active = data.user("active");
        follow(banned, target);
        follow(deleted, target);
        follow(active, target);

        assertEquals(1, followRepository.countActiveFollowers(target.getId()));
        assertEquals(3, followRepository.countByFollowedId(target.getId()));
    }

    @Test
    void aBannedOrDeletedUserIsNotCountedAsSomeoneYouFollow() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity deleted = data.deletedUser("gone");
        UserEntity active = data.user("active");
        follow(me, banned);
        follow(me, deleted);
        follow(me, active);

        assertEquals(1, followRepository.countActiveFollowing(me.getId()));
        assertEquals(3, followRepository.countByFollowerId(me.getId()));
    }

    @Test
    void aFollowOfABannedOrDeletedUserIsNotAnActiveFollow() {
        UserEntity banned = data.bannedUser("banned");
        UserEntity deleted = data.deletedUser("gone");
        follow(me, banned);
        follow(deleted, me);

        assertFalse(followRepository.existsActiveFollow(me.getId(), banned.getId()));
        assertFalse(followRepository.existsActiveFollow(deleted.getId(), me.getId()));
    }

    // ------------------------------------------------------------------- the lists

    @Test
    void theFollowersListSkipsBannedDeletedAndBlockedUsersInEitherDirection() {
        UserEntity viewer = data.user("viewer");
        UserEntity fine = data.user("fine");
        UserEntity banned = data.bannedUser("banned");
        UserEntity deleted = data.deletedUser("gone");
        UserEntity blockedByViewer = data.user("blockedbyviewer");
        UserEntity blockingViewer = data.user("blockingviewer");
        for (UserEntity follower : List.of(fine, banned, deleted, blockedByViewer, blockingViewer)) {
            follow(follower, target);
        }
        data.block(viewer, blockedByViewer);
        data.block(blockingViewer, viewer);

        Page<FollowUserResponse> page = followRepository.findActiveFollowers(target.getId(), viewer.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("fine"), page.getContent().stream().map(FollowUserResponse::username).toList());
        assertEquals(1, page.getTotalElements());
    }

    @Test
    void theFollowingListSkipsBannedDeletedAndBlockedUsersInEitherDirection() {
        UserEntity viewer = data.user("viewer");
        UserEntity fine = data.user("fine");
        UserEntity banned = data.bannedUser("banned");
        UserEntity blockedByViewer = data.user("blockedbyviewer");
        for (UserEntity followed : List.of(fine, banned, blockedByViewer)) {
            follow(me, followed);
        }
        data.block(viewer, blockedByViewer);

        Page<FollowUserResponse> page = followRepository.findActiveFollowing(me.getId(), viewer.getId(), PageRequest.of(0, 10));

        assertEquals(List.of("fine"), page.getContent().stream().map(FollowUserResponse::username).toList());
    }

    @Test
    void aBlockBetweenTheViewerAndTheOwnerOfTheListDoesNotHideTheOthers() {
        // only the pair viewer/follower matters: someone else blocking the target hides nobody from the viewer
        UserEntity viewer = data.user("viewer");
        UserEntity fine = data.user("fine");
        follow(fine, target);
        data.block(target, fine);

        Page<FollowUserResponse> page = followRepository.findActiveFollowers(target.getId(), viewer.getId(), PageRequest.of(0, 10));

        assertEquals(1, page.getTotalElements());
    }

    @Test
    void theListsArePagedInStableOrderOfUserId() {
        UserEntity viewer = data.user("viewer");
        for (int i = 0; i < 5; i++) {
            follow(data.user("follower" + i), target);
        }

        Page<FollowUserResponse> first = followRepository.findActiveFollowers(target.getId(), viewer.getId(), PageRequest.of(0, 2));
        Page<FollowUserResponse> second = followRepository.findActiveFollowers(target.getId(), viewer.getId(), PageRequest.of(1, 2));
        Page<FollowUserResponse> third = followRepository.findActiveFollowers(target.getId(), viewer.getId(), PageRequest.of(2, 2));

        assertEquals(5, first.getTotalElements());
        assertEquals(3, first.getTotalPages());
        assertEquals(List.of(2, 2, 1), List.of(first.getContent().size(), second.getContent().size(), third.getContent().size()));
        List<UUID> ids = java.util.stream.Stream.of(first, second, third)
                .flatMap(page -> page.getContent().stream()).map(FollowUserResponse::id).toList();
        // every user exactly once, and in ascending id order across the pages
        assertEquals(ids.stream().sorted(Comparator.comparing(UUID::toString)).toList(), ids);
        assertEquals(5, ids.stream().distinct().count());
    }

    // ------------------------------------------------------------------- id lookups

    @Test
    void ofTheGivenUsersOnlyTheOnesTheFollowerFollowsAreReturned() {
        UserEntity a = data.user("alpha");
        UserEntity b = data.user("bravo");
        follow(me, a);

        assertEquals(List.of(a.getId()), followRepository.findFollowedIdsAmong(me.getId(), List.of(a.getId(), b.getId())));
    }

    @Test
    void followerIdsAreWalkedInIdOrderAndOnlyActiveOnesAreIncluded() {
        UserEntity banned = data.bannedUser("banned");
        follow(banned, target);
        List<UserEntity> followers = List.of(data.user("fol_one"), data.user("fol_two"), data.user("fol_three"));
        followers.forEach(follower -> follow(follower, target));
        List<UUID> expected = followers.stream().map(UserEntity::getId).sorted(Comparator.comparing(UUID::toString)).toList();

        List<UUID> firstTwo = followRepository.findActiveFollowerIdsByFollowedId(target.getId(), PageRequest.of(0, 2));
        List<UUID> rest = followRepository.findActiveFollowerIdsByFollowedIdAfter(target.getId(), firstTwo.get(1), PageRequest.of(0, 10));

        // the first page is the two smallest ids, the keyset continuation is what is left, and the banned one is never there
        assertEquals(expected.subList(0, 2), firstTwo);
        assertEquals(expected.subList(2, 3), rest);
    }
}
