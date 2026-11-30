package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.social.BlockQueries;
import com.rizkysiregar.narrativ.social.FollowQueries;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/** The social module's read API on top of its repositories. */
@Service
@RequiredArgsConstructor
class SocialQueriesImpl implements BlockQueries, FollowQueries {

    private final UserBlockRepository userBlockRepository;
    private final FollowRepository followRepository;

    @Override
    public boolean existsBetween(UUID a, UUID b) {
        return userBlockRepository.existsBetween(a, b);
    }

    @Override
    public List<UUID> findRelatedUserIds(UUID userId) {
        return userBlockRepository.findRelatedUserIds(userId);
    }

    @Override
    public boolean existsActiveFollow(UUID followerId, UUID followedId) {
        return followRepository.existsActiveFollow(followerId, followedId);
    }

    @Override
    public List<UUID> findActiveFollowerIdsByFollowedId(UUID followedId, Pageable pageable) {
        return followRepository.findActiveFollowerIdsByFollowedId(followedId, pageable);
    }

    @Override
    public List<UUID> findActiveFollowerIdsByFollowedIdAfter(UUID followedId, UUID afterFollowerId, Pageable pageable) {
        return followRepository.findActiveFollowerIdsByFollowedIdAfter(followedId, afterFollowerId, pageable);
    }

    @Override
    public List<UUID> findFollowedIdsAmong(UUID followerId, List<UUID> userIds) {
        return followRepository.findFollowedIdsAmong(followerId, userIds);
    }

    @Override
    public long countByFollowedId(UUID followedId) {
        return followRepository.countByFollowedId(followedId);
    }

    @Override
    public long countByFollowerId(UUID followerId) {
        return followRepository.countByFollowerId(followerId);
    }
}
