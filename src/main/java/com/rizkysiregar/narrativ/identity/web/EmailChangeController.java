package com.rizkysiregar.narrativ.identity.web;

import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.identity.internal.ChangeEmailOtpRequest;
import com.rizkysiregar.narrativ.identity.internal.ConfirmEmailChangeRequest;
import com.rizkysiregar.narrativ.identity.internal.EmailChangeService;
import com.rizkysiregar.narrativ.identity.internal.LoginResponse;
import com.rizkysiregar.narrativ.identity.internal.SentOtpDTO;
import com.rizkysiregar.narrativ.identity.internal.WebSessionCookie;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Changing the email of the own account: an OTP to the new address, then the proof of ownership, then a new session
 * (D23 in docs/modulith-migration.md). It lives with the OTP and session logic of the identity module; the paths stay
 * under the account's {@code /users/me}.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/users/me")
// the tag these endpoints had while they lived in UserAccountController, so the OpenAPI document (and the clients
// generated from it) stay the same
@Tag(name = "user-account-controller")
public class EmailChangeController {

    private final EmailChangeService emailChangeService;
    private final WebSessionCookie webSessionCookie;

    @Operation(summary = "Send an OTP to the new email of the account",
            description = "Step 1 of an email change. 400 when it is the current email or another account has it, 429 within a minute of the previous OTP")
    @PostMapping("/email/otp")
    public SentOtpDTO sendEmailChangeOtp(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody ChangeEmailOtpRequest request
    ) {
        return emailChangeService.sendOtp(currentUser.getUserId(), request.email());
    }

    @Operation(summary = "Change the email of the account",
            description = "Step 2: the OTP sent to the new email plus the current password, or a fresh Google id token for an account that signs in with Google. Every other session is ended; the answer is a new token pair for this device (a web client gets the refresh token as an HttpOnly cookie)")
    @PostMapping("/email")
    public LoginResponse confirmEmailChange(
            @AuthenticationPrincipal UserPrincipal currentUser,
            @Valid @RequestBody ConfirmEmailChangeRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        return webSessionCookie.deliver(emailChangeService.confirm(currentUser.getUserId(), request), httpRequest, httpResponse);
    }
}
