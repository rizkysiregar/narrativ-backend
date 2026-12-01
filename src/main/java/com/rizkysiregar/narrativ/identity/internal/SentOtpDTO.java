package com.rizkysiregar.narrativ.identity.internal;


import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class SentOtpDTO {
    String otpSendToEmailAddress;
    String expirationTimeInMinute;
}
