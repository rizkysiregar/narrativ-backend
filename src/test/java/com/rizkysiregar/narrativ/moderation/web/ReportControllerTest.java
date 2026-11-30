package com.rizkysiregar.narrativ.moderation.web;

import com.rizkysiregar.narrativ.moderation.internal.ReportReason;
import com.rizkysiregar.narrativ.moderation.internal.ReportTargetType;
import com.rizkysiregar.narrativ.moderation.internal.CreateReportRequest;
import com.rizkysiregar.narrativ.moderation.internal.ReportService;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ReportControllerTest {

    @Mock
    private ReportService reportService;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new ReportController(reportService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void aReportIsCreatedForTheCallerWithItsTargetReasonAndDescription() throws Exception {
        UUID target = UUID.randomUUID();
        when(reportService.createReport(eq(me), any(CreateReportRequest.class))).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/reports").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetType\":\"POST\",\"targetId\":\"" + target + "\",\"reason\":\"SPAM\",\"description\":\"ads\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("CREATED"));

        ArgumentCaptor<CreateReportRequest> request = ArgumentCaptor.forClass(CreateReportRequest.class);
        verify(reportService).createReport(eq(me), request.capture());
        assertEquals(ReportTargetType.POST, request.getValue().targetType());
        assertEquals(target.toString(), request.getValue().targetId());
        assertEquals(ReportReason.SPAM, request.getValue().reason());
        assertEquals("ads", request.getValue().description());
    }

    @Test
    void aReportMissingItsTargetOrReasonOrWithATooLongDescriptionIsRefused() throws Exception {
        for (String body : new String[]{
                "{\"targetId\":\"x\",\"reason\":\"SPAM\"}",
                "{\"targetType\":\"POST\",\"reason\":\"SPAM\"}",
                "{\"targetType\":\"POST\",\"targetId\":\"x\"}",
                "{\"targetType\":\"POST\",\"targetId\":\" \",\"reason\":\"SPAM\"}",
                "{\"targetType\":\"POST\",\"targetId\":\"x\",\"reason\":\"SPAM\",\"description\":\"" + "d".repeat(501) + "\"}",
                "{\"targetType\":\"SHOP\",\"targetId\":\"x\",\"reason\":\"SPAM\"}"}) {
            mockMvc.perform(post("/reports").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(reportService);
    }
}
