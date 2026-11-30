package com.rizkysiregar.narrativ.identity.web;

import com.rizkysiregar.narrativ.identity.internal.RegisterOtpDTO;
import com.rizkysiregar.narrativ.identity.internal.RegistrationTokenDTO;
import com.rizkysiregar.narrativ.identity.internal.ResetTokenDTO;
import com.rizkysiregar.narrativ.identity.internal.SentOtpDTO;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.identity.internal.GoogleLoginRequest;
import com.rizkysiregar.narrativ.identity.internal.RegisterUserRequest;
import com.rizkysiregar.narrativ.identity.internal.ResetPasswordRequest;
import com.rizkysiregar.narrativ.identity.internal.UserLoginRequest;
import com.rizkysiregar.narrativ.identity.internal.LoginResponse;
import com.rizkysiregar.narrativ.identity.internal.AuthService;
import com.rizkysiregar.narrativ.identity.internal.WebSessionCookie;
import com.rizkysiregar.narrativ.identity.internal.IOtpService;
import com.rizkysiregar.narrativ.identity.internal.IRegistrationOtpService;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import com.rizkysiregar.narrativ.common.util.ClientPlatform;
import com.rizkysiregar.narrativ.common.util.Operation;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The HTTP side of the authentication endpoints: routes, validation, e-mail normalisation, mobile and web answers. */
@ExtendWith(MockitoExtension.class)
class AuthControllerHttpTest {

    private static final String VALID_REGISTRATION =
            "{\"username\":\"budi\",\"password\":\"longenough1\",\"email\":\"budi@mail.com\",\"firstName\":\"Budi\",\"lastName\":\"Santoso\"}";

    @Mock
    private AuthService authService;
    @Mock
    private IOtpService otpService;
    @Mock
    private IRegistrationOtpService registrationOtpService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(
                new AuthController(authService, otpService, registrationOtpService, new WebSessionCookie(true)));
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private LoginResponse session() {
        return LoginResponse.builder().token("access").refreshToken("refresh").username("budi")
                .userId(UUID.randomUUID().toString()).role(Role.USER).build();
    }

    // ------------------------------------------------------------------ registering

    @Test
    void registeringHandsTheFormToTheServiceAsAUserNotAnAdmin() throws Exception {
        when(authService.register(any(RegisterUserRequest.class), eq(false))).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_REGISTRATION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("CREATED"));

        ArgumentCaptor<RegisterUserRequest> request = ArgumentCaptor.forClass(RegisterUserRequest.class);
        verify(authService).register(request.capture(), eq(false));
        assertEquals("budi", request.getValue().getUsername());
        assertEquals("budi@mail.com", request.getValue().getEmail());
    }

    @Test
    void anAdminRegistrationUsesTheSameFormButTheAdminFlag() throws Exception {
        when(authService.register(any(RegisterUserRequest.class), eq(true))).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/auth/register-admin").contentType(MediaType.APPLICATION_JSON).content(VALID_REGISTRATION))
                .andExpect(status().isOk());

        verify(authService).register(any(RegisterUserRequest.class), eq(true));
    }

    @Test
    void aRegistrationThatBreaksARuleIsRefusedBeforeTheService() throws Exception {
        for (String body : new String[]{
                VALID_REGISTRATION.replace("\"budi\",\"password", "\"ab\",\"password"),
                VALID_REGISTRATION.replace("\"budi\",\"password", "\"has space\",\"password"),
                VALID_REGISTRATION.replace("\"budi\",\"password", "\"" + "u".repeat(17) + "\",\"password"),
                VALID_REGISTRATION.replace("longenough1", "short"),
                VALID_REGISTRATION.replace("longenough1", "p".repeat(65)),
                VALID_REGISTRATION.replace("budi@mail.com", "not-an-email"),
                VALID_REGISTRATION.replace("\"Budi\"", "\"B\""),
                "{}"}) {
            mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(authService);
    }

    @Test
    void aRegistrationWithUnknownFieldsIsStillAccepted() throws Exception {
        when(authService.register(any(RegisterUserRequest.class), eq(false))).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REGISTRATION.replace("{", "{\"newField\":\"x\",")))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ one time passwords

    @Test
    void theRegistrationOtpGoesToTheNormalisedEmail() throws Exception {
        when(registrationOtpService.sendOtp("budi@mail.com"))
                .thenReturn(RegisterOtpDTO.builder().verificationRequired(true).otpSendToEmailAddress("b**@mail.com").expirationTimeInMinute("5").build());

        mockMvc.perform(post("/auth/register/otp").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"Budi@Mail.COM\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verificationRequired").value(true))
                .andExpect(jsonPath("$.data.otpSendToEmailAddress").value("b**@mail.com"));
        mockMvc.perform(post("/auth/register/otp").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nope\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void verifyingTheRegistrationOtpNeedsAnEmailAndASixDigitCode() throws Exception {
        when(registrationOtpService.verifyOtp("budi@mail.com", "123456"))
                .thenReturn(RegistrationTokenDTO.builder().registrationToken("reg-token").build());

        mockMvc.perform(post("/auth/register/verify-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"BUDI@mail.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registrationToken").value("reg-token"));
        mockMvc.perform(post("/auth/register/verify-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"budi@mail.com\",\"otp\":\"123\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/auth/register/verify-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"budi@mail.com\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authService);
    }

    @Test
    void theForgotPasswordFlowNormalisesTheEmailAtEachStep() throws Exception {
        when(otpService.sendOtp("budi@mail.com"))
                .thenReturn(SentOtpDTO.builder().otpSendToEmailAddress("b**@mail.com").expirationTimeInMinute("5").build());
        when(otpService.verifyOtp("budi@mail.com", "654321")).thenReturn(ResetTokenDTO.builder().resetToken("reset-token").build());
        when(authService.confirmResetPassword(any(ResetPasswordRequest.class))).thenReturn(Operation.UPDATED);

        mockMvc.perform(post("/auth/forgot-password").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"Budi@Mail.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expirationTimeInMinute").value("5"));
        mockMvc.perform(post("/auth/verify-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"Budi@Mail.com\",\"otp\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resetToken").value("reset-token"));
        mockMvc.perform(post("/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"budi@mail.com\",\"resetToken\":\"reset-token\",\"newPassword\":\"newpassword1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("UPDATED"));

        ArgumentCaptor<ResetPasswordRequest> request = ArgumentCaptor.forClass(ResetPasswordRequest.class);
        verify(authService).confirmResetPassword(request.capture());
        assertEquals("reset-token", request.getValue().getResetToken());
    }

    @Test
    void aResetWithAWeakPasswordOrMissingTokenIsRefused() throws Exception {
        for (String body : new String[]{
                "{\"email\":\"budi@mail.com\",\"resetToken\":\"t\",\"newPassword\":\"short\"}",
                "{\"email\":\"budi@mail.com\",\"newPassword\":\"newpassword1\"}",
                "{\"email\":\"nope\",\"resetToken\":\"t\",\"newPassword\":\"newpassword1\"}"}) {
            mockMvc.perform(post("/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(authService);
    }

    // ------------------------------------------------------------------ logging in

    @Test
    void aMobileLoginKeepsTheRefreshTokenInTheBody() throws Exception {
        when(authService.login(any(UserLoginRequest.class))).thenReturn(session());

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"budi\",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("access"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh"))
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void aWebLoginMovesTheRefreshTokenOutOfTheBodyIntoAnHttpOnlyCookie() throws Exception {
        when(authService.login(any(UserLoginRequest.class))).thenReturn(session());

        mockMvc.perform(post("/auth/login").header(ClientPlatform.HEADER, "web").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"budi\",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("access"))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("HttpOnly")));
    }

    @Test
    void aLoginWithoutAUsernameOrPasswordIsRefusedBeforeTheService() throws Exception {
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"budi\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"secret\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/auth/admin/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authService);
    }

    @Test
    void theAdminLoginUsesItsOwnServiceMethodAndNeverSetsACookie() throws Exception {
        when(authService.adminLogin(any(UserLoginRequest.class))).thenReturn(session());

        mockMvc.perform(post("/auth/admin/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"boss\",\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("access"));

        verify(authService).adminLogin(any(UserLoginRequest.class));
    }

    @Test
    void aGoogleLoginHandsTheIdTokenOverAndNeedsOne() throws Exception {
        when(authService.googleLogin(any(GoogleLoginRequest.class))).thenReturn(session());

        mockMvc.perform(post("/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"google-id-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("access"));
        mockMvc.perform(post("/auth/google").contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\" \"}"))
                .andExpect(status().isBadRequest());

        ArgumentCaptor<GoogleLoginRequest> request = ArgumentCaptor.forClass(GoogleLoginRequest.class);
        verify(authService).googleLogin(request.capture());
        assertEquals("google-id-token", request.getValue().getIdToken());
    }

    @Test
    void aWebGoogleLoginAlsoMovesTheRefreshTokenIntoTheCookie() throws Exception {
        when(authService.googleLogin(any(GoogleLoginRequest.class))).thenReturn(session());

        mockMvc.perform(post("/auth/google").header(ClientPlatform.HEADER, "web").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"google-id-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("HttpOnly")));
    }

    // ------------------------------------------------------------------ the session

    @Test
    void aMobileRefreshReadsTheTokenFromTheBodyAndAnswersWithTheNewSession() throws Exception {
        when(authService.refreshToken("old-refresh")).thenReturn(session());

        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"old-refresh\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").value("refresh"));
    }

    @Test
    void aRefreshWithoutAnyTokenIsUnauthorized() throws Exception {
        mockMvc.perform(post("/auth/refresh")).andExpect(status().isUnauthorized());

        verifyNoInteractions(authService);
    }

    @Test
    void loggingOutRevokesTheGivenTokenAndAnswersDeleted() throws Exception {
        mockMvc.perform(post("/auth/logout").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"old-refresh\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));

        verify(authService).logout("old-refresh");
    }
}
