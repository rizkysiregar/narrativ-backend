package com.rizkysiregar.narrativ.user.web;

import com.rizkysiregar.narrativ.identity.internal.SentOtpDTO;
import com.rizkysiregar.narrativ.user.internal.UserDetailDTO;
import com.rizkysiregar.narrativ.identity.internal.ConfirmEmailChangeRequest;
import com.rizkysiregar.narrativ.user.internal.CreateProfileImageUploadUrlRequest;
import com.rizkysiregar.narrativ.user.internal.DeleteAccountRequest;
import com.rizkysiregar.narrativ.user.internal.SetProfileImageRequest;
import com.rizkysiregar.narrativ.user.internal.UpdateMyUserRequest;
import com.rizkysiregar.narrativ.identity.internal.LoginResponse;
import com.rizkysiregar.narrativ.user.internal.ProfileImageUploadUrlResponse;
import com.rizkysiregar.narrativ.user.internal.ProfileImageService;
import com.rizkysiregar.narrativ.user.UserManagementService;
import com.rizkysiregar.narrativ.identity.internal.WebSessionCookie;
import com.rizkysiregar.narrativ.identity.internal.EmailChangeService;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserAccountControllerTest {

    @Mock
    private UserManagementService userManagementService;
    @Mock
    private ProfileImageService profileImageService;
    @Mock
    private EmailChangeService emailChangeService;
    @Mock
    private WebSessionCookie webSessionCookie;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new UserAccountController(
                userManagementService, profileImageService, emailChangeService, webSessionCookie));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private UserDetailDTO profile(String username) {
        return new UserDetailDTO("id-1", username, "me@mail.com", "Me", "Myself", "Me Myself", "08123456789", null);
    }

    @Test
    void myProfileIsTheProfileOfTheCaller() throws Exception {
        when(userManagementService.getMyProfile(me)).thenReturn(profile("me"));

        mockMvc.perform(get("/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("me"))
                .andExpect(jsonPath("$.data.email").value("me@mail.com"));
    }

    @Test
    void updatingTheProfileHandsOverOnlyWhatWasSent() throws Exception {
        when(userManagementService.updateMyProfile(eq(me), any(UpdateMyUserRequest.class))).thenReturn(profile("newname"));

        mockMvc.perform(patch("/users/me").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"newname\",\"firstName\":\"Neo\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("newname"));

        ArgumentCaptor<UpdateMyUserRequest> request = ArgumentCaptor.forClass(UpdateMyUserRequest.class);
        verify(userManagementService).updateMyProfile(eq(me), request.capture());
        assertEquals("newname", request.getValue().username());
        assertEquals("Neo", request.getValue().firstName());
        assertEquals(null, request.getValue().phoneNumber());
    }

    @Test
    void anInvalidProfileUpdateIsRefusedBeforeTheService() throws Exception {
        for (String body : new String[]{
                "{\"username\":\"ab\"}",                        // shorter than 3
                "{\"username\":\"has space\"}",                 // not a valid username
                "{\"firstName\":\"x\"}",                        // shorter than 2
                "{\"phoneNumber\":\"12abc\"}",                  // not digits
                "{\"phoneNumber\":\"123\"}",                    // too short
                "{\"email\":\"not-an-email\"}"}) {
            mockMvc.perform(patch("/users/me").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(userManagementService);
    }

    @Test
    void theProfilePictureFlowAsksForAnUploadUrlThenUsesTheObjectThenCanRemoveIt() throws Exception {
        when(profileImageService.createUploadUrl(eq(me), any(CreateProfileImageUploadUrlRequest.class)))
                .thenReturn(new ProfileImageUploadUrlResponse("https://put", "u/me.jpg", 900, null));
        when(profileImageService.setProfileImage(eq(me), any(SetProfileImageRequest.class))).thenReturn(profile("me"));
        when(profileImageService.deleteProfileImage(me)).thenReturn(profile("me"));

        mockMvc.perform(post("/users/me/profile-image/upload-url").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentType\":\"image/png\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.objectKey").value("u/me.jpg"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(900));
        mockMvc.perform(put("/users/me/profile-image").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectKey\":\"u/me.jpg\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/users/me/profile-image")).andExpect(status().isOk());

        ArgumentCaptor<SetProfileImageRequest> set = ArgumentCaptor.forClass(SetProfileImageRequest.class);
        verify(profileImageService).setProfileImage(eq(me), set.capture());
        assertEquals("u/me.jpg", set.getValue().objectKey());
    }

    @Test
    void theProfilePictureRequestsNeedTheirFields() throws Exception {
        mockMvc.perform(post("/users/me/profile-image/upload-url").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/users/me/profile-image").contentType(MediaType.APPLICATION_JSON).content("{\"objectKey\":\" \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(profileImageService);
    }

    @Test
    void deletingTheAccountHandsOverTheProofOfOwnership() throws Exception {
        when(userManagementService.deleteMyAccount(eq(me), any(DeleteAccountRequest.class))).thenReturn(Operation.DELETED);

        mockMvc.perform(post("/users/me/deletion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));

        ArgumentCaptor<DeleteAccountRequest> request = ArgumentCaptor.forClass(DeleteAccountRequest.class);
        verify(userManagementService).deleteMyAccount(eq(me), request.capture());
        assertEquals("secret", request.getValue().password());
    }

    @Test
    void aProofThatIsAbsurdlyLongIsRefusedBeforeTheService() throws Exception {
        mockMvc.perform(post("/users/me/deletion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + "p".repeat(256) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/users/me/deletion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + "t".repeat(4097) + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(userManagementService);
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
