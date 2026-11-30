package com.rizkysiregar.narrativ.feed.web;

import com.rizkysiregar.narrativ.feed.internal.PostFeedService;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.feed.internal.PostFeedResponse;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PostFeedControllerTest {

    @Mock
    private PostFeedService postFeedService;

    private MockMvc mockMvc;
    private UUID me;
    private final UUID postId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new PostFeedController(postFeedService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private PostFeedResponse feedPost(String caption) {
        return new PostFeedResponse(postId, "budi", caption, List.of(), LocalDateTime.of(2026, 11, 29, 10, 0), 3, 2, true);
    }

    private PaginatedResponse<PostFeedResponse> pageOf(String caption) {
        return new PaginatedResponse<>(List.of(feedPost(caption)), 0, 10, -1, -1, false, "next-cursor");
    }

    @Test
    void theHomeFeedStartsAtPageZeroOfTenWithoutACursor() throws Exception {
        when(postFeedService.getFollowingPosts(0, 10, null, me)).thenReturn(pageOf("hello"));

        mockMvc.perform(get("/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].caption").value("hello"))
                .andExpect(jsonPath("$.data.nextCursor").value("next-cursor"));
    }

    @Test
    void theHomeFeedAndItsFollowingAliasPassTheCursorThrough() throws Exception {
        when(postFeedService.getFollowingPosts(0, 5, "c1", me)).thenReturn(pageOf("a"));

        mockMvc.perform(get("/posts").param("size", "5").param("cursor", "c1")).andExpect(status().isOk());
        mockMvc.perform(get("/posts/following").param("size", "5").param("cursor", "c1")).andExpect(status().isOk());

        verify(postFeedService, org.mockito.Mockito.times(2)).getFollowingPosts(0, 5, "c1", me);
    }

    @Test
    void theExploreFeedKnowsMediaOnlyAndDefaultsItToOff() throws Exception {
        when(postFeedService.getExplorePosts(0, 10, null, me, false)).thenReturn(pageOf("a"));
        when(postFeedService.getExplorePosts(1, 20, "c2", me, true)).thenReturn(pageOf("b"));

        mockMvc.perform(get("/posts/explore")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].caption").value("a"));
        mockMvc.perform(get("/posts/explore").param("page", "1").param("size", "20").param("cursor", "c2").param("mediaOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].caption").value("b"));
    }

    @Test
    void searchingNeedsAQueryAndPagesByCursor() throws Exception {
        when(postFeedService.searchPosts("kopi", 10, null, me)).thenReturn(pageOf("kopi enak"));

        mockMvc.perform(get("/posts/search").param("q", "kopi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].caption").value("kopi enak"));
        mockMvc.perform(get("/posts/search")).andExpect(status().isBadRequest());
    }

    @Test
    void onePostIsOpenedByIdForTheViewer() throws Exception {
        when(postFeedService.getPostById(postId, me)).thenReturn(feedPost("one"));

        mockMvc.perform(get("/posts/{id}", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caption").value("one"))
                .andExpect(jsonPath("$.data.likeCount").value(3));
        mockMvc.perform(get("/posts/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void thePostsOfOneUserAreFoundByUsername() throws Exception {
        when(postFeedService.getAllPostByUserId(2, 10, "c3", "budi", me, true)).thenReturn(pageOf("mine"));

        mockMvc.perform(get("/posts/users/budi/posts").param("page", "2").param("cursor", "c3").param("mediaOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].caption").value("mine"));
    }
}
