package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastDTO;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.support.SpecificationProbe;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.notification.internal.BroadcastEventPublisher;
import com.rizkysiregar.narrativ.notification.internal.BroadcastAudience;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.BroadcastNotificationRequest;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.notification.FirebaseNotificationService;
import org.junit.jupiter.api.BeforeEach;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBroadcastServiceTest {

    @Mock
    private FirebaseNotificationService firebaseNotificationService;
    @Mock
    private NotificationBroadcastRepository broadcastRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private BroadcastEventPublisher eventPublisher;

    private AdminBroadcastService service;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setUp() {
        service = new AdminBroadcastService(firebaseNotificationService, broadcastRepository, userRepository, auditLogService, transactionTemplate, eventPublisher);
        // run the transaction callback straight away, there is no database here
        org.mockito.Mockito.lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback) invocation.getArgument(0)).doInTransaction(null));
        org.mockito.Mockito.lenient().doAnswer(invocation -> {
            ((java.util.function.Consumer) invocation.getArgument(0)).accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        org.mockito.Mockito.lenient().when(broadcastRepository.save(any(NotificationBroadcastEntity.class))).thenAnswer(invocation -> {
            NotificationBroadcastEntity saved = invocation.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });
    }

    private BroadcastNotificationRequest request() {
        BroadcastNotificationRequest request = new BroadcastNotificationRequest();
        request.setTopic("promo");
        request.setTitle("Halo semua");
        request.setBody("Ada fitur baru");
        return request;
    }

    @Test
    @SuppressWarnings("unchecked")
    void broadcast_sendsFirstThenRecordsTheHistoryAndTheAudit() {
        when(firebaseNotificationService.sendNotificationToTopic("promo", "Halo semua", "Ada fitur baru"))
                .thenReturn(Mono.just("{\"name\":\"projects/narrativ/messages/1\"}"));

        NotificationBroadcastEntity result = service.broadcast(request(), adminId);

        assertEquals(BroadcastStatus.SENT, result.getStatus());
        assertEquals("{\"name\":\"projects/narrativ/messages/1\"}", result.getFcmResponse());
        assertEquals(adminId, result.getAdminId());
        assertEquals("promo", result.getTopic());
        assertNull(result.getError());
        InOrder order = inOrder(firebaseNotificationService, broadcastRepository, auditLogService);
        order.verify(firebaseNotificationService).sendNotificationToTopic("promo", "Halo semua", "Ada fitur baru");
        order.verify(broadcastRepository).save(any(NotificationBroadcastEntity.class));
        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        order.verify(auditLogService).record(eq(AdminAuditAction.BROADCAST_SEND), eq(AuditTargetType.BROADCAST),
                eq(result.getId().toString()), isNull(), metadata.capture());
        assertEquals("SENT", metadata.getValue().get("status"));
        assertEquals("promo", metadata.getValue().get("topic"));
        assertEquals("Halo semua", metadata.getValue().get("title"));
    }

    @Test
    void broadcast_anEmptyAnswerFromFirebaseIsStillASentMessage() {
        when(firebaseNotificationService.sendNotificationToTopic(any(), any(), any())).thenReturn(Mono.empty());

        NotificationBroadcastEntity result = service.broadcast(request(), adminId);

        assertEquals(BroadcastStatus.SENT, result.getStatus());
        assertEquals("", result.getFcmResponse());
    }

    @Test
    @SuppressWarnings("unchecked")
    void broadcast_whenFirebaseRefusesItIsStillRecordedAndTheAdminGets502() {
        String longError = "x".repeat(900);
        when(firebaseNotificationService.sendNotificationToTopic(any(), any(), any()))
                .thenReturn(Mono.error(new RuntimeException(longError)));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.broadcast(request(), adminId));

        assertEquals(GlobalMessage.BROADCAST_FAILED.getMessage(), exception.getMessage());
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getHttpStatus());
        ArgumentCaptor<NotificationBroadcastEntity> saved = ArgumentCaptor.forClass(NotificationBroadcastEntity.class);
        verify(broadcastRepository).save(saved.capture());
        assertEquals(BroadcastStatus.FAILED, saved.getValue().getStatus());
        assertEquals(500, saved.getValue().getError().length());
        assertNull(saved.getValue().getFcmResponse());
        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq(AdminAuditAction.BROADCAST_SEND), eq(AuditTargetType.BROADCAST), any(), isNull(), metadata.capture());
        assertEquals("FAILED", metadata.getValue().get("status"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void broadcast_aFailureWithoutAMessageIsRecordedWithoutAnError() {
        when(firebaseNotificationService.sendNotificationToTopic(any(), any(), any()))
                .thenReturn(Mono.error(new RuntimeException()));

        assertThrows(BusinessException.class, () -> service.broadcast(request(), adminId));

        ArgumentCaptor<NotificationBroadcastEntity> saved = ArgumentCaptor.forClass(NotificationBroadcastEntity.class);
        verify(broadcastRepository).save(saved.capture());
        assertEquals(BroadcastStatus.FAILED, saved.getValue().getStatus());
        assertNull(saved.getValue().getError());
    }

    @Test
    @SuppressWarnings("unchecked")
    void broadcast_anAudienceIsQueuedAndPublishedAfterTheCommitWithoutCallingFirebase() {
        BroadcastNotificationRequest request = request();
        request.setTopic(null);
        request.setAudience(BroadcastAudience.ANDROID);

        NotificationBroadcastEntity result = service.broadcast(request, adminId);

        assertEquals(BroadcastStatus.QUEUED, result.getStatus());
        assertEquals(BroadcastAudience.ANDROID, result.getAudience());
        assertEquals("audience:ANDROID", result.getTopic());
        InOrder order = inOrder(broadcastRepository, auditLogService, eventPublisher);
        order.verify(broadcastRepository).save(any(NotificationBroadcastEntity.class));
        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        order.verify(auditLogService).record(eq(AdminAuditAction.BROADCAST_SEND), eq(AuditTargetType.BROADCAST),
                eq(result.getId().toString()), isNull(), metadata.capture());
        order.verify(eventPublisher).publish(result.getId());
        assertEquals("QUEUED", metadata.getValue().get("status"));
        assertEquals("ANDROID", metadata.getValue().get("audience"));
        verifyNoInteractions(firebaseNotificationService);
    }

    @Test
    void broadcast_theOldTopicGlobalNowMeansEverybodyAndGoesThroughTheDevices() {
        BroadcastNotificationRequest request = request();
        request.setTopic("global");

        NotificationBroadcastEntity result = service.broadcast(request, adminId);

        assertEquals(BroadcastAudience.ALL, result.getAudience());
        assertEquals(BroadcastStatus.QUEUED, result.getStatus());
        verify(eventPublisher).publish(result.getId());
        verifyNoInteractions(firebaseNotificationService);
    }

    @Test
    void broadcast_withoutAudienceAndTopicIsABadRequest() {
        BroadcastNotificationRequest request = request();
        request.setTopic(" ");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.broadcast(request, adminId));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getHttpStatus());
        verifyNoInteractions(broadcastRepository, eventPublisher, firebaseNotificationService);
    }

    @Test
    void broadcast_whenTheQueueIsDownTheRowIsMarkedFailedAndTheAdminGets502() {
        BroadcastNotificationRequest request = request();
        request.setAudience(BroadcastAudience.ALL);
        org.mockito.Mockito.doThrow(new IllegalStateException("broker down")).when(eventPublisher).publish(any());

        BusinessException exception = assertThrows(BusinessException.class, () -> service.broadcast(request, adminId));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getHttpStatus());
        ArgumentCaptor<NotificationBroadcastEntity> saved = ArgumentCaptor.forClass(NotificationBroadcastEntity.class);
        verify(broadcastRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertEquals(BroadcastStatus.FAILED, saved.getValue().getStatus());
        assertEquals("broker down", saved.getValue().getError());
    }

    @SuppressWarnings("unchecked")
    private Specification<NotificationBroadcastEntity> searchedSpecification(
            BroadcastStatus status, String topic, UUID byAdmin, LocalDate from, LocalDate to) {
        when(broadcastRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.<NotificationBroadcastEntity>of(), PageRequest.of(0, 10), 0));
        service.search(status, topic, byAdmin, from, to, PageRequest.of(0, 10));
        ArgumentCaptor<Specification<NotificationBroadcastEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(broadcastRepository).findAll(spec.capture(), any(Pageable.class));
        return spec.getValue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void search_listsTheBroadcastsWithTheUsernameOfTheirAdmin() {
        NotificationBroadcastEntity sent = NotificationBroadcastEntity.builder().id(UUID.randomUUID()).adminId(adminId)
                .topic("global").title("t").body("b").status(BroadcastStatus.SENT).createdAt(Instant.now()).build();
        UserEntity admin = new UserEntity();
        admin.setId(adminId);
        admin.setUsername("boss");
        when(broadcastRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(sent), PageRequest.of(0, 1), 4));
        when(userRepository.findAllById(Set.of(adminId))).thenReturn(List.of(admin));

        PaginatedResponse<AdminBroadcastDTO> result = service.search(null, null, null, null, null, PageRequest.of(0, 1));

        assertEquals(1, result.getContent().size());
        assertEquals("boss", result.getContent().get(0).adminUsername());
        assertEquals(4, result.getTotalElements());
        assertEquals(4, result.getTotalPages());
    }

    @Test
    void search_withoutFiltersAddsNoCondition() {
        Specification<NotificationBroadcastEntity> specification = searchedSpecification(null, "  ", null, null, null);
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        assertEquals(0, SpecificationProbe.conditionsOf(specification, cb).length);
    }

    @Test
    void search_everyFilterBecomesOneCondition() {
        UUID byAdmin = UUID.randomUUID();
        Specification<NotificationBroadcastEntity> specification = searchedSpecification(
                BroadcastStatus.FAILED, " global ", byAdmin, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7));
        CriteriaBuilder cb = SpecificationProbe.criteriaBuilder();

        assertEquals(5, SpecificationProbe.conditionsOf(specification, cb).length);
        verify(cb).equal(any(), eq(BroadcastStatus.FAILED));
        verify(cb).equal(any(), eq("global"));
        verify(cb).equal(any(), eq(byAdmin));
        // whole admin days (UTC+7): from the start of the first up to the start of the day after the last
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(Instant.parse("2026-10-31T17:00:00Z")));
        verify(cb).lessThan(any(Expression.class), eq(Instant.parse("2026-11-07T17:00:00Z")));
    }

    @Test
    void toDto_carriesTheUsernameOfTheAdmin() {
        UserEntity admin = new UserEntity();
        admin.setId(adminId);
        admin.setUsername("admin1");
        when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
        NotificationBroadcastEntity entity = NotificationBroadcastEntity.builder().id(UUID.randomUUID()).adminId(adminId)
                .topic("global").title("t").body("b").status(BroadcastStatus.SENT).createdAt(Instant.now()).build();

        AdminBroadcastDTO dto = service.toDto(entity);

        assertEquals("admin1", dto.adminUsername());
        assertEquals(BroadcastStatus.SENT, dto.status());
    }

    @Test
    void search_aBackwardsDateRangeIsABadRequest() {
        BusinessException exception = assertThrows(BusinessException.class, () -> service.search(
                null, null, null, LocalDate.of(2026, 11, 8), LocalDate.of(2026, 11, 7), PageRequest.of(0, 20)));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getHttpStatus());
        verify(broadcastRepository, never()).findAll(any(org.springframework.data.jpa.domain.Specification.class), any(org.springframework.data.domain.Pageable.class));
        verifyNoInteractions(userRepository);
    }
}
