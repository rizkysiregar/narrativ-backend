package com.rizkysiregar.narrativ.notification.web;

import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.notification.internal.BroadcastNotificationRequest;
import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastService;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The deprecated alias of POST /admin/notifications/broadcast: it must keep answering as it always did. */
@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    @Mock
    private AdminBroadcastService broadcastService;

    private MockMvc mockMvc;
    private UUID admin;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new NotificationController(broadcastService));
        admin = UUID.randomUUID();
        ControllerTestSupport.authenticateAs(admin, Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void theOldBroadcastEndpointStillAnswersWithTheRawFirebaseResponse() throws Exception {
        NotificationBroadcastEntity sent = NotificationBroadcastEntity.builder().id(UUID.randomUUID()).adminId(admin)
                .status(BroadcastStatus.SENT).fcmResponse("{\"name\":\"projects/narrativ/messages/1\"}").build();
        when(broadcastService.broadcast(any(BroadcastNotificationRequest.class), eq(admin))).thenReturn(sent);

        mockMvc.perform(post("/notifications/broadcast").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hi\",\"topic\":\"global\",\"body\":\"Body\"}"))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"name\":\"projects/narrativ/messages/1\"}"));
    }

    @Test
    void anInvalidBroadcastIsRefusedBeforeAnythingIsSent() throws Exception {
        mockMvc.perform(post("/notifications/broadcast").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"topic\":\"global\",\"body\":\"Body\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(broadcastService);
    }
}
