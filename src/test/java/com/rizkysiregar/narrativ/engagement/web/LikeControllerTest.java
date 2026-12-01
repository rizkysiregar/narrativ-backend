package com.rizkysiregar.narrativ.engagement.web;

import com.rizkysiregar.narrativ.engagement.internal.PostLikeCountDTO;
import com.rizkysiregar.narrativ.engagement.internal.LikeDislikeService;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class LikeControllerTest {

    @Mock
    private LikeDislikeService likeDislikeService;

    private MockMvc mockMvc;
    private UUID me;
    private final UUID postId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new LikeController(likeDislikeService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void likingAPostNamesThePostAndTheCaller() throws Exception {
        when(likeDislikeService.likePost(postId, me)).thenReturn(Operation.LIKED);

        mockMvc.perform(post("/posts/{id}/like", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("LIKED"));
    }

    @Test
    void undoingALikeIsADeleteOnTheDislikePath() throws Exception {
        when(likeDislikeService.dislikePost(postId, me)).thenReturn(Operation.DISLIKED);

        mockMvc.perform(delete("/posts/{id}/dislike", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DISLIKED"));
    }

    @Test
    void theLikeCountOfAPostNeedsNoLogin() throws Exception {
        ControllerTestSupport.clearAuthentication();
        when(likeDislikeService.getLikePostCount(postId)).thenReturn(new PostLikeCountDTO(42L));

        mockMvc.perform(get("/posts/{id}/likes/count", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.likesCount").value(42));
    }

    @Test
    void aPostIdThatIsNotAUuidIsA400AndNothingReachesTheService() throws Exception {
        mockMvc.perform(post("/posts/abc/like")).andExpect(status().isBadRequest());
        mockMvc.perform(delete("/posts/abc/dislike")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/posts/abc/likes/count")).andExpect(status().isBadRequest());

        verifyNoInteractions(likeDislikeService);
    }
}
