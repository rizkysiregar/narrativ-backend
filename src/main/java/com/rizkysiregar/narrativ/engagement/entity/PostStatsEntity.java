package com.rizkysiregar.narrativ.engagement.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

/**
 * The counters the ranked feeds score from, one row per post. Read only here (the ranking joins it): the numbers are
 * written by the Kafka projector with SQL, never through this entity. A post without a row has no engagement yet.
 */
@Entity
@Immutable
@Table(name = "post_stats")
@Getter
@NoArgsConstructor
public class PostStatsEntity {

    @Id
    @Column(name = "post_id")
    private UUID postId;

    // likes and comments by somebody else than the post author
    @Column(name = "like_count", nullable = false)
    private long likeCount;

    @Column(name = "comment_count", nullable = false)
    private long commentCount;

    @Column(name = "open_report_count", nullable = false)
    private long openReportCount;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
