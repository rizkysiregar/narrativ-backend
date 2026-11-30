package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.user.events.UserBanned;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class UserBannedReportCloserTest {

    @Mock
    private ReportClosingService reportClosingService;

    @InjectMocks
    private UserBannedReportCloser closer;

    @Test
    void theOpenReportsOnABannedUserAreClosedWithTheBanAsTheAction() {
        UUID userId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        closer.onBanned(new UserBanned(userId, adminId));

        verify(reportClosingService).closeOpenReports(ReportTargetType.USER, userId, adminId, ReportAction.BAN);
    }
}
