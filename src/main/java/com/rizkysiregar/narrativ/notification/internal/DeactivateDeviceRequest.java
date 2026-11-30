package com.rizkysiregar.narrativ.notification.internal;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import lombok.ToString;

@Data
public class DeactivateDeviceRequest {
    @NotBlank
    @ToString.Exclude
    private String pushToken;
}
