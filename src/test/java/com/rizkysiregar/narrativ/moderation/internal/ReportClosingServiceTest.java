package com.rizkysiregar.narrativ.moderation.internal;

import java.util.Optional;
import com.rizkysiregar.narrativ.post.internal.PostCrudRepository;
import com.rizkysiregar.narrativ.engagement.internal.EngagementOutbox;
import com.rizkysiregar.narrativ.engagement.EngagementType;
import com.rizkysiregar.narrativ.moderation.internal.ReportAction;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.moderation.internal.ReportRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportClosingServiceTest {

    @Mock
    private ReportRepository reportRepository;
    @Mock
    private PostCrudRepository postRepository;
    @Mock
    private EngagementOutbox engagementOutbox;

    @InjectMocks
    private ReportClosingService service;

    @Test
    void closeOpenReports_closesWithAnAutomaticNoteThatNamesTheAction() {
        UUID targetId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        when(reportRepository.closeOpenForTarget(eq(ReportTargetType.POST), eq(targetId), eq(adminId), any(),
                eq(ReportAction.TAKEDOWN), eq("Ditutup otomatis: target ditindak langsung oleh admin (TAKEDOWN)."))).thenReturn(4);

        assertEquals(4, service.closeOpenReports(ReportTargetType.POST, targetId, adminId, ReportAction.TAKEDOWN));
    }

    @Test
    void closeOpenReports_onAPostRecordsOneClosedReportForKafkaPerReport() {
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        when(reportRepository.closeOpenForTarget(eq(ReportTargetType.POST), eq(postId), eq(adminId), any(),
                eq(ReportAction.TAKEDOWN), any())).thenReturn(3);
        when(postRepository.findAuthorIdById(postId)).thenReturn(Optional.of(authorId));

        service.closeOpenReports(ReportTargetType.POST, postId, adminId, ReportAction.TAKEDOWN);

        verify(engagementOutbox, times(3)).record(EngagementType.REPORT_CLOSED, postId, authorId, adminId);
    }

    @Test
    void closeOpenReports_onOtherTargetsOrWhenNothingWasOpenRecordsNothing() {
        UUID id = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        when(reportRepository.closeOpenForTarget(eq(ReportTargetType.USER), eq(id), eq(adminId), any(), any(), any()))
                .thenReturn(5);
        when(reportRepository.closeOpenForTarget(eq(ReportTargetType.POST), eq(id), eq(adminId), any(), any(), any()))
                .thenReturn(0);

        service.closeOpenReports(ReportTargetType.USER, id, adminId, ReportAction.BAN);
        service.closeOpenReports(ReportTargetType.POST, id, adminId, ReportAction.TAKEDOWN);

        verifyNoInteractions(engagementOutbox);
    }

    @Test
    void closeOpenReportsOfCommentsOnPost_usesTheSameNote() {
        UUID postId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        when(reportRepository.closeOpenForCommentsOfPost(eq(postId), eq(adminId), any(),
                eq(ReportAction.HARD_DELETE), eq("Ditutup otomatis: target ditindak langsung oleh admin (HARD_DELETE)."))).thenReturn(2);

        assertEquals(2, service.closeOpenReportsOfCommentsOnPost(postId, adminId, ReportAction.HARD_DELETE));
        verify(reportRepository).closeOpenForCommentsOfPost(eq(postId), eq(adminId), any(), eq(ReportAction.HARD_DELETE), any());
    }
}
