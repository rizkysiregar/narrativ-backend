package com.rizkysiregar.narrativ.notification.web;

import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastDTO;
import com.rizkysiregar.narrativ.notification.internal.NotificationBroadcastEntity;
import com.rizkysiregar.narrativ.notification.internal.BroadcastStatus;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.notification.internal.BroadcastNotificationRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.notification.internal.AdminBroadcastService;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminNotificationControllerTest {

    @Mock
    private AdminBroadcastService broadcastService;

    private MockMvc mockMvc;
    private UUID admin;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminNotificationController(broadcastService));
        admin = UUID.randomUUID();
        ControllerTestSupport.authenticateAs(admin, Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private NotificationBroadcastEntity entity() {
        return NotificationBroadcastEntity.builder().id(UUID.randomUUID()).adminId(admin).topic("global").title("Hi")
                .body("Body").status(BroadcastStatus.SENT).createdAt(Instant.parse("2026-11-29T10:00:00Z")).build();
    }

    private AdminBroadcastDTO dto() {
        return AdminBroadcastDTO.from(entity(), "boss");
    }

    @Test
    void aBroadcastIsSentOnBehalfOfTheAdminAndAnsweredAsTheHistoryEntry() throws Exception {
        NotificationBroadcastEntity sent = entity();
        when(broadcastService.broadcast(any(BroadcastNotificationRequest.class), eq(admin))).thenReturn(sent);
        when(broadcastService.toDto(sent)).thenReturn(dto());

        mockMvc.perform(post("/admin/notifications/broadcast").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hi\",\"topic\":\"global\",\"body\":\"Body\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminUsername").value("boss"))
                .andExpect(jsonPath("$.data.status").value("SENT"));

        ArgumentCaptor<BroadcastNotificationRequest> request = ArgumentCaptor.forClass(BroadcastNotificationRequest.class);
        verify(broadcastService).broadcast(request.capture(), eq(admin));
        assertEquals("global", request.getValue().getTopic());
        assertEquals("Hi", request.getValue().getTitle());
    }

    @Test
    void aBroadcastWithABlankTitleBodyOrABadTopicIsRefusedBeforeAnythingIsSent() throws Exception {
        for (String body : new String[]{
                "{\"title\":\"\",\"topic\":\"global\",\"body\":\"Body\"}",
                "{\"title\":\"Hi\",\"topic\":\"global\",\"body\":\"\"}",
                "{\"title\":\"Hi\",\"topic\":\"has space\",\"body\":\"Body\"}",
                "{\"title\":\"" + "t".repeat(101) + "\",\"topic\":\"global\",\"body\":\"Body\"}",
                "{\"title\":\"Hi\",\"topic\":\"global\",\"body\":\"" + "b".repeat(501) + "\"}"}) {
            mockMvc.perform(post("/admin/notifications/broadcast").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(broadcastService);
    }

    @Test
    void theHistoryPassesItsFiltersThroughAndSortsNewestFirstByDefault() throws Exception {
        UUID byAdmin = UUID.randomUUID();
        when(broadcastService.search(eq(BroadcastStatus.FAILED), eq("global"), eq(byAdmin),
                eq(LocalDate.of(2026, 11, 1)), eq(LocalDate.of(2026, 11, 7)), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(dto()), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/notifications/broadcasts").param("status", "FAILED").param("topic", "global")
                        .param("adminId", byAdmin.toString()).param("createdFrom", "2026-11-01").param("createdTo", "2026-11-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].topic").value("global"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(broadcastService).search(any(), any(), any(), any(), any(), pageable.capture());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void aStatusOrAdminIdThatDoesNotParseIsA400() throws Exception {
        mockMvc.perform(get("/admin/notifications/broadcasts").param("status", "MAYBE")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/admin/notifications/broadcasts").param("adminId", "nope")).andExpect(status().isBadRequest());

        verifyNoInteractions(broadcastService);
    }
}
