package com.rizkysiregar.narrativ.controller;

import com.rizkysiregar.narrativ.model.dto.AdminUserDetailDTO;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.model.request.AdminUserSearchRequest;
import com.rizkysiregar.narrativ.model.response.PaginatedResponse;
import com.rizkysiregar.narrativ.service.UserManagementService;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminAccountControllerTest {

    @Mock
    private UserManagementService userManagementService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminAccountController(userManagementService));
        ControllerTestSupport.authenticateAs(UUID.randomUUID(), Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void theAdminListIsTheUserSearchLockedToTheAdminRole() throws Exception {
        UserEntity boss = new UserEntity();
        boss.setId(UUID.randomUUID());
        boss.setUsername("boss");
        boss.setRole(Role.ADMIN);
        when(userManagementService.searchUsersForAdmin(any(AdminUserSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(AdminUserDetailDTO.from(boss)), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/admins").param("username", "bo").param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].username").value("boss"));

        ArgumentCaptor<AdminUserSearchRequest> request = ArgumentCaptor.forClass(AdminUserSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(userManagementService).searchUsersForAdmin(request.capture(), pageable.capture());
        // whatever the caller sends, the role filter is ADMIN and the other filters stay off
        assertEquals(new AdminUserSearchRequest("bo", null, "ADMIN", "ACTIVE", null, null), request.getValue());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }
}
