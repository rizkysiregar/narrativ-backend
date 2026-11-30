package com.rizkysiregar.narrativ.controller;

import com.rizkysiregar.narrativ.model.dto.AdminUserDetailDTO;
import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.model.enums.Role;
import com.rizkysiregar.narrativ.model.request.AdminCreateUserRequest;
import com.rizkysiregar.narrativ.model.request.AdminUpdateUserRequest;
import com.rizkysiregar.narrativ.model.request.AdminUserSearchRequest;
import com.rizkysiregar.narrativ.model.request.BanUserRequest;
import com.rizkysiregar.narrativ.model.request.UnbanUserRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.service.UserManagementService;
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

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminUserControllerTest {

    @Mock
    private UserManagementService userManagementService;

    private MockMvc mockMvc;
    private UUID admin;
    private final UUID target = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminUserController(userManagementService));
        admin = UUID.randomUUID();
        ControllerTestSupport.authenticateAs(admin, Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminUserDetailDTO userDto(String username) {
        UserEntity user = new UserEntity();
        user.setId(target);
        user.setUsername(username);
        user.setEmail(username + "@mail.com");
        user.setFirstName("A");
        user.setLastName("B");
        user.setRole(Role.USER);
        return AdminUserDetailDTO.from(user);
    }

    @Test
    void theSearchHandsEveryFilterOverAndSortsNewestFirstByDefault() throws Exception {
        when(userManagementService.searchUsersForAdmin(any(AdminUserSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(userDto("budi")), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/users").param("username", "bud").param("email", "@mail").param("role", "USER")
                        .param("status", "ACTIVE").param("createdFrom", "2026-11-01").param("createdTo", "2026-11-07")
                        .param("seeded", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].username").value("budi"));

        ArgumentCaptor<AdminUserSearchRequest> request = ArgumentCaptor.forClass(AdminUserSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(userManagementService).searchUsersForAdmin(request.capture(), pageable.capture());
        assertEquals(new AdminUserSearchRequest("bud", "@mail", "USER", "ACTIVE",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7), true), request.getValue());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void theSearchFiltersAreOptionalAndADateThatIsNoDateIsA400() throws Exception {
        when(userManagementService.searchUsersForAdmin(any(AdminUserSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(), 0, 20, 0, 0, true));

        mockMvc.perform(get("/admin/users")).andExpect(status().isOk());
        ArgumentCaptor<AdminUserSearchRequest> request = ArgumentCaptor.forClass(AdminUserSearchRequest.class);
        verify(userManagementService).searchUsersForAdmin(request.capture(), any(Pageable.class));
        assertNull(request.getValue().username());
        assertNull(request.getValue().createdFrom());
        assertNull(request.getValue().seeded());

        mockMvc.perform(get("/admin/users").param("createdFrom", "yesterday")).andExpect(status().isBadRequest());
    }

    @Test
    void creatingAUserNeedsAValidUsernamePasswordEmailAndNames() throws Exception {
        when(userManagementService.createUserForAdmin(any(AdminCreateUserRequest.class))).thenReturn(userDto("newbie"));

        mockMvc.perform(post("/admin/users").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"newbie\",\"password\":\"longenough1\",\"email\":\"n@mail.com\",\"firstName\":\"New\",\"lastName\":\"Bie\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("newbie"));

        for (String body : new String[]{
                "{\"username\":\"ab\",\"password\":\"longenough1\",\"email\":\"n@mail.com\",\"firstName\":\"New\",\"lastName\":\"Bie\"}",
                "{\"username\":\"newbie\",\"password\":\"short\",\"email\":\"n@mail.com\",\"firstName\":\"New\",\"lastName\":\"Bie\"}",
                "{\"username\":\"newbie\",\"password\":\"longenough1\",\"email\":\"nope\",\"firstName\":\"New\",\"lastName\":\"Bie\"}",
                "{\"username\":\"newbie\",\"password\":\"longenough1\",\"email\":\"n@mail.com\",\"firstName\":\"\",\"lastName\":\"Bie\"}"}) {
            mockMvc.perform(post("/admin/users").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        org.mockito.Mockito.verifyNoMoreInteractions(userManagementService);
    }

    @Test
    void aUserIsLookedUpById() throws Exception {
        when(userManagementService.getUserByIdForAdmin(target.toString())).thenReturn(userDto("budi"));

        mockMvc.perform(get("/admin/users/{id}", target))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("budi"));
    }

    @Test
    void updatingAUserNamesTheAdminWhoDidIt() throws Exception {
        when(userManagementService.updateUserForAdmin(eq(target.toString()), any(AdminUpdateUserRequest.class), eq(admin)))
                .thenReturn(userDto("renamed"));

        mockMvc.perform(patch("/admin/users/{id}", target).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"renamed\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("renamed"));

        ArgumentCaptor<AdminUpdateUserRequest> request = ArgumentCaptor.forClass(AdminUpdateUserRequest.class);
        verify(userManagementService).updateUserForAdmin(eq(target.toString()), request.capture(), eq(admin));
        assertEquals("renamed", request.getValue().username());
        assertEquals(Role.ADMIN, request.getValue().role());
    }

    @Test
    void banningNeedsAReasonOfFiveToFiveHundredCharacters() throws Exception {
        when(userManagementService.banUserForAdmin(eq(target.toString()), any(BanUserRequest.class), eq(admin)))
                .thenReturn(userDto("budi"));

        mockMvc.perform(post("/admin/users/{id}/ban", target).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"spamming the feed\"}"))
                .andExpect(status().isOk());
        verify(userManagementService).banUserForAdmin(eq(target.toString()), eq(new BanUserRequest("spamming the feed")), eq(admin));

        mockMvc.perform(post("/admin/users/{id}/ban", target).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"no\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/admin/users/{id}/ban", target).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + "r".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/admin/users/{id}/ban", target)).andExpect(status().isBadRequest());
    }

    @Test
    void unbanningAcceptsABodyButDoesNotRequireOne() throws Exception {
        when(userManagementService.unbanUserForAdmin(eq(target.toString()), any())).thenReturn(userDto("budi"));

        mockMvc.perform(post("/admin/users/{id}/unban", target).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"appeal accepted\"}"))
                .andExpect(status().isOk());
        verify(userManagementService).unbanUserForAdmin(target.toString(), new UnbanUserRequest("appeal accepted"));

        mockMvc.perform(post("/admin/users/{id}/unban", target)).andExpect(status().isOk());
        verify(userManagementService).unbanUserForAdmin(eq(target.toString()), isNull());
    }

    @Test
    void forcingALogoutCutsTheSessionsOfThatUser() throws Exception {
        when(userManagementService.forceLogoutForAdmin(target.toString())).thenReturn(Operation.EXECUTED);

        mockMvc.perform(post("/admin/users/{id}/force-logout", target))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("EXECUTED"));
    }

    @Test
    void aBlankUserIdNeverReachesTheService() throws Exception {
        mockMvc.perform(get("/admin/users/ ")).andExpect(status().isBadRequest());

        verifyNoInteractions(userManagementService);
    }
}
