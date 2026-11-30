package com.rizkysiregar.narrativ.notification.internal;

/** What an inbox notification is about; the names are the push "type" values the app already knows. */
public enum NotificationType {
    POST_LIKED,
    POST_COMMENTED,
    COMMENT_REPLIED,
    FOLLOWED,
    COMMENT_PINNED
}
