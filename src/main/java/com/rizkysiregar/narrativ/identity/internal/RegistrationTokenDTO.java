package com.rizkysiregar.narrativ.identity.internal;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RegistrationTokenDTO {
    String registrationToken;
}
