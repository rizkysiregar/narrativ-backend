package com.rizkysiregar.narrativ.engagement.internal;

import com.rizkysiregar.narrativ.engagement.internal.PostLikeCountDTO;
import com.rizkysiregar.narrativ.common.util.Operation;

import java.util.UUID;

public interface LikeDislikeService {
    Operation likePost(UUID postId, UUID userId);
    Operation dislikePost(UUID postId, UUID userId);
    PostLikeCountDTO getLikePostCount(UUID postId);
}
