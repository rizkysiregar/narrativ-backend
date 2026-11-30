package com.rizkysiregar.narrativ.messaging.event;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** An admin broadcast was saved as QUEUED; the consumer pushes it to the devices. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BroadcastRequestedEvent {
    private UUID broadcastId;
}
