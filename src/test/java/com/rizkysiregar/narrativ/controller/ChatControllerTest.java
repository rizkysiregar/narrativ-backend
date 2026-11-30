package com.rizkysiregar.narrativ.controller;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.model.response.ChatTokenResponse;
import com.rizkysiregar.narrativ.model.response.DirectMessageResponse;
import com.rizkysiregar.narrativ.parameter.FeatureFlagService;
import com.rizkysiregar.narrativ.service.chat.ChatDirectMessageService;
import com.rizkysiregar.narrativ.service.chat.ChatTokenService;
import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ChatControllerTest {

    @Mock
    private ChatTokenService chatTokenService;
    @Mock
    private ChatDirectMessageService chatDirectMessageService;
    @Mock
    private FeatureFlagService featureFlagService;

    private MockMvc mockMvc;
    private UUID me;

    @BeforeEach
    void setUp() {
        mockMvc = ControllerTestSupport.standalone(new ChatController(chatTokenService, chatDirectMessageService, featureFlagService));
        me = ControllerTestSupport.authenticateAsUser();
    }

    @AfterEach
    void tearDown() {
        ControllerTestSupport.clearAuthentication();
    }

    @Test
    void aChatTokenIsIssuedForTheCallerWhileChatIsOn() throws Exception {
        when(chatTokenService.issueToken(me)).thenReturn(
                new ChatTokenResponse("tok", Instant.parse("2026-11-29T11:00:00Z"), "key", "https://chat", me.toString()));

        mockMvc.perform(post("/chat/token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("tok"))
                .andExpect(jsonPath("$.data.userId").value(me.toString()));
    }

    @Test
    void whenAnAdminSwitchedChatOffNoTokenIsIssued() throws Exception {
        doThrow(new BusinessException(GlobalMessage.CHAT_DISABLED, HttpStatus.FORBIDDEN)).when(featureFlagService).requireChatEnabled();

        mockMvc.perform(post("/chat/token")).andExpect(status().isForbidden());

        verifyNoInteractions(chatTokenService);
    }

    @Test
    void aDirectMessageIsOpenedBetweenTheCallerAndTheOtherUser() throws Exception {
        UUID other = UUID.randomUUID();
        when(chatDirectMessageService.open(me, other)).thenReturn(new DirectMessageResponse("channel-1"));

        mockMvc.perform(post("/chat/dm/{id}", other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.channelId").value("channel-1"));
    }

    @Test
    void aDirectMessageIsRefusedWhileChatIsOffAndForAnIdThatIsNoUuid() throws Exception {
        doThrow(new BusinessException(GlobalMessage.CHAT_DISABLED, HttpStatus.FORBIDDEN)).when(featureFlagService).requireChatEnabled();

        mockMvc.perform(post("/chat/dm/{id}", UUID.randomUUID())).andExpect(status().isForbidden());
        mockMvc.perform(post("/chat/dm/nope")).andExpect(status().isBadRequest());

        verifyNoInteractions(chatDirectMessageService);
    }
}
