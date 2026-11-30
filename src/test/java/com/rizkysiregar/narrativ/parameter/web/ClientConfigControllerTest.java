package com.rizkysiregar.narrativ.parameter.web;

import com.rizkysiregar.narrativ.common.constant.Constants;
import com.rizkysiregar.narrativ.parameter.web.ClientConfigResponse;
import com.rizkysiregar.narrativ.parameter.FeatureFlagService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientConfigControllerTest {

    @Test
    void clientConfig_ReportsTheChatSwitch() {
        FeatureFlagService flags = mock(FeatureFlagService.class);
        when(flags.isChatEnabled()).thenReturn(false);

        assertThat(new ClientConfigController(flags).clientConfig())
                .isEqualTo(new ClientConfigResponse(new ClientConfigResponse.Features(false)));
    }

    @Test
    void clientConfig_IsReachableWithoutLogin() {
        assertThat(Constants.JWT_WHITELIST).contains("/config/client");
    }
}
