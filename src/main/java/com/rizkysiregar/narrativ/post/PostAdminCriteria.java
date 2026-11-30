package com.rizkysiregar.narrativ.post;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The filters of the admin post list, already parsed and validated by the caller; a null field is not filtered on.
 * {@code createdFrom} is inclusive, {@code createdBefore} exclusive.
 */
public record PostAdminCriteria(UUID authorId, MediaType mediaType, Boolean hasMedia, ModerationStatus moderationStatus,
                                Boolean deleted, String keyword, LocalDateTime createdFrom, LocalDateTime createdBefore) {
}
