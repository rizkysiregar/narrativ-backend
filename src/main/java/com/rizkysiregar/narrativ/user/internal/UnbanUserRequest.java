package com.rizkysiregar.narrativ.user.internal;

import jakarta.validation.constraints.Size;

public record UnbanUserRequest(
        @Size(max = 500, message = "{validation.reason.max500}")
        String reason
) {}
