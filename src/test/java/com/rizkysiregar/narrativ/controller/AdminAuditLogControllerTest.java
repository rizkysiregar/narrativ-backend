package com.rizkysiregar.narrativ.controller;

import com.rizkysiregar.narrativ.model.dto.AdminAuditLogDTO;
import com.rizkysiregar.narrativ.model.entity.AdminAuditLogEntity;
import com.rizkysiregar.narrativ.model.enums.AdminAuditAction;
import com.rizkysiregar.narrativ.model.enums.AuditTargetType;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.model.request.AuditLogSearchRequest;
import com.rizkysiregar.narrativ.model.response.PaginatedResponse;
import com.rizkysiregar.narrativ.service.AuditLogService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminAuditLogControllerTest {

    @Mock
    private AuditLogService auditLogService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminAuditLogController(auditLogService));
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void theSearchHandsEveryFilterOverAndSortsNewestFirstByDefault() throws Exception {
        AdminAuditLogEntity row = AdminAuditLogEntity.builder().id(UUID.randomUUID()).adminId(UUID.randomUUID())
                .action(AdminAuditAction.USER_BAN).targetType(AuditTargetType.USER).targetId("t1")
                .createdAt(Instant.parse("2026-11-29T10:00:00Z")).build();
        when(auditLogService.search(any(AuditLogSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(AdminAuditLogDTO.from(row, "boss")), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/audit-logs").param("adminId", "a1").param("action", "USER_BAN").param("targetType", "USER")
                        .param("targetId", "t1").param("from", "2026-11-01").param("to", "2026-11-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].adminUsername").value("boss"))
                .andExpect(jsonPath("$.data.content[0].action").value("USER_BAN"));

        ArgumentCaptor<AuditLogSearchRequest> request = ArgumentCaptor.forClass(AuditLogSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(auditLogService).search(request.capture(), pageable.capture());
        assertEquals(new AuditLogSearchRequest("a1", "USER_BAN", "USER", "t1", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)),
                request.getValue());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void aDateThatIsNotADateIsA400() throws Exception {
        mockMvc.perform(get("/admin/audit-logs").param("from", "soon")).andExpect(status().isBadRequest());
    }
}
