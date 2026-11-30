package com.rizkysiregar.narrativ.engagement.events;

import java.util.UUID;

/** A like was removed. Published inside the transaction of the unlike; the notification module drops its inbox row. */
public record PostUnliked(UUID postId, UUID likerId) {
}
