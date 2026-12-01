package com.rizkysiregar.narrativ.notification.web;

import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastDTO;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.notification.internal.BroadcastNotificationRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/notifications")
@PreAuthorize("hasRole('ADMIN')")
public class AdminNotificationController {

    private final AdminBroadcastService broadcastService;

    @Operation(summary = "Admin send a push notification to an audience",
            description = "REAL push, cannot be recalled. Give an audience (ALL, ANDROID or WEB): it is queued (status QUEUED) and pushed in the background to the active devices of active users; the history then shows SENT, PARTIAL or FAILED with the counts. The old topic 'global' means audience ALL; any other topic is sent to FCM at once (502 when Firebase refuses it).")
    @PostMapping("broadcast")
    public AdminBroadcastDTO broadcast(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal admin,
            @Valid @RequestBody BroadcastNotificationRequest request
    ) {
        return broadcastService.toDto(broadcastService.broadcast(request, admin.getUserId()));
    }

    @Operation(summary = "Admin history of the push notifications that were sent",
            description = "status: QUEUED, SENDING, SENT, PARTIAL or FAILED. createdFrom/createdTo are inclusive dates (yyyy-MM-dd) in Asia/Jakarta time. Newest first.")
    @GetMapping("broadcasts")
    public PaginatedResponse<AdminBroadcastDTO> broadcasts(
            @RequestParam(required = false) BroadcastStatus status,
            @RequestParam(required = false) String topic,
            @RequestParam(required = false) UUID adminId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
            @Parameter(hidden = true) @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return broadcastService.search(status, topic, adminId, createdFrom, createdTo, pageable);
    }
}
