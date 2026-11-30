package com.rizkysiregar.narrativ.engagement.entity;

import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import com.rizkysiregar.narrativ.post.ModerationStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "comments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CommentEntity {
    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne
    @JoinColumn(name = "post_id", nullable = false)
    private PostEntity post;

    @ManyToOne
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @ManyToOne
    @JoinColumn(name = "parent_id")
    private CommentEntity parent;

    // the comment this one answers; for a reply to a reply this differs from parent (always the top-level comment)
    @ManyToOne
    @JoinColumn(name = "reply_to_comment_id")
    private CommentEntity replyTo;

    @Column(nullable = false)
    private String content;

    // the words of the post's caption this top-level comment answers, null for a plain comment
    @Column(name = "quote_text", length = 300)
    private String quoteText;

    @Column(nullable = false)
    @CreationTimestamp
    private LocalDateTime createdAt;

    // admin moderation, independent of the owner's own delete
    @Enumerated(EnumType.STRING)
    @Column(name = "moderation_status", nullable = false, length = 20)
    @Builder.Default
    private ModerationStatus moderationStatus = ModerationStatus.ACTIVE;

    @Column(name = "moderated_at")
    private Instant moderatedAt;

    @Column(name = "moderated_by")
    private UUID moderatedBy;

    @Column(name = "moderation_reason", length = 500)
    private String moderationReason;
}
