package com.rizkysiregar.narrativ.user.events;

import java.util.UUID;

/** An admin banned the user. Published inside the transaction of the ban; listeners run synchronously in it (D4). */
public record UserBanned(UUID userId, UUID adminId) {
}
