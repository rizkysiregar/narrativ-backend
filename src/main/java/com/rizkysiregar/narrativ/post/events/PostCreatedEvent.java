package com.rizkysiregar.narrativ.post.events;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PostCreatedEvent {
    private UUID postId;
    private UUID authorId;
    private String username;
    private String caption;
    private int mediaCount;
    private LocalDateTime createdAt;
}
