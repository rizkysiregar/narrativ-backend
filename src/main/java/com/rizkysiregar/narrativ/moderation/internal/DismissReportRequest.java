package com.rizkysiregar.narrativ.moderation.internal;

import jakarta.validation.constraints.Size;

public record DismissReportRequest(
        @Size(max = 500, message = "{validation.note.max500}")
        String note
) {}
