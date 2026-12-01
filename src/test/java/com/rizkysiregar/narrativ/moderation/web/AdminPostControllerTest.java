package com.rizkysiregar.narrativ.moderation.web;

import com.rizkysiregar.narrativ.moderation.internal.AdminPostDTO;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.moderation.internal.AdminPostSearchRequest;
import com.rizkysiregar.narrativ.moderation.internal.ModerationReasonRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.moderation.internal.AdminContentModerationService;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminPostControllerTest {

    @Mock
    private AdminContentModerationService moderationService;

    private MockMvc mockMvc;
    private UUID admin;
    private final UUID postId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new AdminPostController(moderationService));
        admin = UUID.randomUUID();
        ControllerTestSupport.authenticateAs(admin, Role.ADMIN);
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    private AdminPostDTO postDto(String caption) {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        PostEntity post = PostEntity.builder().id(postId).user(author).caption(caption)
                .createdAt(LocalDateTime.of(2026, 11, 29, 10, 0)).build();
        return AdminPostDTO.from(post, List.of(), null);
    }

    @Test
    void theSearchHandsEveryFilterOverAndSortsNewestFirstByDefault() throws Exception {
        UUID author = UUID.randomUUID();
        when(moderationService.searchPosts(any(AdminPostSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PaginatedResponse<>(List.of(postDto("hi")), 0, 20, 1, 1, true));

        mockMvc.perform(get("/admin/posts").param("authorId", author.toString()).param("mediaType", "IMAGE")
                        .param("hasMedia", "true").param("moderationStatus", "ACTIVE").param("deleted", "false")
                        .param("keyword", "hi").param("createdFrom", "2026-11-01").param("createdTo", "2026-11-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].caption").value("hi"));

        ArgumentCaptor<AdminPostSearchRequest> request = ArgumentCaptor.forClass(AdminPostSearchRequest.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(moderationService).searchPosts(request.capture(), pageable.capture());
        assertEquals(new AdminPostSearchRequest(author.toString(), "IMAGE", true, "ACTIVE", false, "hi",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7)), request.getValue());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt"), pageable.getValue().getSort());
    }

    @Test
    void aPostIsOpenedByItsId() throws Exception {
        when(moderationService.getPost(postId.toString())).thenReturn(postDto("one"));

        mockMvc.perform(get("/admin/posts/{id}", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caption").value("one"));
    }

    @Test
    void aTakedownNeedsAReasonAndNamesTheAdmin() throws Exception {
        when(moderationService.takedownPost(eq(postId.toString()), any(ModerationReasonRequest.class), eq(admin)))
                .thenReturn(postDto("hidden"));

        mockMvc.perform(post("/admin/posts/{id}/takedown", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"against the rules\"}"))
                .andExpect(status().isOk());
        verify(moderationService).takedownPost(postId.toString(), new ModerationReasonRequest("against the rules"), admin);

        mockMvc.perform(post("/admin/posts/{id}/takedown", postId).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aRestoreNeedsNoBody() throws Exception {
        when(moderationService.restorePost(postId.toString())).thenReturn(postDto("back"));

        mockMvc.perform(post("/admin/posts/{id}/restore", postId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.caption").value("back"));
    }

    @Test
    void aHardDeleteNeedsAReasonAndNamesTheAdmin() throws Exception {
        when(moderationService.hardDeletePost(eq(postId.toString()), any(ModerationReasonRequest.class), eq(admin)))
                .thenReturn(Operation.DELETED);

        mockMvc.perform(post("/admin/posts/{id}/hard-delete", postId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"illegal content\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETED"));
        verify(moderationService).hardDeletePost(postId.toString(), new ModerationReasonRequest("illegal content"), admin);

        mockMvc.perform(post("/admin/posts/{id}/hard-delete", postId)).andExpect(status().isBadRequest());
    }

    @Test
    void aBlankPostIdNeverReachesTheService() throws Exception {
        mockMvc.perform(get("/admin/posts/ ")).andExpect(status().isBadRequest());

        verifyNoInteractions(moderationService);
    }
}
