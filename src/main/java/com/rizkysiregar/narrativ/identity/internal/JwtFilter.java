package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.common.web.RequestTraceFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rizkysiregar.narrativ.common.constant.Constants;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.web.BaseResponse;
import com.rizkysiregar.narrativ.identity.internal.JWTService;
import com.rizkysiregar.narrativ.user.BanMessages;
import com.rizkysiregar.narrativ.identity.internal.UserDetailsServiceImpl;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtFilter extends OncePerRequestFilter {

    private final JWTService jwtService;
    private final UserDetailsServiceImpl userDetailsService;
    private final ObjectMapper objectMapper;

    /**
     * The public auth endpoints (login, refresh, google, register, otp, ...) decide for themselves, so an
     * Authorization header that a client still holds (an expired token from an earlier session, one pasted
     * into Swagger) must not answer for them: it would hide the real result, e.g. that the account is banned.
     * Only register-admin needs the caller to be authenticated.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = contextPath != null && uri.startsWith(contextPath) ? uri.substring(contextPath.length()) : uri;
        // the public legal pages never look at a token either: a stale one must not turn a page into a 401
        return Constants.LEGAL_PAGES.contains(path)
                || (path.startsWith("/auth/") && !path.startsWith("/auth/register-admin"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String token = extractBearerToken(request);

        if (token == null) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            UUID userId = jwtService.extractUserId(token);

            if (SecurityContextHolder.getContext().getAuthentication() == null) {
                UserPrincipal principal = userDetailsService.loadUserById(userId);
                String username = principal.getUsername();

                validateUserIsEnabled(principal);

                if (principal.isBanned()) {
                    log.warn("AUTH.JWT.REJECTED reason=banned username={}", username);
                    BusinessException banned = BanMessages.bannedException(principal.getBanReason());
                    BaseResponse<Void> body = BaseResponse.error(banned.getGlobalMessage(), banned.getArgs());
                    writeUnauthorizedResponse(response, body);
                    return;
                }

                if (jwtService.validateToken(token, principal)) {
                    UsernamePasswordAuthenticationToken authToken =
                            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());

                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                    MDC.put(RequestTraceFilter.USER_ID_MDC_KEY, username);
                }
            }

            filterChain.doFilter(request, response);
        } catch (DisabledException exception) {
            log.warn("AUTH.JWT.REJECTED reason=disabled detail={}", exception.getMessage());
            writeUnauthorizedResponse(response, GlobalMessage.USER_DISABLED);
        } catch (UsernameNotFoundException exception) {
            log.warn("AUTH.JWT.REJECTED reason=user_not_found detail={}", exception.getMessage());
            writeUnauthorizedResponse(response, GlobalMessage.BAD_CREDENTIALS);
        } catch (JwtException | IllegalArgumentException exception) {
            log.warn("AUTH.JWT.REJECTED reason=invalid_token detail={}", exception.getMessage());
            writeUnauthorizedResponse(response, GlobalMessage.UNAUTHORIZED);
        }
    }

    private String extractBearerToken(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }

        return authHeader.substring(7);
    }

    private void validateUserIsEnabled(UserPrincipal userDetails) {
        if (!userDetails.isEnabled()) {
            throw new DisabledException("User is disabled");
        }
    }

    private void writeUnauthorizedResponse(HttpServletResponse response, GlobalMessage message) throws IOException {
        writeUnauthorizedResponse(response, BaseResponse.error(message));
    }

    private void writeUnauthorizedResponse(HttpServletResponse response, BaseResponse<?> body) throws IOException {
        if (response.isCommitted()) {
            return;
        }

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");

        objectMapper.writeValue(response.getWriter(), body);
    }
}
