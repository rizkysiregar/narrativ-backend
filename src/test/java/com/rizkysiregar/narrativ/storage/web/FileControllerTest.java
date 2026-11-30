package com.rizkysiregar.narrativ.storage.web;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.storage.internal.FileAccessPolicy;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class FileControllerTest {

    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private FileAccessPolicy fileAccessPolicy;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new FileController(fileStorageService, fileAccessPolicy));
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void aReadableFileGetsAPresignedUrlAfterThePolicyAllowedIt() throws Exception {
        UserPrincipal caller = ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.USER);
        when(fileStorageService.getPresignUrl("u1/POST/a.jpg")).thenReturn("https://storage/a.jpg?sig=1");

        mockMvc.perform(get("/files/presign-url").param("path", "u1/POST/a.jpg"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fileName").value("u1/POST/a.jpg"))
                .andExpect(jsonPath("$.data.url").value("https://storage/a.jpg?sig=1"));

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(fileAccessPolicy, fileStorageService);
        order.verify(fileAccessPolicy).checkRead(any(UserPrincipal.class), eq("u1/POST/a.jpg"));
        order.verify(fileStorageService).getPresignUrl("u1/POST/a.jpg");
    }

    @Test
    void aFileTheCallerMayNotReadNeverGetsAUrl() throws Exception {
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.USER);
        doThrow(new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN))
                .when(fileAccessPolicy).checkRead(any(UserPrincipal.class), eq("someone-else/POST/a.jpg"));

        mockMvc.perform(get("/files/presign-url").param("path", "someone-else/POST/a.jpg"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(fileStorageService);
    }

    @Test
    void thePathIsRequired() throws Exception {
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.USER);

        mockMvc.perform(get("/files/presign-url")).andExpect(status().isBadRequest());

        verifyNoInteractions(fileAccessPolicy, fileStorageService);
    }
}
