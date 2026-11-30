package com.rizkysiregar.narrativ.moderation.web;

import com.rizkysiregar.narrativ.moderation.internal.AdminCommentDTO;
import com.rizkysiregar.narrativ.engagement.entity.CommentEntity;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.moderation.internal.AdminCommentSearchRequest;
import com.rizkysiregar.narrativ.moderation.internal.ModerationReasonRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.moderation.internal.AdminContentModerationService;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminCommentControllerTest {

    @Mock
    private AdminContentModerationService moderationService;

    private MockMvc mockMvc;
    private UUID admin;
    private final UUID commentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminCommentController(moderationService));
        admin = UUID.randomUUID();
        ControllerTestSupport.authenticateAs(admin, Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminCommentDTO commentDto(String content) {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("commenter");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(author).build();
        return AdminCommentDTO.from(CommentEntity.builder().id(commentId).user(author).post(post).content(content).build());
    }

    @Test
    void theSearchHandsEveryFilterOverAndSortsNewestFirstByDefault() throws Exception {
        UUID post = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        when(moderationService.searchComments(any(AdminCommentSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(commentDto("rude")), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/comments").param("postId", post.toString()).param("authorId", author.toString())
                        .param("moderationStatus", "ACTIVE").param("keyword", "rude"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].content").value("rude"));

        ArgumentCaptor<AdminCommentSearchRequest> request = ArgumentCaptor.forClass(AdminCommentSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(moderationService).searchComments(request.capture(), pageable.capture());
        assertEquals(new AdminCommentSearchRequest(post.toString(), author.toString(), "ACTIVE", "rude"), request.getValue());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void aTakedownNeedsAReasonAndNamesTheAdmin() throws Exception {
        when(moderationService.takedownComment(eq(commentId.toString()), any(ModerationReasonRequest.class), eq(admin)))
                .thenReturn(commentDto("rude"));

        mockMvc.perform(post("/admin/comments/{id}/takedown", commentId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"abusive language\"}"))
                .andExpect(status().isOk());
        verify(moderationService).takedownComment(commentId.toString(), new ModerationReasonRequest("abusive language"), admin);

        mockMvc.perform(post("/admin/comments/{id}/takedown", commentId).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aRestoreNeedsNoBody() throws Exception {
        when(moderationService.restoreComment(commentId.toString())).thenReturn(commentDto("fine"));

        mockMvc.perform(post("/admin/comments/{id}/restore", commentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("fine"));
    }
}
