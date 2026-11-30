package com.rizkysiregar.narrativ.moderation.internal;

import com.rizkysiregar.narrativ.moderation.internal.ReportReason;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateReportRequest(
        @NotNull(message = "{validation.targetType.required}")
        ReportTargetType targetType,

        @NotBlank(message = "{validation.targetId.required}")
        String targetId,

        @NotNull(message = "{validation.reason.required}")
        ReportReason reason,

        // required when the reason is OTHER, checked in the service
        @Size(max = 500, message = "{validation.description.max500}")
        String description
) {}
