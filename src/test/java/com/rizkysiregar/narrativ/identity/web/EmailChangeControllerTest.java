package com.rizkysiregar.narrativ.identity.web;

import com.rizkysiregar.narrativ.identity.internal.ConfirmEmailChangeRequest;
import com.rizkysiregar.narrativ.identity.internal.EmailChangeService;
import com.rizkysiregar.narrativ.identity.internal.LoginResponse;
import com.rizkysiregar.narrativ.identity.internal.SentOtpDTO;
import com.rizkysiregar.narrativ.identity.internal.WebSessionCookie;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class EmailChangeControllerTest {

    @Mock
    private EmailChangeService emailChangeService;
    @Mock
    private WebSessionCookie webSessionCookie;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new EmailChangeController(emailChangeService, webSessionCookie));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void changingTheEmailStartsWithAnOtpToTheNewAddress() throws Exception {
        when(emailChangeService.sendOtp(me, "new@mail.com"))
                .thenReturn(SentOtpDTO.builder().otpSendToEmailAddress("n**@mail.com").expirationTimeInMinute("5").build());

        mockMvc.perform(post("/users/me/email/otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@mail.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.otpSendToEmailAddress").value("n**@mail.com"));
        mockMvc.perform(post("/users/me/email/otp").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nope\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void confirmingTheEmailChangeAnswersThroughTheWebSessionCookieLogic() throws Exception {
        LoginResponse session = LoginResponse.builder().token("jwt").refreshToken("refresh").username("me").build();
        when(emailChangeService.confirm(eq(me), any(ConfirmEmailChangeRequest.class))).thenReturn(session);
        when(webSessionCookie.deliver(eq(session), any(), any())).thenReturn(session);

        mockMvc.perform(post("/users/me/email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@mail.com\",\"otp\":\"123456\",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("jwt"));

        ArgumentCaptor<ConfirmEmailChangeRequest> request = ArgumentCaptor.forClass(ConfirmEmailChangeRequest.class);
        verify(emailChangeService).confirm(eq(me), request.capture());
        assertEquals("new@mail.com", request.getValue().email());
        assertEquals("123456", request.getValue().otp());
    }

    @Test
    void anEmailChangeNeedsASixDigitCode() throws Exception {
        mockMvc.perform(post("/users/me/email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@mail.com\",\"otp\":\"123\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(emailChangeService);
    }
}
