package com.rizkysiregar.narrativ.social.web;

import com.rizkysiregar.narrativ.user.PublicUserDTO;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.social.internal.PublicUserService;
import com.rizkysiregar.narrativ.social.internal.UserSearchRequest;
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
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserSearchControllerTest {

    @Mock
    private PublicUserService publicUserService;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new UserSearchController(publicUserService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private PublicUserDTO budi() {
        return new PublicUserDTO("id-1", "budi", "Budi", "S", "Budi S", null, "Suka kopi");
    }

    @Test
    void listingUsersFiltersByTheUsernameAndPagesWithTheRequestedSort() throws Exception {
        when(publicUserService.search(any(UserSearchRequest.class), eq(me), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(budi()), 1, 5, 6, 2, true));

        mockMvc.perform(get("/users").param("username", "bud").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].username").value("budi"));

        ArgumentCaptor<UserSearchRequest> request = ArgumentCaptor.forClass(UserSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(publicUserService).search(request.capture(), eq(me), pageable.capture());
        assertEquals("bud", request.getValue().username());
        assertEquals(1, pageable.getValue().getPageNumber());
        assertEquals(5, pageable.getValue().getPageSize());
    }

    @Test
    void searchingPeopleNeedsAQueryAndDefaultsToTheFirstTwentyResults() throws Exception {
        when(publicUserService.searchUsers("bud", me, 0, 20))
                .thenReturn(new PaginatedResponse<>(List.of(budi()), 0, 20, 1, 1, true));

        mockMvc.perform(get("/users/search").param("q", "bud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].fullName").value("Budi S"));
        mockMvc.perform(get("/users/search")).andExpect(status().isBadRequest());
    }

    @Test
    void aProfileCanBeLookedUpByUsernameOrById() throws Exception {
        when(publicUserService.getUserByUsername("budi", me)).thenReturn(budi());
        when(publicUserService.getUserById("id-1", me)).thenReturn(budi());

        mockMvc.perform(get("/users/by-username/budi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("budi"));
        mockMvc.perform(get("/users/id-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("id-1"));
    }

    @Test
    void theLookupsNeverExposeAnEmailOrPhoneNumber() throws Exception {
        when(publicUserService.getUserById("id-1", me)).thenReturn(budi());

        mockMvc.perform(get("/users/id-1"))
                .andExpect(jsonPath("$.data.email").doesNotExist())
                .andExpect(jsonPath("$.data.phoneNumber").doesNotExist());
    }

    @Test
    void aBlankUsernameInThePathNeverReachesTheService() throws Exception {
        mockMvc.perform(get("/users/by-username/ ")).andExpect(status().isBadRequest());

        verifyNoInteractions(publicUserService);
    }
}
