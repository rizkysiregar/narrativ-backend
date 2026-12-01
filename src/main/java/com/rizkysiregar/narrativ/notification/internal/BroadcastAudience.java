package com.rizkysiregar.narrativ.notification.internal;

import java.util.List;

/** Who an admin broadcast goes to: the active devices of active users, by platform. */
public enum BroadcastAudience {
    ALL(List.of("ANDROID", "IOS", "WEB")),
    ANDROID(List.of("ANDROID")),
    WEB(List.of("WEB"));

    private final List<String> platforms;

    BroadcastAudience(List<String> platforms) {
        this.platforms = platforms;
    }

    public List<String> platforms() {
        return platforms;
    }
}
