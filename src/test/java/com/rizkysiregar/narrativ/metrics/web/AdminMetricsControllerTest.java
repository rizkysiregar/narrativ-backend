package com.rizkysiregar.narrativ.metrics.web;

import com.rizkysiregar.narrativ.metrics.internal.AdminGrowthDTO;
import com.rizkysiregar.narrativ.metrics.internal.AdminOverviewDTO;
import com.rizkysiregar.narrativ.metrics.internal.GrowthSource;
import com.rizkysiregar.narrativ.metrics.internal.MetricGranularity;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.metrics.internal.AdminMetricsService;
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

import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminMetricsControllerTest {

    @Mock
    private AdminMetricsService metricsService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminMetricsController(metricsService));
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminGrowthDTO growth(String metric) {
        return new AdminGrowthDTO(metric, MetricGranularity.DAY, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7), "Asia/Jakarta",
                List.of(new AdminGrowthDTO.Bucket(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1), 4)), 4,
                null, null, 0, null);
    }

    @Test
    void theOverviewIsTheDashboardNumbers() throws Exception {
        when(metricsService.overview()).thenReturn(new AdminOverviewDTO(Instant.parse("2026-11-29T10:00:00Z"), "Asia/Jakarta",
                new AdminOverviewDTO.Users(10, 8, 1, 1, 1, 2, 3),
                new AdminOverviewDTO.Posts(20, 10, 5, 5, 18, 1, 1, 1, 2, 3), 30, 4));

        mockMvc.perform(get("/admin/metrics/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.users.total").value(10))
                .andExpect(jsonPath("$.data.posts.takenDown").value(1))
                .andExpect(jsonPath("$.data.openReports").value(4));
    }

    @Test
    void userGrowthAsksTheServiceForTheUsersSourceWithTheGivenWindow() throws Exception {
        when(metricsService.growth(GrowthSource.USERS, "day", null, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)))
                .thenReturn(growth("users"));

        mockMvc.perform(get("/admin/metrics/users/growth").param("granularity", "day")
                        .param("from", "2026-11-01").param("to", "2026-11-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.metric").value("users"))
                .andExpect(jsonPath("$.data.buckets[0].count").value(4));
    }

    @Test
    void postGrowthUsesThePostsSourceAndEveryParameterIsOptional() throws Exception {
        when(metricsService.growth(GrowthSource.POSTS, null, "30d", null, null)).thenReturn(growth("posts"));

        mockMvc.perform(get("/admin/metrics/posts/growth").param("range", "30d"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.metric").value("posts"));
        mockMvc.perform(get("/admin/metrics/posts/growth").param("from", "last-week")).andExpect(status().isBadRequest());
        verify(metricsService).growth(GrowthSource.POSTS, null, "30d", null, null);
    }
}
