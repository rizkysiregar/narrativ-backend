package com.rizkysiregar.narrativ.email.internal;


import com.rizkysiregar.narrativ.common.exception.BusinessException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Map;
import java.util.Properties;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
public class EmailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    @Mock
    private TemplateEngine templateEngine;

    @InjectMocks
    private EmailService emailService;

    @BeforeEach
    void setup() {}


    @Test
    void testSendEmail_Success() {
        // Arrange
        String to = "test-to@mail.com";
        String subject = "Test Email";
        String body = "This is a test email";

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);

        // Act
        emailService.sendEmail(to, subject, body);

        // Assert
        Mockito.verify(mailSender, Mockito.times(1)).send(captor.capture());
        SimpleMailMessage sent = captor.getValue();
        assertArrayEquals(new String[]{to}, sent.getTo());
        assertEquals(subject, sent.getSubject());
        assertEquals(body, sent.getText());
        assertEquals("monostacklabs.studio@gmail.com", sent.getFrom());
    }


    @Test
    void testSendEmail_Failure_ShouldThrowBusinessException() {
        // Arrange
        Mockito.doThrow(new RuntimeException("SMTP down")).when(mailSender).send(any(SimpleMailMessage.class));

        // Act & Assert
        assertThrows(com.rizkysiregar.narrativ.common.exception.BusinessException.class,
                () -> emailService.sendEmail("to@mail.com", "Subject", "Body"));

        Mockito.verify(mailSender, Mockito.times(1)).send(any(SimpleMailMessage.class));
    }

    // ------------------------------------------------------------- html templates

    private MimeMessage newMimeMessage() {
        return new MimeMessage(Session.getInstance(new Properties()));
    }

    @Test
    void sendEmailTemplate_rendersTheNamedTemplateWithTheVariablesAndSendsIt() throws Exception {
        MimeMessage message = newMimeMessage();
        Mockito.when(mailSender.createMimeMessage()).thenReturn(message);
        Mockito.when(templateEngine.process(eq("email/welcome"), any(Context.class))).thenReturn("<p>hi</p>");

        emailService.sendEmailTemplate("to@mail.com", "Welcome", "welcome", Map.of("name", "Budi"));

        ArgumentCaptor<Context> context = ArgumentCaptor.forClass(Context.class);
        Mockito.verify(templateEngine).process(eq("email/welcome"), context.capture());
        assertEquals("Budi", context.getValue().getVariable("name"));
        assertEquals("Welcome", message.getSubject());
        assertEquals("to@mail.com", message.getAllRecipients()[0].toString());
        Mockito.verify(mailSender).send(message);
    }

    @Test
    void sendEmailTemplate_worksWithoutVariables() {
        MimeMessage message = newMimeMessage();
        Mockito.when(mailSender.createMimeMessage()).thenReturn(message);
        Mockito.when(templateEngine.process(eq("email/plain"), any(Context.class))).thenReturn("<p>hi</p>");

        emailService.sendEmailTemplate("to@mail.com", "Hello", "plain", null);

        Mockito.verify(mailSender).send(message);
    }

    @Test
    void sendEmailTemplate_aFailingTemplateIsAnInternalErrorAndNothingIsSent() {
        Mockito.when(mailSender.createMimeMessage()).thenReturn(newMimeMessage());
        Mockito.when(templateEngine.process(anyString(), any(Context.class))).thenThrow(new IllegalStateException("no template"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> emailService.sendEmailTemplate("to@mail.com", "Hello", "missing", Map.of()));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, error.getHttpStatus());
        Mockito.verify(mailSender, Mockito.never()).send(any(MimeMessage.class));
    }

    // ------------------------------------------------------------------- the otp

    @Test
    void sendOtpEmail_putsTheCodeInTheOtpTemplateAndReportsSuccess() throws Exception {
        MimeMessage message = newMimeMessage();
        Mockito.when(mailSender.createMimeMessage()).thenReturn(message);
        Mockito.when(templateEngine.process(eq("email/otp-email.html"), any(Context.class))).thenReturn("<p>123456</p>");

        boolean sent = emailService.sendOtpEmail("to@mail.com", "123456");

        assertTrue(sent);
        ArgumentCaptor<Context> context = ArgumentCaptor.forClass(Context.class);
        Mockito.verify(templateEngine).process(eq("email/otp-email.html"), context.capture());
        assertEquals("123456", context.getValue().getVariable("otp"));
        assertEquals("Your One-Time Password (OTP)", message.getSubject());
        Mockito.verify(mailSender).send(message);
    }

    @Test
    void sendOtpEmail_aFailureIsReportedAsFalseNotThrown() {
        Mockito.when(mailSender.createMimeMessage()).thenReturn(newMimeMessage());
        Mockito.when(templateEngine.process(anyString(), any(Context.class))).thenReturn("<p>x</p>");
        Mockito.doThrow(new RuntimeException("SMTP down")).when(mailSender).send(any(MimeMessage.class));

        assertFalse(emailService.sendOtpEmail("to@mail.com", "123456"));
    }
}
