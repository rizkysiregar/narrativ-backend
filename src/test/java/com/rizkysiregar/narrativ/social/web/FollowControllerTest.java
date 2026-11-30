package com.rizkysiregar.narrativ.social.web;

import com.rizkysiregar.narrativ.social.internal.FollowStatusResponse;
import com.rizkysiregar.narrativ.social.internal.FollowUserResponse;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.social.internal.FollowService;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class FollowControllerTest {

    @Mock
    private FollowService followService;

    private MockMvc mockMvc;
    private UUID me;
    private final UUID other = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new FollowController(followService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private PaginatedResponse<FollowUserResponse> pageOf(FollowUserResponse user) {
        return new PaginatedResponse<>(List.of(user), 2, 5, 11, 3, false);
    }

    @Test
    void followingSomeoneNamesThePersonInThePathAndTheCaller() throws Exception {
        when(followService.follow(other, me)).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/users/{id}/follow", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("CREATED"));
    }

    @Test
    void unfollowingUsesTheSamePathWithDelete() throws Exception {
        when(followService.unfollow(other, me)).thenReturn(Operation.DELETED);

        mockMvc.perform(delete("/users/{id}/follow", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));
    }

    @Test
    void aUserIdThatIsNotAUuidIsA400AndNothingReachesTheService() throws Exception {
        mockMvc.perform(post("/users/not-a-uuid/follow")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/users/not-a-uuid/followers")).andExpect(status().isBadRequest());

        verifyNoInteractions(followService);
    }

    @Test
    void followersAreAPageStartingAtZeroOfTwentyWhenNoPagingIsGiven() throws Exception {
        FollowUserResponse budi = new FollowUserResponse(UUID.randomUUID(), "budi", "Budi", "S", null);
        when(followService.getFollowers(other, me, 0, 20)).thenReturn(pageOf(budi));

        mockMvc.perform(get("/users/{id}/followers", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].username").value("budi"))
                .andExpect(jsonPath("$.data.totalElements").value(11));
    }

    @Test
    void followingPassesTheRequestedPageAndSizeThrough() throws Exception {
        FollowUserResponse ani = new FollowUserResponse(UUID.randomUUID(), "ani", "Ani", "S", null);
        when(followService.getFollowing(other, me, 2, 5)).thenReturn(pageOf(ani));

        mockMvc.perform(get("/users/{id}/following", other).param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].username").value("ani"))
                .andExpect(jsonPath("$.data.pageNumber").value(2));
    }

    @Test
    void theFollowStatusShowsWhetherTheCallerFollowsAndTheCounts() throws Exception {
        when(followService.getFollowStatus(other, me)).thenReturn(new FollowStatusResponse(true, 7, 3));

        mockMvc.perform(get("/users/{id}/follow-status", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.followerCount").value(7))
                .andExpect(jsonPath("$.data.followingCount").value(3));
        verify(followService).getFollowStatus(other, me);
    }
}
