package com.rizkysiregar.narrativ.parameter.web;

import com.rizkysiregar.narrativ.parameter.internal.AdminParameterDTO;
import com.rizkysiregar.narrativ.parameter.internal.ParameterEntity;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.parameter.internal.CreateParameterRequest;
import com.rizkysiregar.narrativ.parameter.internal.UpdateParameterRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.parameter.internal.AdminParameterService;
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
class AdminParameterControllerTest {

    @Mock
    private AdminParameterService parameterService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminParameterController(parameterService));
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminParameterDTO dto(String key) {
        ParameterEntity entity = new ParameterEntity();
        entity.setId(7L);
        entity.setParamKey(key);
        entity.setParamValue("false");
        entity.setDescription("a flag");
        return AdminParameterDTO.from(entity);
    }

    @Test
    void theSearchSortsByKeyAscendingByDefault() throws Exception {
        when(parameterService.search(eq("flag"), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(dto("maintenance.mode")), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/parameters").param("keyword", "flag"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].paramKey").value("maintenance.mode"));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(parameterService).search(eq("flag"), pageable.capture());
        assertEquals(Sort.by(Sort.Direction.ASC, "paramKey"), pageable.getValue().getSort());
    }

    @Test
    void aParameterIsOpenedByItsNumericId() throws Exception {
        when(parameterService.get(7L)).thenReturn(dto("maintenance.mode"));

        mockMvc.perform(get("/admin/parameters/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paramKey").value("maintenance.mode"));
        mockMvc.perform(get("/admin/parameters/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void creatingAParameterNeedsALowerCaseKeyAValueAndADescription() throws Exception {
        when(parameterService.create(any(CreateParameterRequest.class))).thenReturn(dto("maintenance.mode"));

        mockMvc.perform(post("/admin/parameters").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paramKey\":\"maintenance.mode\",\"paramValue\":\"false\",\"description\":\"a flag\"}"))
                .andExpect(status().isOk());

        for (String body : new String[]{
                "{\"paramKey\":\"Maintenance\",\"paramValue\":\"false\",\"description\":\"d\"}",
                "{\"paramKey\":\"ab\",\"paramValue\":\"false\",\"description\":\"d\"}",
                "{\"paramKey\":\"maintenance.mode\",\"paramValue\":\"\",\"description\":\"d\"}",
                "{\"paramKey\":\"maintenance.mode\",\"paramValue\":\"false\",\"description\":\"\"}",
                "{\"paramKey\":\"maintenance.mode\",\"paramValue\":\"" + "v".repeat(256) + "\",\"description\":\"d\"}"}) {
            mockMvc.perform(post("/admin/parameters").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        org.mockito.Mockito.verifyNoMoreInteractions(parameterService);
    }

    @Test
    void updatingAParameterPassesItsIdAndTheChangedFields() throws Exception {
        when(parameterService.update(eq(7L), any(UpdateParameterRequest.class))).thenReturn(dto("maintenance.mode"));

        mockMvc.perform(patch("/admin/parameters/7").contentType(MediaType.APPLICATION_JSON).content("{\"paramValue\":\"true\"}"))
                .andExpect(status().isOk());

        ArgumentCaptor<UpdateParameterRequest> request = ArgumentCaptor.forClass(UpdateParameterRequest.class);
        verify(parameterService).update(eq(7L), request.capture());
        assertEquals("true", request.getValue().paramValue());
        assertEquals(null, request.getValue().description());
        mockMvc.perform(patch("/admin/parameters/7").contentType(MediaType.APPLICATION_JSON).content("{\"paramValue\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletingAParameterAnswersDeleted() throws Exception {
        when(parameterService.delete(7L)).thenReturn(Operation.DELETED);

        mockMvc.perform(delete("/admin/parameters/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));
    }

    @Test
    void aParameterIdThatIsNotANumberNeverReachesTheService() throws Exception {
        mockMvc.perform(delete("/admin/parameters/abc")).andExpect(status().isBadRequest());
        mockMvc.perform(patch("/admin/parameters/abc").contentType(MediaType.APPLICATION_JSON).content("{\"paramValue\":\"x\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(parameterService);
    }
}
