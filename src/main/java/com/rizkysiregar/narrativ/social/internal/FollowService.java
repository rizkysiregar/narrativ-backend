package com.rizkysiregar.narrativ.social.internal;

import com.rizkysiregar.narrativ.social.internal.FollowStatusResponse;
import com.rizkysiregar.narrativ.social.internal.FollowUserResponse;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.common.util.Operation;
import java.util.UUID;

public interface FollowService {
    Operation follow(UUID userId, UUID requesterId);

    Operation unfollow(UUID userId, UUID requesterId);

    PaginatedResponse<FollowUserResponse> getFollowers(UUID userId, UUID requesterId, int page, int size);

    PaginatedResponse<FollowUserResponse> getFollowing(UUID userId, UUID requesterId, int page, int size);

    FollowStatusResponse getFollowStatus(UUID userId, UUID requesterId);
}
