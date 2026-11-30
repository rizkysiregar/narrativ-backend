package com.rizkysiregar.narrativ.notification.web;

import com.rizkysiregar.narrativ.notification.internal.NotificationResponse;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.notification.internal.NotificationInboxService;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserNotificationControllerTest {

    @Mock
    private NotificationInboxService inboxService;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new UserNotificationController(inboxService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void theInboxStartsWithoutACursorAndTwentyEntries() throws Exception {
        when(inboxService.list(me, null, 20)).thenReturn(new PaginatedResponse<NotificationResponse>(List.of(), 0, 20, 0, 0, true));

        mockMvc.perform(get("/users/me/notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty());
    }

    @Test
    void theInboxPassesTheCursorAndSizeThrough() throws Exception {
        when(inboxService.list(me, "abc", 5)).thenReturn(new PaginatedResponse<NotificationResponse>(List.of(), 0, 5, 0, 0, true));

        mockMvc.perform(get("/users/me/notifications").param("cursor", "abc").param("size", "5"))
                .andExpect(status().isOk());
        verify(inboxService).list(me, "abc", 5);
    }

    @Test
    void theUnreadCountIsWrappedInItsOwnObject() throws Exception {
        when(inboxService.unreadCount(me)).thenReturn(4L);

        mockMvc.perform(get("/users/me/notifications/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unread").value(4));
    }

    @Test
    void markingEverythingReadActsOnTheCallersInboxOnly() throws Exception {
        mockMvc.perform(post("/users/me/notifications/read-all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("UPDATED"));

        verify(inboxService).markAllRead(me);
    }

    @Test
    void markingOneGroupReadNeedsItsKey() throws Exception {
        mockMvc.perform(post("/users/me/notifications/read").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groupKey\":\"LIKE:post-1:2026-11-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("UPDATED"));
        verify(inboxService).markRead(me, "LIKE:post-1:2026-11-29");

        mockMvc.perform(post("/users/me/notifications/read").contentType(MediaType.APPLICATION_JSON).content("{\"groupKey\":\"\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/users/me/notifications/read").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groupKey\":\"" + "k".repeat(161) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aRejectedKeyNeverReachesTheInbox() throws Exception {
        mockMvc.perform(post("/users/me/notifications/read").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(inboxService);
    }
}
