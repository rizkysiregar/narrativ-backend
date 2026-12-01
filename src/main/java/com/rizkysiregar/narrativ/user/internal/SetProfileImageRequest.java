package com.rizkysiregar.narrativ.user.internal;

import jakarta.validation.constraints.NotBlank;

public record SetProfileImageRequest(
        @NotBlank(message = "{validation.objectKey.required}")
        String objectKey
) {
}
