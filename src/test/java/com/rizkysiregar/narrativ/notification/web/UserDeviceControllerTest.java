package com.rizkysiregar.narrativ.notification.web;

import com.rizkysiregar.narrativ.notification.internal.WebPushProperties;
import com.rizkysiregar.narrativ.notification.internal.RegisterDeviceRequest;
import com.rizkysiregar.narrativ.notification.internal.WebPushConfigResponse;
import com.rizkysiregar.narrativ.notification.internal.UserDeviceService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserDeviceControllerTest {

    @Mock
    private UserDeviceService userDeviceService;
    @Mock
    private WebPushProperties webPushProperties;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new UserDeviceController(userDeviceService, webPushProperties));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void registeringADeviceHandsTheRequestToTheServiceForTheCallerAndAnswersCreated() throws Exception {
        mockMvc.perform(post("/devices").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pushToken\":\"tok\",\"platform\":\"android\",\"deviceId\":\"d1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("CREATED"));

        ArgumentCaptor<RegisterDeviceRequest> request = ArgumentCaptor.forClass(RegisterDeviceRequest.class);
        verify(userDeviceService).registerOrUpdatedDevice(org.mockito.ArgumentMatchers.eq(me), request.capture());
        assertEquals("tok", request.getValue().getPushToken());
        assertEquals("android", request.getValue().getPlatform());
        assertEquals("d1", request.getValue().getDeviceId());
    }

    @Test
    void aDeviceWithoutATokenOrWithAnUnknownPlatformIsRefusedBeforeTheService() throws Exception {
        mockMvc.perform(post("/devices").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pushToken\":\"\",\"platform\":\"android\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/devices").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pushToken\":\"tok\",\"platform\":\"symbian\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/devices").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(userDeviceService);
    }

    @Test
    void deactivatingADeviceNamesTheCallerSoOnlyTheirOwnTokenIsSwitchedOff() throws Exception {
        mockMvc.perform(post("/devices/deactivate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pushToken\":\"tok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));

        verify(userDeviceService).deactivateDevice(me, "tok");
    }

    @Test
    void deactivatingWithoutATokenIsRefused() throws Exception {
        mockMvc.perform(post("/devices/deactivate").contentType(MediaType.APPLICATION_JSON).content("{\"pushToken\":\" \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(userDeviceService);
    }

    @Test
    void theWebPushConfigIsAnsweredWithoutALogin() throws Exception {
        ControllerTestSupport.clearAuthentication();
        when(webPushProperties.config()).thenReturn(
                new WebPushConfigResponse(true, "key", "proj", "sender", "app", "vapid"));

        mockMvc.perform(get("/devices/web-push-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.projectId").value("proj"))
                .andExpect(jsonPath("$.data.vapidKey").value("vapid"));
    }
}
