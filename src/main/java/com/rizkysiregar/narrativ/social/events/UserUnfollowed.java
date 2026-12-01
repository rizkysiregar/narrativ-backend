package com.rizkysiregar.narrativ.social.events;

import java.util.UUID;

/** A follow was removed. Published inside the transaction of the unfollow; the notification module drops its inbox row. */
public record UserUnfollowed(UUID followerId, UUID followedId) {
}
