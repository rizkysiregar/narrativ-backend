package com.rizkysiregar.narrativ.moderation.internal;

public record AdminCommentSearchRequest(
        String postId,
        String authorId,
        String moderationStatus,
        String keyword
) {}
