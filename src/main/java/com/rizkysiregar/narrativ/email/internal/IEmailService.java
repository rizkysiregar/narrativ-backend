package com.rizkysiregar.narrativ.email.internal;

import java.util.Map;

/** The SMTP sender, used by {@link EmailConsumer}. Everybody else asks through {@code EmailDispatcher}. */
interface IEmailService {
    void sendEmailTemplate(String to, String subject, String templateName, Map<String, Object> variables);
    void sendEmail(String to, String subject, String body);
    boolean sendOtpEmail(String to, String otp);
}
