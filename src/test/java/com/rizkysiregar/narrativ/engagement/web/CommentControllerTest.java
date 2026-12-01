package com.rizkysiregar.narrativ.engagement.web;

import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.engagement.internal.CommentResponse;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.engagement.internal.CommentService;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CommentControllerTest {

    @Mock
    private CommentService commentService;

    private MockMvc mockMvc;
    private UUID me;
    private final UUID postId = UUID.randomUUID();
    private final UUID commentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new CommentController(commentService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private CommentResponse comment(String text) {
        return new CommentResponse(commentId, UUID.randomUUID(), "budi", null, text, ModerationStatus.ACTIVE, null,
                Instant.parse("2026-11-29T10:00:00Z"), null, null, null, null, 0L);
    }

    @Test
    void addingACommentPassesTheContentTheParentAndTheQuoteWithTheCallerAndThePost() throws Exception {
        UUID parent = UUID.randomUUID();
        when(commentService.addComment(postId, me, "nice", parent, "a quote")).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/posts/{id}/comments", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"nice\",\"parentId\":\"" + parent + "\",\"quoteText\":\"a quote\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("CREATED"));
    }

    @Test
    void aTopLevelCommentHasNoParentAndNoQuote() throws Exception {
        when(commentService.addComment(postId, me, "nice", null, null)).thenReturn(Operation.CREATED);

        mockMvc.perform(post("/posts/{id}/comments", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"nice\"}"))
                .andExpect(status().isOk());
        verify(commentService).addComment(postId, me, "nice", null, null);
    }

    @Test
    void aBlankOrTooLongCommentIsRefusedBeforeTheService() throws Exception {
        mockMvc.perform(post("/posts/{id}/comments", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/posts/{id}/comments", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + "x".repeat(256) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/posts/{id}/comments", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"ok\",\"quoteText\":\"" + "q".repeat(301) + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(commentService);
    }

    @Test
    void pinningNeedsTheCommentIdInTheBodyAndTheCallerAsRequester() throws Exception {
        when(commentService.pinComment(postId, commentId, me)).thenReturn(Operation.UPDATED);

        mockMvc.perform(put("/posts/{id}/pinned-comment", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commentId\":\"" + commentId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("UPDATED"));
        mockMvc.perform(put("/posts/{id}/pinned-comment", postId).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unpinningAndDeletingActAsTheCaller() throws Exception {
        when(commentService.unpinComment(postId, me)).thenReturn(Operation.DELETED);
        when(commentService.deleteComment(commentId, me)).thenReturn(Operation.DELETED);

        mockMvc.perform(delete("/posts/{id}/pinned-comment", postId)).andExpect(status().isOk());
        mockMvc.perform(delete("/comments/{id}", commentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));
    }

    @Test
    void theCommentsOfAPostAreAPageOfTenForTheViewer() throws Exception {
        when(commentService.getComment(postId, 0, 10, me))
                .thenReturn(new PaginatedResponse<>(List.of(comment("first")), 0, 10, 1, 1, true));

        mockMvc.perform(get("/posts/{id}/comments", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].commentContent").value("first"));
    }

    @Test
    void theRepliesOfACommentArePagedAndAlsoAvailableAsOneList() throws Exception {
        when(commentService.getRepliesPage(commentId, 1, 5, me))
                .thenReturn(new PaginatedResponse<>(List.of(comment("reply")), 1, 5, 6, 2, true));
        when(commentService.getReplies(commentId, me)).thenReturn(List.of(comment("reply")));

        mockMvc.perform(get("/comments/{id}/replies", commentId).param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].commentContent").value("reply"))
                .andExpect(jsonPath("$.data.pageNumber").value(1));
        mockMvc.perform(get("/replies/{id}", commentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].commentContent").value("reply"));
    }

    @Test
    void anIdThatIsNotAUuidIsA400() throws Exception {
        mockMvc.perform(delete("/comments/nope")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/posts/nope/comments")).andExpect(status().isBadRequest());

        verifyNoInteractions(commentService);
    }
}
