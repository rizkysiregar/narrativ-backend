package com.rizkysiregar.narrativ.user.internal;

import jakarta.validation.constraints.NotBlank;

public record CreateProfileImageUploadUrlRequest(
        @NotBlank(message = "{validation.contentType.required}")
        String contentType
) {
}
