package com.rizkysiregar.narrativ.post;

import java.util.UUID;

/** A post and the user who wrote it. */
public record PostAuthorRef(UUID postId, UUID authorId) {
}
