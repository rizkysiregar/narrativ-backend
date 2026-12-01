package com.rizkysiregar.narrativ.email;

import java.time.Duration;
import java.util.Map;

/**
 * Asks for an e-mail to be sent. The mail is published as an event and sent by a consumer, so an HTTP request never
 * waits for SMTP and a failed send is retried and ends in a dead-letter queue.
 *
 * <p>Both methods only fail when the event could not be published (broker down); a failure of the SMTP server
 * itself is not seen by the caller any more.
 */
public interface EmailDispatcher {

    /**
     * Sends a one-time password. The message expires after {@code validFor} (the life of the OTP), so a code nobody
     * can use any more does not wait in the queue.
     *
     * @throws com.rizkysiregar.narrativ.common.exception.BusinessException when the event could not be published
     */
    void sendOtp(String to, String otp, Duration validFor);

    /**
     * Sends a mail built from the template {@code email/<template>}.
     *
     * @throws com.rizkysiregar.narrativ.common.exception.BusinessException when the event could not be published
     */
    void sendTemplate(String to, String subject, String template, Map<String, Object> variables);
}
