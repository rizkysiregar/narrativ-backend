package com.rizkysiregar.narrativ.engagement;

import com.rizkysiregar.narrativ.post.ModerationStatus;

import java.util.UUID;

/** The filters of the admin comment list, already parsed and validated by the caller; a null field is not filtered on. */
public record CommentAdminCriteria(UUID postId, UUID authorId, ModerationStatus moderationStatus, String keyword) {
}
