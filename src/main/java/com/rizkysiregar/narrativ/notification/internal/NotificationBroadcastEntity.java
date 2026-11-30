package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/** One push notification an admin sent (or tried to send) to an audience or an FCM topic. */
@Entity
@Table(name = "notification_broadcast")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NotificationBroadcastEntity {

    @Id
    @GeneratedValue
    @UuidGenerator
    private UUID id;

    @Column(name = "admin_id", nullable = false, updatable = false)
    private UUID adminId;

    /** The FCM topic of a legacy topic broadcast; {@code audience:ALL} and the like for an audience broadcast. */
    @Column(nullable = false, updatable = false, length = 100)
    private String topic;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 10)
    private BroadcastAudience audience;

    @Column(nullable = false, updatable = false, length = 100)
    private String title;

    @Column(nullable = false, updatable = false, length = 500)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private BroadcastStatus status;

    @Column(name = "fcm_response", columnDefinition = "TEXT")
    private String fcmResponse;

    @Column(length = 500)
    private String error;

    @Builder.Default
    @Column(name = "sent_count", nullable = false)
    private int sentCount = 0;

    @Builder.Default
    @Column(name = "invalidated_count", nullable = false)
    private int invalidatedCount = 0;

    @Builder.Default
    @Column(name = "failed_count", nullable = false)
    private int failedCount = 0;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
