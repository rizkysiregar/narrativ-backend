package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.constant.Constants;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastDTO;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.notification.internal.BroadcastEventPublisher;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.BroadcastNotificationRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Push notifications an admin sends to an FCM topic, with a history of every attempt. The call to Firebase is
 * made outside of any database transaction: the history row and the audit entry are written afterwards, in one
 * transaction of their own, and also when Firebase refused the message.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AdminBroadcastService {

    static final Duration SEND_TIMEOUT = Duration.ofSeconds(15);
    private static final int ERROR_MAX = 500;

    private final FirebaseNotificationService firebaseNotificationService;
    private final NotificationBroadcastRepository broadcastRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final TransactionTemplate transactionTemplate;
    private final BroadcastEventPublisher eventPublisher;

    /**
     * Audience broadcasts (and the old topic "global") are saved as QUEUED and pushed in the background to the
     * devices in user_device; any other topic is still sent to FCM at once. */
    public NotificationBroadcastEntity broadcast(BroadcastNotificationRequest request, UUID adminId) {
        BroadcastAudience audience = audienceOf(request);
        if (audience != null) {
            return queue(request, audience, adminId);
        }
        return sendToTopic(request, adminId);
    }

    static BroadcastAudience audienceOf(BroadcastNotificationRequest request) {
        if (request.getAudience() != null) {
            return request.getAudience();
        }
        if (request.getTopic() == null || request.getTopic().isBlank()) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
        return Constants.FIREBASE_TOPIC_GLOBAL.equals(request.getTopic().trim()) ? BroadcastAudience.ALL : null;
    }

    private NotificationBroadcastEntity queue(BroadcastNotificationRequest request, BroadcastAudience audience, UUID adminId) {
        NotificationBroadcastEntity saved = transactionTemplate.execute(transaction -> {
            NotificationBroadcastEntity entity = broadcastRepository.save(NotificationBroadcastEntity.builder()
                    .adminId(adminId)
                    .topic("audience:" + audience.name())
                    .audience(audience)
                    .title(request.getTitle())
                    .body(request.getBody())
                    .status(BroadcastStatus.QUEUED)
                    .build());
            auditLogService.record(AdminAuditAction.BROADCAST_SEND, AuditTargetType.BROADCAST, entity.getId().toString(),
                    null, AuditLogService.metadata("audience", audience.name(), "title", request.getTitle(),
                            "status", BroadcastStatus.QUEUED.name()));
            return entity;
        });
        try {
            eventPublisher.publish(saved.getId());
        } catch (Exception e) {
            log.error("ADMIN.BROADCAST.QUEUE.FAILED broadcastId={} reason={}", saved.getId(), e.getMessage());
            transactionTemplate.executeWithoutResult(transaction -> {
                saved.setStatus(BroadcastStatus.FAILED);
                saved.setError(truncate(e.getMessage()));
                broadcastRepository.save(saved);
            });
            throw new BusinessException(GlobalMessage.BROADCAST_FAILED, HttpStatus.BAD_GATEWAY);
        }
        return saved;
    }

    /** @return the Firebase answer, which the old /notifications/broadcast endpoint returns as it always did */
    private NotificationBroadcastEntity sendToTopic(BroadcastNotificationRequest request, UUID adminId) {
        String response;
        try {
            response = firebaseNotificationService
                    .sendNotificationToTopic(request.getTopic(), request.getTitle(), request.getBody())
                    .block(SEND_TIMEOUT);
        } catch (Exception e) {
            log.error("ADMIN.BROADCAST.FAILED topic={} reason={}", request.getTopic(), e.getMessage());
            record(adminId, request, BroadcastStatus.FAILED, null, truncate(e.getMessage()));
            throw new BusinessException(GlobalMessage.BROADCAST_FAILED, HttpStatus.BAD_GATEWAY);
        }
        return record(adminId, request, BroadcastStatus.SENT, response == null ? "" : response, null);
    }

    @Transactional(readOnly = true)
    public AdminBroadcastDTO toDto(NotificationBroadcastEntity entity) {
        return AdminBroadcastDTO.from(entity, userRepository.findById(entity.getAdminId()).map(UserEntity::getUsername).orElse(null));
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<AdminBroadcastDTO> search(BroadcastStatus status, String topic, UUID adminId,
                                                       LocalDate createdFrom, LocalDate createdTo, Pageable pageable) {
        if (createdFrom != null && createdTo != null && createdFrom.isAfter(createdTo)) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }
        Instant from = createdFrom == null ? null : createdFrom.atStartOfDay(Constants.ADMIN_ZONE).toInstant();
        Instant before = createdTo == null ? null : createdTo.plusDays(1).atStartOfDay(Constants.ADMIN_ZONE).toInstant();

        Page<NotificationBroadcastEntity> page = broadcastRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (topic != null && !topic.isBlank()) {
                predicates.add(cb.equal(root.get("topic"), topic.trim()));
            }
            if (adminId != null) {
                predicates.add(cb.equal(root.get("adminId"), adminId));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (before != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), before));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);

        Set<UUID> adminIds = page.getContent().stream().map(NotificationBroadcastEntity::getAdminId).collect(Collectors.toSet());
        Map<UUID, String> usernames = new HashMap<>();
        userRepository.findAllById(adminIds).forEach(user -> usernames.put(user.getId(), user.getUsername()));

        return new PaginatedResponse<>(
                page.getContent().stream().map(entity -> AdminBroadcastDTO.from(entity, usernames.get(entity.getAdminId()))).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages(), page.isLast());
    }

    private NotificationBroadcastEntity record(UUID adminId, BroadcastNotificationRequest request,
                                               BroadcastStatus status, String fcmResponse, String error) {
        return transactionTemplate.execute(transaction -> {
            NotificationBroadcastEntity saved = broadcastRepository.save(NotificationBroadcastEntity.builder()
                    .adminId(adminId)
                    .topic(request.getTopic())
                    .title(request.getTitle())
                    .body(request.getBody())
                    .status(status)
                    .fcmResponse(fcmResponse)
                    .error(error)
                    .build());
            auditLogService.record(AdminAuditAction.BROADCAST_SEND, AuditTargetType.BROADCAST, saved.getId().toString(),
                    null, AuditLogService.metadata("topic", request.getTopic(), "title", request.getTitle(), "status", status.name()));
            return saved;
        });
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > ERROR_MAX ? message.substring(0, ERROR_MAX) : message;
    }
}
