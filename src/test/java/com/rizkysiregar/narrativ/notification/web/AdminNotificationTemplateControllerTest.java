package com.rizkysiregar.narrativ.notification.web;

import com.rizkysiregar.narrativ.notification.internal.AdminNotificationTemplateDTO;
import com.rizkysiregar.narrativ.notification.internal.NotificationTemplateEntity;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.notification.internal.TemplateCategory;
import com.rizkysiregar.narrativ.notification.internal.TemplateMode;
import com.rizkysiregar.narrativ.notification.internal.CreateNotificationTemplateRequest;
import com.rizkysiregar.narrativ.notification.internal.UpdateNotificationTemplateRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.notification.internal.AdminNotificationTemplateService;
import com.rizkysiregar.narrativ.common.util.Operation;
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

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminNotificationTemplateControllerTest {

    @Mock
    private AdminNotificationTemplateService templateService;

    private MockMvc mockMvc;
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminNotificationTemplateController(templateService));
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminNotificationTemplateDTO dto(String code) {
        NotificationTemplateEntity entity = new NotificationTemplateEntity();
        entity.setId(id);
        entity.setCode(code);
        entity.setTitle("Hai");
        entity.setBody("Ada yang baru");
        entity.setMode("STATIC");
        entity.setCategory("CASUAL");
        entity.setActive(true);
        return AdminNotificationTemplateDTO.from(entity);
    }

    @Test
    void theSearchPassesTheFiltersThroughAndSortsNewestFirstByDefault() throws Exception {
        when(templateService.search(eq(TemplateCategory.EVENT), eq(TemplateMode.DIRECT), eq(false), eq("promo"), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(dto("EVENT_PROMO")), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/notification-templates").param("category", "EVENT").param("mode", "DIRECT")
                        .param("active", "false").param("keyword", "promo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].code").value("EVENT_PROMO"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(templateService).search(any(), any(), any(), any(), pageable.capture());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void aCategoryThatDoesNotExistIsA400() throws Exception {
        mockMvc.perform(get("/admin/notification-templates").param("category", "SHOUTING")).andExpect(status().isBadRequest());

        verifyNoInteractions(templateService);
    }

    @Test
    void aTemplateIsOpenedById() throws Exception {
        when(templateService.get(id)).thenReturn(dto("CASUAL_HELLO"));

        mockMvc.perform(get("/admin/notification-templates/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("CASUAL_HELLO"));
        mockMvc.perform(get("/admin/notification-templates/nope")).andExpect(status().isBadRequest());
    }

    @Test
    void creatingATemplateNeedsAValidCodeTitleBodyModeAndCategory() throws Exception {
        when(templateService.create(any(CreateNotificationTemplateRequest.class))).thenReturn(dto("CASUAL_HELLO"));

        mockMvc.perform(post("/admin/notification-templates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"CASUAL_HELLO\",\"title\":\"Hai\",\"body\":\"Ada\",\"mode\":\"STATIC\",\"category\":\"CASUAL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("CASUAL_HELLO"));

        for (String body : new String[]{
                "{\"code\":\"x\",\"title\":\"Hai\",\"body\":\"Ada\",\"mode\":\"STATIC\",\"category\":\"CASUAL\"}",
                "{\"code\":\"CASUAL_HELLO\",\"title\":\"\",\"body\":\"Ada\",\"mode\":\"STATIC\",\"category\":\"CASUAL\"}",
                "{\"code\":\"CASUAL_HELLO\",\"title\":\"Hai\",\"body\":\"\",\"mode\":\"STATIC\",\"category\":\"CASUAL\"}",
                "{\"code\":\"CASUAL_HELLO\",\"title\":\"Hai\",\"body\":\"Ada\",\"category\":\"CASUAL\"}",
                "{\"code\":\"CASUAL_HELLO\",\"title\":\"Hai\",\"body\":\"Ada\",\"mode\":\"STATIC\"}",
                "{\"code\":\"CASUAL_HELLO\",\"title\":\"" + "t".repeat(101) + "\",\"body\":\"Ada\",\"mode\":\"STATIC\",\"category\":\"CASUAL\"}"}) {
            mockMvc.perform(post("/admin/notification-templates").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        org.mockito.Mockito.verifyNoMoreInteractions(templateService);
    }

    @Test
    void updatingATemplateHandsOverOnlyTheFieldsSent() throws Exception {
        when(templateService.update(eq(id), any(UpdateNotificationTemplateRequest.class))).thenReturn(dto("CASUAL_HELLO"));

        mockMvc.perform(patch("/admin/notification-templates/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"New\",\"active\":false}"))
                .andExpect(status().isOk());

        ArgumentCaptor<UpdateNotificationTemplateRequest> request = ArgumentCaptor.forClass(UpdateNotificationTemplateRequest.class);
        verify(templateService).update(eq(id), request.capture());
        assertEquals("New", request.getValue().title());
        assertEquals(false, request.getValue().active());
        assertEquals(null, request.getValue().body());
        mockMvc.perform(patch("/admin/notification-templates/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"bad topic!\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletingATemplateAnswersDeleted() throws Exception {
        when(templateService.delete(id)).thenReturn(Operation.DELETED);

        mockMvc.perform(delete("/admin/notification-templates/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));
    }
}
