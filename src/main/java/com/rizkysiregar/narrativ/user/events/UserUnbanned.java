package com.rizkysiregar.narrativ.user.events;

import java.util.UUID;

/** An admin lifted the ban of the user. Published inside the transaction of the unban; listeners run synchronously in it (D4). */
public record UserUnbanned(UUID userId) {
}
