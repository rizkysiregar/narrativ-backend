package com.rizkysiregar.narrativ.notification.internal;

import com.rizkysiregar.narrativ.notification.FirebaseNotificationService;
import com.rizkysiregar.narrativ.common.constant.Constants;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.notification.internal.JobExecutionLog;
import com.rizkysiregar.narrativ.notification.internal.NotificationTemplateEntity;
import com.rizkysiregar.narrativ.notification.internal.JobExecutionLogRepository;
import com.rizkysiregar.narrativ.notification.internal.NotificationTemplateRepository;
import com.rizkysiregar.narrativ.parameter.FeatureFlagService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FirebaseSchedulerServiceTest {

    private static final String JOB = "firebase_broadcast_job";

    @Mock
    private FirebaseNotificationService notificationService;
    @Mock
    private JobExecutionLogRepository jobExecutionLogRepository;
    @Mock
    private NotificationTemplateRepository notificationTemplateRepository;
    @Mock
    private FeatureFlagService featureFlagService;

    @InjectMocks
    private FirebaseSchedulerService scheduler;

    private JobExecutionLog lastRun(LocalDateTime at) {
        return new JobExecutionLog(JOB, at);
    }

    private NotificationTemplateEntity template() {
        NotificationTemplateEntity template = new NotificationTemplateEntity();
        template.setTitle("Hai");
        template.setBody("Ada yang baru");
        return template;
    }

    @BeforeEach
    void setUp() {
        // the casual push is switched on for these tests; the first one below checks that it is off by default
        org.mockito.Mockito.lenient().when(featureFlagService.isEnabled(FeatureFlagService.CASUAL_PUSH)).thenReturn(true);
        // every test starts from "the job row exists"; the one that needs it missing overrides this
        org.mockito.Mockito.lenient().when(jobExecutionLogRepository.findById(JOB))
                .thenReturn(Optional.of(lastRun(LocalDateTime.now().minusHours(9))));
    }

    @Test
    void whenTheCasualPushIsSwitchedOffNothingIsReadOrSent() {
        when(featureFlagService.isEnabled(FeatureFlagService.CASUAL_PUSH)).thenReturn(false);

        assertDoesNotThrow(scheduler::sendSchedulerNotification);

        verifyNoInteractions(notificationService, notificationTemplateRepository, jobExecutionLogRepository);
    }

    @Test
    void aMissingJobRowIsAConfigurationErrorAndNothingIsSent() {
        when(jobExecutionLogRepository.findById(JOB)).thenReturn(Optional.empty());

        BusinessException error = assertThrows(BusinessException.class, scheduler::sendSchedulerNotification);

        assertEquals(GlobalMessage.PARAMETER_NOT_FOUND.getMessage(), error.getMessage());
        assertEquals(HttpStatus.NOT_FOUND, error.getHttpStatus());
        verifyNoInteractions(notificationService, notificationTemplateRepository);
    }

    @Test
    void doesNothingWhileTheLastBroadcastIsLessThanEightHoursOld() {
        when(jobExecutionLogRepository.findById(JOB))
                .thenReturn(Optional.of(lastRun(LocalDateTime.now().minusHours(7).minusMinutes(59))));

        scheduler.sendSchedulerNotification();

        verifyNoInteractions(notificationService, notificationTemplateRepository);
        verify(jobExecutionLogRepository, never()).save(any());
    }

    @Test
    void whenDueItSendsARandomCasualTemplateToTheGlobalTopicAndRecordsTheRun() {
        LocalDateTime before = LocalDateTime.now();
        JobExecutionLog log = lastRun(before.minusHours(9));
        when(jobExecutionLogRepository.findById(JOB)).thenReturn(Optional.of(log));
        when(notificationTemplateRepository.findRandomCasual(any(Pageable.class))).thenReturn(List.of(template()));
        when(notificationService.sendNotificationToTopic(Constants.FIREBASE_TOPIC_GLOBAL, "Hai", "Ada yang baru"))
                .thenReturn(Mono.just("ok"));

        scheduler.sendSchedulerNotification();

        verify(notificationService).sendNotificationToTopic("global", "Hai", "Ada yang baru");
        ArgumentCaptor<JobExecutionLog> saved = ArgumentCaptor.forClass(JobExecutionLog.class);
        verify(jobExecutionLogRepository).save(saved.capture());
        assertTrue(!saved.getValue().getLastExecutedAt().isBefore(before), "the run time moves to now");
        // one template only
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(notificationTemplateRepository).findRandomCasual(page.capture());
        assertEquals(1, page.getValue().getPageSize());
    }

    @Test
    void whenDueButThereIsNoCasualTemplateItSendsNothingAndTriesAgainNextTick() {
        when(notificationTemplateRepository.findRandomCasual(any(Pageable.class))).thenReturn(List.of());

        scheduler.sendSchedulerNotification();

        verifyNoInteractions(notificationService);
        verify(jobExecutionLogRepository, never()).save(any());
    }

    @Test
    void aFailedSendIsLoggedAndDoesNotStopTheScheduler() {
        when(notificationTemplateRepository.findRandomCasual(any(Pageable.class))).thenReturn(List.of(template()));
        when(notificationService.sendNotificationToTopic(any(), any(), any()))
                .thenReturn(Mono.error(new IllegalStateException("fcm down")));

        assertDoesNotThrow(scheduler::sendSchedulerNotification);

        // the run is still recorded: the next broadcast waits for the interval instead of hammering a failing FCM
        verify(jobExecutionLogRepository).save(any(JobExecutionLog.class));
    }
}
