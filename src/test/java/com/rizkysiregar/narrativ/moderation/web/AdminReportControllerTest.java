package com.rizkysiregar.narrativ.moderation.web;

import com.rizkysiregar.narrativ.moderation.internal.AdminReportDTO;
import com.rizkysiregar.narrativ.moderation.internal.ReportEntity;
import com.rizkysiregar.narrativ.moderation.internal.ReportAction;
import com.rizkysiregar.narrativ.moderation.internal.ReportReason;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.moderation.internal.AdminReportSearchRequest;
import com.rizkysiregar.narrativ.moderation.internal.DismissReportRequest;
import com.rizkysiregar.narrativ.moderation.internal.ResolveReportRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.moderation.internal.ReportService;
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

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminReportControllerTest {

    @Mock
    private ReportService reportService;

    private MockMvc mockMvc;
    private UUID admin;
    private final UUID reportId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminReportController(reportService));
        admin = UUID.randomUUID();
        ControllerTestSupport.authenticateAs(admin, Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminReportDTO dto() {
        ReportEntity report = ReportEntity.builder().id(reportId).reporterId(UUID.randomUUID())
                .targetType(ReportTargetType.POST).targetId(UUID.randomUUID()).reason(ReportReason.SPAM).build();
        return AdminReportDTO.from(report, "reporter");
    }

    @Test
    void theSearchHandsEveryFilterOverAndSortsNewestFirstByDefault() throws Exception {
        when(reportService.search(any(AdminReportSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(dto()), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/reports").param("status", "OPEN").param("targetType", "POST").param("reason", "SPAM")
                        .param("reporterId", "r1").param("targetId", "t1")
                        .param("createdFrom", "2026-11-01").param("createdTo", "2026-11-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].reporterUsername").value("reporter"));

        ArgumentCaptor<AdminReportSearchRequest> request = ArgumentCaptor.forClass(AdminReportSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(reportService).search(request.capture(), pageable.capture());
        assertEquals(new AdminReportSearchRequest("OPEN", "POST", "SPAM", "r1", "t1",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)), request.getValue());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void aReportIsOpenedById() throws Exception {
        when(reportService.getReport(reportId.toString())).thenReturn(dto());

        mockMvc.perform(get("/admin/reports/{id}", reportId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(reportId.toString()));
    }

    @Test
    void resolvingNeedsAnActionAndNamesTheAdmin() throws Exception {
        when(reportService.resolve(eq(reportId.toString()), any(ResolveReportRequest.class), eq(admin))).thenReturn(dto());

        mockMvc.perform(post("/admin/reports/{id}/resolve", reportId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"TAKEDOWN\",\"note\":\"clear violation\"}"))
                .andExpect(status().isOk());
        verify(reportService).resolve(reportId.toString(), new ResolveReportRequest(ReportAction.TAKEDOWN, "clear violation"), admin);

        mockMvc.perform(post("/admin/reports/{id}/resolve", reportId).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/admin/reports/{id}/resolve", reportId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"NONE\",\"note\":\"" + "n".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void dismissingAcceptsANoteButDoesNotRequireABody() throws Exception {
        when(reportService.dismiss(eq(reportId.toString()), any(), eq(admin))).thenReturn(dto());

        mockMvc.perform(post("/admin/reports/{id}/dismiss", reportId).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"not a violation\"}"))
                .andExpect(status().isOk());
        verify(reportService).dismiss(reportId.toString(), new DismissReportRequest("not a violation"), admin);

        mockMvc.perform(post("/admin/reports/{id}/dismiss", reportId)).andExpect(status().isOk());
        verify(reportService).dismiss(eq(reportId.toString()), isNull(), eq(admin));
    }

    @Test
    void aBlankReportIdNeverReachesTheService() throws Exception {
        mockMvc.perform(get("/admin/reports/ ")).andExpect(status().isBadRequest());

        verifyNoInteractions(reportService);
    }
}
