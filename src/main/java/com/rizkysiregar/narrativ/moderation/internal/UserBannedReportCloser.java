package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.user.events.UserBanned;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Closes the open reports on a user the moment an admin bans them, in the transaction of the ban (D4). */
@Component
@RequiredArgsConstructor
class UserBannedReportCloser {

    private final ReportClosingService reportClosingService;

    @EventListener
    void onBanned(UserBanned event) {
        reportClosingService.closeOpenReports(ReportTargetType.USER, event.userId(), event.adminId(), ReportAction.BAN);
    }
}
