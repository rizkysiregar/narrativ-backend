package com.rizkysiregar.narrativ.social.web;

import com.rizkysiregar.narrativ.social.internal.FollowUserResponse;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.social.internal.UserBlockService;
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

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class UserBlockControllerTest {

    @Mock
    private UserBlockService userBlockService;

    private MockMvc mockMvc;
    private UUID me;
    private final UUID other = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new UserBlockController(userBlockService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void blockingPutsTheCallerFirstAndThePersonInThePathSecond() throws Exception {
        when(userBlockService.block(me, other)).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/users/{id}/block", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("CREATED"));
    }

    @Test
    void unblockingKeepsTheSameOrder() throws Exception {
        when(userBlockService.unblock(me, other)).thenReturn(Operation.DELETED);

        mockMvc.perform(delete("/users/{id}/block", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));
    }

    @Test
    void theBlockedListIsThePageOfTheCallerWithDefaultsOfZeroAndTwenty() throws Exception {
        FollowUserResponse budi = new FollowUserResponse(UUID.randomUUID(), "budi", "Budi", "S", null);
        when(userBlockService.getBlockedUsers(me, 0, 20))
                .thenReturn(new PaginatedResponse<>(List.of(budi), 0, 20, 1, 1, true));

        mockMvc.perform(get("/users/me/blocks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].username").value("budi"));
    }

    @Test
    void theBlockedListPassesTheRequestedPageThrough() throws Exception {
        when(userBlockService.getBlockedUsers(me, 3, 10))
                .thenReturn(new PaginatedResponse<>(List.of(), 3, 10, 0, 0, true));

        mockMvc.perform(get("/users/me/blocks").param("page", "3").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageNumber").value(3));
    }

    @Test
    void aUserIdThatIsNotAUuidIsA400AndNothingReachesTheService() throws Exception {
        mockMvc.perform(post("/users/nobody/block")).andExpect(status().isBadRequest());
        mockMvc.perform(delete("/users/nobody/block")).andExpect(status().isBadRequest());

        verifyNoInteractions(userBlockService);
    }
}
