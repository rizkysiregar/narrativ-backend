package com.rizkysiregar.narrativ.social.events;

import java.util.UUID;

/** A block between two users was added or removed. Published after the change; the chat freezes or unfreezes their chat. */
public record BlockChanged(UUID userA, UUID userB) {
}
