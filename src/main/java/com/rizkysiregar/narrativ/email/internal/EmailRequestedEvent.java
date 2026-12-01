package com.rizkysiregar.narrativ.email.internal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.Map;

/** One mail to send. It is logged on publish and consume, so the address, the code and the variables stay out of toString. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmailRequestedEvent {

    public enum Kind { OTP, TEMPLATE }

    private String eventId;
    private Kind kind;
    @ToString.Exclude
    private String to;
    @ToString.Exclude
    private String otp;
    private String subject;
    private String template;
    @ToString.Exclude
    private Map<String, Object> variables;
}
