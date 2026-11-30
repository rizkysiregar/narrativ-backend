package com.rizkysiregar.narrativ.social.events;

import java.util.UUID;

/** A follow was really added (an existing one publishes nothing). The notification module tells the followed user. */
public record UserFollowed(UUID followerId, String followerUsername, UUID followedId) {
}
