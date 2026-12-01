package com.rizkysiregar.narrativ.notification.internal;

public enum BroadcastStatus {
    /** Saved and waiting for the background sender (audience broadcasts only). */
    QUEUED,
    /** The sender picked it up and is pushing to the devices. */
    SENDING,
    /** Every device (or the FCM topic) accepted it. */
    SENT,
    /** Some devices accepted it and some failed. */
    PARTIAL,
    FAILED
}
