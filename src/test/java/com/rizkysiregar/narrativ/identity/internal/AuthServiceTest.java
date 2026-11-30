package com.rizkysiregar.narrativ.identity.internal;


import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.social.web.UserSearchRequest;
import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.social.internal.UserBlockRepository;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import org.springframework.http.HttpStatus;
import com.rizkysiregar.narrativ.identity.internal.GoogleUserInfo;
import com.rizkysiregar.narrativ.user.internal.UserDetailDTO;
import com.rizkysiregar.narrativ.identity.internal.LoginResponse;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.model.request.*;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.identity.internal.GoogleTokenVerifierService;
import com.rizkysiregar.narrativ.identity.internal.LoginAttemptGuard;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.common.util.RedisUtil;
import com.rizkysiregar.narrativ.user.UsernameGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.rizkysiregar.narrativ.user.PublicUserDTO;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import com.rizkysiregar.narrativ.identity.internal.IRegistrationOtpService;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

@ExtendWith(MockitoExtension.class)
public class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JWTService jwtService;

    @Mock
    private RedisUtil redisUtil;

    @Mock
    private GoogleTokenVerifierService googleTokenVerifierService;

    @Mock
    private UsernameGenerator usernameGenerator;

    @Mock
    private AuditLogService auditLogService;
    @Mock
    private UserBlockRepository userBlockRepository;
    @Mock
    private ProfileImageUrlResolver profileImageUrlResolver;
    @Mock
    private IRegistrationOtpService registrationOtpService;
    @Mock
    private LoginAttemptGuard loginAttemptGuard;

    @InjectMocks
    private AuthService authService;


    @BeforeEach
    void setup() {
        // additional setup if needed
    }


    @Test
    void testRegister_Success() {
        // Arrange
        UserEntity userEntity = new UserEntity();
        userEntity.setUsername("testuser");
        userEntity.setPassword("password");

        RegisterUserRequest request = new RegisterUserRequest();
        request.setUsername("testuser");
        request.setPassword("password");
        request.setEmail("test@mail.com");
        request.setFirstName("John");
        request.setLastName("Doe");

        when(userRepository.save(any(UserEntity.class)))
                .thenReturn(userEntity);

        // Act
        Operation result = authService.register(request, false);

        // Assert
        assertNotNull(result);
        assertEquals(Operation.CREATED, result);
        verify(userRepository, times(1))
                .save(any(UserEntity.class));
        verifyNoInteractions(auditLogService);
    }

    private RegisterUserRequest registerRequest(String token) {
        RegisterUserRequest request = new RegisterUserRequest();
        request.setUsername("testuser");
        request.setPassword("password");
        request.setEmail("test@mail.com");
        request.setFirstName("John");
        request.setLastName("Doe");
        request.setRegistrationToken(token);
        return request;
    }

    @Test
    void testRegister_VerificationOn_ConsumesTheTokenBeforeSaving() {
        when(registrationOtpService.isVerificationRequired()).thenReturn(true);
        when(userRepository.save(any(UserEntity.class))).thenReturn(new UserEntity());

        assertEquals(Operation.CREATED, authService.register(registerRequest("token-1"), false));

        var order = inOrder(registrationOtpService, userRepository);
        order.verify(registrationOtpService).consumeRegistrationToken("test@mail.com", "token-1");
        order.verify(userRepository).save(any(UserEntity.class));
    }

    @Test
    void testRegister_VerificationOn_BadTokenCreatesNoUser() {
        when(registrationOtpService.isVerificationRequired()).thenReturn(true);
        doThrow(new BusinessException(GlobalMessage.EMAIL_NOT_VERIFIED, HttpStatus.BAD_REQUEST))
                .when(registrationOtpService).consumeRegistrationToken("test@mail.com", null);

        assertThrows(BusinessException.class, () -> authService.register(registerRequest(null), false));

        verify(userRepository, never()).save(any());
    }

    @Test
    void testRegister_VerificationOn_TakenUsernameKeepsTheToken() {
        lenient().when(registrationOtpService.isVerificationRequired()).thenReturn(true);
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(new UserEntity()));

        assertThrows(BusinessException.class, () -> authService.register(registerRequest("token-1"), false));

        // the user can fix the username and register again with the same verified email
        verify(registrationOtpService, never()).consumeRegistrationToken(any(), any());
    }

    @Test
    void testRegister_VerificationOff_NeedsNoToken() {
        when(registrationOtpService.isVerificationRequired()).thenReturn(false);
        when(userRepository.save(any(UserEntity.class))).thenReturn(new UserEntity());

        assertEquals(Operation.CREATED, authService.register(registerRequest(null), false));

        verify(registrationOtpService, never()).consumeRegistrationToken(any(), any());
    }

    @Test
    void testRegisterAdmin_NeedsNoToken() {
        lenient().when(registrationOtpService.isVerificationRequired()).thenReturn(true);
        UserEntity saved = new UserEntity();
        saved.setId(UUID.randomUUID());
        when(userRepository.save(any(UserEntity.class))).thenReturn(saved);

        authService.register(registerRequest(null), true);

        verify(registrationOtpService, never()).consumeRegistrationToken(any(), any());
    }

    @Test
    void testRegisterAdmin_RecordsAuditLog() {
        UUID newAdminId = UUID.randomUUID();
        UserEntity saved = new UserEntity();
        saved.setId(newAdminId);
        saved.setUsername("newadmin");
        when(userRepository.save(any(UserEntity.class))).thenReturn(saved);

        RegisterUserRequest request = new RegisterUserRequest();
        request.setUsername("newadmin");
        request.setPassword("password");
        request.setEmail("admin@mail.com");
        request.setFirstName("New");
        request.setLastName("Admin");

        Operation result = authService.register(request, true);

        assertEquals(Operation.CREATED, result);
        verify(auditLogService).record(
                eq(AdminAuditAction.ADMIN_REGISTER),
                eq(AuditTargetType.USER),
                eq(newAdminId.toString()),
                isNull(),
                any());
    }

    @Test
    void testLogin_Success() {
        // Arrange
        UserLoginRequest loginRequest = new UserLoginRequest();
        loginRequest.setUsername("testuser");
        loginRequest.setPassword("password");

        Authentication authentication = mock(Authentication.class);
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);

        UserEntity userEntity = new UserEntity();
        UUID userId = UUID.randomUUID();
        userEntity.setId(userId);
        userEntity.setUsername("testuser");

        when(userRepository.findByUsername("testuser"))
                .thenReturn(Optional.of(userEntity));

        when(jwtService.generateToken(anyString(), any(UUID.class), any(Role.class))).thenReturn("mockedToken");

        // Act
        LoginResponse result = authService.login(loginRequest);


        // Assert
        assertNotNull(result);
        assertEquals("mockedToken", result.getToken());
        assertEquals("testuser", result.getUsername());
        assertEquals(userId.toString(), result.getUserId());


        verify(authenticationManager).authenticate(any());
        verify(userRepository).findByUsername("testuser");
    }


    @Test
    void adminLogin_userAccountIsRefusedWithoutASession() {
        UserLoginRequest loginRequest = new UserLoginRequest();
        loginRequest.setUsername("testuser");
        loginRequest.setPassword("password");
        Authentication authentication = mock(Authentication.class);
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("testuser");
        user.setRole(Role.USER);
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(user));

        BusinessException e = assertThrows(BusinessException.class, () -> authService.adminLogin(loginRequest));

        assertEquals(HttpStatus.FORBIDDEN, e.getHttpStatus());
        // no refresh token was stored for an account that may not use the admin login
        verify(redisUtil, never()).set(anyString(), any(), anyLong());
        verify(jwtService, never()).generateToken(any(), any(), any());
    }

    @Test
    void refreshTokensAreStoredOnlyAsTheirHash() {
        String hash = AuthService.hashToken("2b0c2a3e-1111-2222-3333-444455556666");

        assertEquals(64, hash.length());
        assertFalse(hash.contains("2b0c2a3e"));
        assertEquals(hash, AuthService.hashToken("2b0c2a3e-1111-2222-3333-444455556666"));
    }

    @Test
    void register_storesTheEmailInLowerCase() {
        RegisterUserRequest request = new RegisterUserRequest();
        request.setUsername("testuser");
        request.setPassword("password");
        request.setEmail("  Test@Mail.COM ");
        request.setFirstName("John");
        request.setLastName("Doe");
        when(userRepository.save(any(UserEntity.class))).thenAnswer(inv -> {
            UserEntity saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        authService.register(request, false);

        verify(userRepository).findByEmail("test@mail.com");
        ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).save(saved.capture());
        assertEquals("test@mail.com", saved.getValue().getEmail());
        assertNull(saved.getValue().getProfileImage());
    }

    private static final String INVALID_RESET_TOKEN_MESSAGE =
            "The password reset link is no longer valid or has already been used.";

    private ResetPasswordRequest resetRequest(String email, String token) {
        return ResetPasswordRequest.builder()
                .email(email)
                .resetToken(token)
                .newPassword("newPass")
                .build();
    }

    @Test
    void login_WrongPassword_CountsAFailureForTheAccount() {
        UserLoginRequest loginRequest = new UserLoginRequest();
        loginRequest.setUsername("testuser");
        loginRequest.setPassword("wrong");
        when(authenticationManager.authenticate(any())).thenThrow(new org.springframework.security.authentication.BadCredentialsException("bad"));

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class, () -> authService.login(loginRequest));

        verify(loginAttemptGuard).assertNotLocked("testuser");
        verify(loginAttemptGuard).recordFailure("testuser");
        verify(loginAttemptGuard, never()).reset(anyString());
    }

    @Test
    void login_AccountPaused_RefusesBeforeCheckingThePassword() {
        UserLoginRequest loginRequest = new UserLoginRequest();
        loginRequest.setUsername("testuser");
        loginRequest.setPassword("password");
        doThrow(new BusinessException(GlobalMessage.LOGIN_LOCKED, HttpStatus.TOO_MANY_REQUESTS, 15L))
                .when(loginAttemptGuard).assertNotLocked("testuser");

        BusinessException exception = assertThrows(BusinessException.class, () -> authService.login(loginRequest));

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getHttpStatus());
        verify(authenticationManager, never()).authenticate(any());
    }

    @Test
    void login_RightPassword_StartsTheCountOver() {
        UserLoginRequest loginRequest = new UserLoginRequest();
        loginRequest.setUsername("testuser");
        loginRequest.setPassword("password");
        Authentication authentication = mock(Authentication.class);
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        UserEntity userEntity = new UserEntity();
        userEntity.setId(UUID.randomUUID());
        userEntity.setUsername("testuser");
        userEntity.setRole(Role.USER);
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(userEntity));
        when(jwtService.generateToken(anyString(), any(UUID.class), any(Role.class))).thenReturn("token");

        authService.login(loginRequest);

        verify(loginAttemptGuard).reset("testuser");
        verify(loginAttemptGuard, never()).recordFailure(anyString());
    }

    @Test
    void testConfirmResetPassword_Success() {
        // Arrange
        ResetPasswordRequest request = resetRequest("user@example.com", "token-123");

        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setEmail("user@example.com");
        user.setPassword("old");

        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(redisUtil.get("reset_token:".concat("user@example.com"))).thenReturn("token-123");

        // Act
        Operation result = authService.confirmResetPassword(request);

        // Assert
        assertEquals(Operation.UPDATED, result);
        assertNotEquals("old", user.getPassword());
        verify(userRepository).save(user);
        // one time use
        verify(redisUtil).delete("reset_token:user@example.com");
        // proven through the email: a pause from wrong passwords ends
        verify(loginAttemptGuard).reset(user.getUsername());
        // every session of the account is logged out
        verify(redisUtil).membersOfSet("user_refresh_tokens:" + userId);
        verify(redisUtil).delete("user_refresh_tokens:" + userId);
    }

    @Test
    void testConfirmResetPassword_UnknownEmailLooksLikeABadToken() {
        // no token was ever issued for this email, and nothing reveals whether the email is registered
        ResetPasswordRequest request = resetRequest("missing@example.com", "token-123");

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.confirmResetPassword(request));
        assertEquals(INVALID_RESET_TOKEN_MESSAGE, ex.getMessage());
        verify(userRepository, never()).findByEmail(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void testConfirmResetPassword_TokenMissing() {
        ResetPasswordRequest request = resetRequest("user@example.com", "token-123");
        when(redisUtil.get("reset_token:".concat("user@example.com"))).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.confirmResetPassword(request));
        assertEquals(INVALID_RESET_TOKEN_MESSAGE, ex.getMessage());
        verify(userRepository, never()).save(any());
    }

    @Test
    void testConfirmResetPassword_TokenMismatchKeepsTheRealToken() {
        ResetPasswordRequest request = resetRequest("user@example.com", "token-ABC");
        when(redisUtil.get("reset_token:".concat("user@example.com"))).thenReturn("token-123");

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.confirmResetPassword(request));
        assertEquals(INVALID_RESET_TOKEN_MESSAGE, ex.getMessage());
        verify(userRepository, never()).save(any());
        // a wrong guess must not burn the token of the real owner
        verify(redisUtil, never()).delete("reset_token:user@example.com");
    }

    @Test
    void testConfirmResetPassword_DeletedAccountCannotBeReset() {
        ResetPasswordRequest request = resetRequest("gone@example.com", "token-123");
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setEmail("gone@example.com");
        user.setDeleted(true);
        when(redisUtil.get("reset_token:gone@example.com")).thenReturn("token-123");
        when(userRepository.findByEmail("gone@example.com")).thenReturn(Optional.of(user));

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.confirmResetPassword(request));
        assertEquals(INVALID_RESET_TOKEN_MESSAGE, ex.getMessage());
        verify(userRepository, never()).save(any());
        verify(redisUtil).delete("reset_token:gone@example.com");
    }

    @Test
    void testGetUserById_Success() {
        // Arrange
        UUID id = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername("john");
        user.setEmail("john@example.com");
        user.setFirstName("John");
        user.setLastName("Doe");
        user.setPhoneNumber("123");
        user.setProfileImage("img.png");

        when(userRepository.findActiveById(id)).thenReturn(Optional.of(user));
        when(profileImageUrlResolver.resolve("img.png")).thenReturn("https://cdn/img.png");

        // Act
        PublicUserDTO dto = authService.getUserById(id.toString(), UUID.randomUUID());

        // Assert
        assertNotNull(dto);
        assertEquals(id.toString(), dto.id());
        assertEquals("john", dto.username());
        assertEquals("John Doe", dto.fullName());
        assertEquals("https://cdn/img.png", dto.profileImageUrl());
    }

    @Test
    void testGetUserById_NotFound() {
        // Arrange
        UUID id = UUID.randomUUID();
        when(userRepository.findActiveById(id)).thenReturn(Optional.empty());

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () -> authService.getUserById(id.toString(), UUID.randomUUID()));
        assertEquals("Oops, the data you are looking for was not found.", ex.getMessage());
    }

    @Test
    void getUserByUsername_FindsTheActiveUser() {
        UUID id = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername("john");
        user.setFirstName("John");
        user.setLastName("Doe");
        when(userRepository.findActiveByUsername("John")).thenReturn(Optional.of(user));

        PublicUserDTO dto = authService.getUserByUsername("John", UUID.randomUUID());

        assertEquals(id.toString(), dto.id());
        assertEquals("john", dto.username());
    }

    @Test
    void getUserByUsername_NotFound_WhenMissingOrBlocked() {
        UUID viewer = UUID.randomUUID();
        UserEntity blocked = new UserEntity();
        blocked.setId(UUID.randomUUID());
        blocked.setUsername("blocked");
        when(userRepository.findActiveByUsername("ghost")).thenReturn(Optional.empty());
        when(userRepository.findActiveByUsername("blocked")).thenReturn(Optional.of(blocked));
        when(userBlockRepository.existsBetween(viewer, blocked.getId())).thenReturn(true);

        BusinessException missing = assertThrows(BusinessException.class, () -> authService.getUserByUsername("ghost", viewer));
        BusinessException hidden = assertThrows(BusinessException.class, () -> authService.getUserByUsername("blocked", viewer));
        assertEquals(HttpStatus.NOT_FOUND, missing.getHttpStatus());
        assertEquals(HttpStatus.NOT_FOUND, hidden.getHttpStatus());
    }

    @Test
    void testGetUserById_InvalidUUID() {
        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () -> authService.getUserById("invalid-uuid", UUID.randomUUID()));
        assertEquals("Sorry, we could not process your data. Please check your input.", ex.getMessage());
    }

    @Test
    void testSearch_Success() {
        // Arrange
        UserSearchRequest request = new UserSearchRequest("john");
        Pageable pageable = PageRequest.of(0, 10);

        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("johnny");
        user.setEmail("johnny@example.com");
        user.setFirstName("John");
        user.setLastName("Doe");

        PageImpl<UserEntity> page = new PageImpl<>(java.util.List.of(user), pageable, 1);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable))).thenReturn(page);

        // Act
        PaginatedResponse<PublicUserDTO> result = authService.search(request, UUID.randomUUID(), pageable);

        // Assert
        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals("johnny", result.getContent().get(0).username());
    }

    @Test
    void testSearch_NotFound() {
        // Arrange
        UserSearchRequest request = new UserSearchRequest("someone");
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable))).thenReturn(Page.empty(pageable));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () -> authService.search(request, UUID.randomUUID(), pageable));
        assertEquals("Oops, the data you are looking for was not found.", ex.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSearch_matchesPercentAndUnderscoreLiterally() {
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        assertThrows(BusinessException.class, () -> authService.search(new UserSearchRequest("50%_Off"), UUID.randomUUID(), pageable));

        ArgumentCaptor<org.springframework.data.jpa.domain.Specification<UserEntity>> captor =
                ArgumentCaptor.forClass(org.springframework.data.jpa.domain.Specification.class);
        verify(userRepository).findAll(captor.capture(), eq(pageable));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        Root<UserEntity> root = mock(Root.class, RETURNS_DEEP_STUBS);
        captor.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);

        verify(cb).like(ArgumentMatchers.<Expression<String>>any(), eq("%50\\%\\_off%"), eq('\\'));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSearch_withoutAUsernameDoesNotFilterOnIt() {
        Pageable pageable = PageRequest.of(0, 10);
        when(userRepository.findAll((org.springframework.data.jpa.domain.Specification<UserEntity>) any(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        assertThrows(BusinessException.class, () -> authService.search(new UserSearchRequest("  "), UUID.randomUUID(), pageable));

        ArgumentCaptor<org.springframework.data.jpa.domain.Specification<UserEntity>> captor =
                ArgumentCaptor.forClass(org.springframework.data.jpa.domain.Specification.class);
        verify(userRepository).findAll(captor.capture(), eq(pageable));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        Root<UserEntity> root = mock(Root.class, RETURNS_DEEP_STUBS);
        captor.getValue().toPredicate(root, mock(CriteriaQuery.class), cb);

        verify(cb, never()).like(ArgumentMatchers.<Expression<String>>any(), anyString(), anyChar());
    }

    @Test
    void testGoogleLogin_Success_ExistingUser() {
        // Arrange
        GoogleLoginRequest request = new GoogleLoginRequest();
        request.setIdToken("valid-id-token");

        GoogleUserInfo googleUserInfo = GoogleUserInfo.builder()
                .email("test@mail.com")
                .firstName("John")
                .lastName("Doe")
                .picture("profile.png")
                .googleId("google-id-123")
                .build();

        UserEntity existingUser = new UserEntity();
        existingUser.setId(UUID.randomUUID());
        existingUser.setEmail("test@mail.com");
        existingUser.setUsername("testuser");
        existingUser.setRole(Role.USER);
        existingUser.setGoogleId("google-id-123");

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(googleUserInfo);
        when(userRepository.findByEmail("test@mail.com")).thenReturn(Optional.of(existingUser));
        when(userRepository.save(any(UserEntity.class))).thenReturn(existingUser);
        when(jwtService.generateToken(anyString(), any(), any(Role.class))).thenReturn("mock-jwt-token");

        // Act
        LoginResponse result = authService.googleLogin(request);

        // Assert
        assertNotNull(result);
        assertEquals("mock-jwt-token", result.getToken());
        assertEquals("testuser", result.getUsername());
        verify(userRepository).save(any(UserEntity.class));
    }

    @Test
    void googleLogin_findsTheLinkedAccountEvenAfterItsEmailChanged() {
        GoogleLoginRequest request = new GoogleLoginRequest();
        request.setIdToken("valid-id-token");
        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(GoogleUserInfo.builder()
                .email("old@gmail.com").googleId("google-id-1").build());
        UserEntity linked = new UserEntity();
        linked.setId(UUID.randomUUID());
        linked.setUsername("rizky");
        linked.setEmail("new@mail.com");
        linked.setGoogleId("google-id-1");
        linked.setRole(Role.USER);
        when(userRepository.findByGoogleId("google-id-1")).thenReturn(Optional.of(linked));
        when(jwtService.generateToken(anyString(), any(), any(Role.class))).thenReturn("mock-jwt-token");

        LoginResponse result = authService.googleLogin(request);

        assertEquals("rizky", result.getUsername());
        verify(userRepository, never()).findByEmail(anyString());
    }

    @Test
    void testGoogleLogin_Success_NewUser() {
        // Arrange
        GoogleLoginRequest request = new GoogleLoginRequest();
        request.setIdToken("valid-id-token");

        GoogleUserInfo googleUserInfo = GoogleUserInfo.builder()
                .email("new@mail.com")
                .firstName("New")
                .lastName("User")
                .picture("profile.png")
                .googleId("google-id-456")
                .build();

        UserEntity newUser = new UserEntity();
        newUser.setId(UUID.randomUUID());
        newUser.setEmail("new@mail.com");
        newUser.setUsername("newuser");
        newUser.setRole(Role.USER);

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(googleUserInfo);
        when(userRepository.findByEmail("new@mail.com")).thenReturn(Optional.empty());
        when(usernameGenerator.generateFromEmail("new@mail.com")).thenReturn("newuser");
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity u = invocation.getArgument(0);
            if (u.getId() == null) u.setId(UUID.randomUUID());
            return u;
        });
        when(jwtService.generateToken(anyString(), any(), any(Role.class))).thenReturn("mock-jwt-token");

        // Act
        LoginResponse result = authService.googleLogin(request);

        // Assert
        assertNotNull(result);
        assertEquals("mock-jwt-token", result.getToken());
        assertEquals("newuser", result.getUsername());
        verify(userRepository).save(any(UserEntity.class));
    }

    @Test
    void testRefreshToken_Success_RotatesToken() {
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        user.setRole(Role.USER);

        when(redisUtil.get("refresh_token:" + AuthService.hashToken("old-token"))).thenReturn(userId.toString());
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(jwtService.generateToken("testuser", userId, Role.USER)).thenReturn("newAccess");

        LoginResponse result = authService.refreshToken("old-token");

        assertEquals("newAccess", result.getToken());
        assertNotNull(result.getRefreshToken());
        assertNotEquals("old-token", result.getRefreshToken());
        assertEquals(userId.toString(), result.getUserId());
        verify(redisUtil).delete("refresh_token:" + AuthService.hashToken("old-token"));
        verify(redisUtil).removeFromSet("user_refresh_tokens:" + userId, AuthService.hashToken("old-token"));
        verify(redisUtil).set(eq("refresh_token:" + AuthService.hashToken(result.getRefreshToken())), eq(userId.toString()), anyLong());
        verify(redisUtil).addToSet(eq("user_refresh_tokens:" + userId), eq(AuthService.hashToken(result.getRefreshToken())), anyLong());
        // the old token can be retried once for a few seconds, in case this answer gets lost
        verify(redisUtil).set("refresh_token_retry:" + AuthService.hashToken("old-token"), userId.toString(),
                AuthService.REFRESH_RETRY_SECONDS);
    }

    @Test
    void refreshToken_AnswerLost_TheOldTokenWorksOnceMore() {
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        user.setRole(Role.USER);
        String hash = AuthService.hashToken("old-token");
        when(redisUtil.get("refresh_token:" + hash)).thenReturn(null);
        when(redisUtil.getAndDelete("refresh_token_retry:" + hash)).thenReturn(userId.toString()).thenReturn(null);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(jwtService.generateToken("testuser", userId, Role.USER)).thenReturn("newAccess");

        LoginResponse retried = authService.refreshToken("old-token");

        assertEquals("newAccess", retried.getToken());
        assertNotNull(retried.getRefreshToken());
        // no second window: the retry itself is the last use
        verify(redisUtil, never()).set(eq("refresh_token_retry:" + hash), any(), anyLong());
        assertThrows(BusinessException.class, () -> authService.refreshToken("old-token"));
    }

    @Test
    void refreshToken_RetryAfterAllSessionsWereRevoked_IsRefused() {
        UUID userId = UUID.randomUUID();
        String hash = AuthService.hashToken("old-token");
        when(redisUtil.get("refresh_token:" + hash)).thenReturn(null);
        when(redisUtil.getAndDelete("refresh_token_retry:" + hash)).thenReturn(userId.toString());
        when(redisUtil.hasKey("refresh_revoked:" + userId)).thenReturn(true);

        assertThrows(BusinessException.class, () -> authService.refreshToken("old-token"));
        verify(jwtService, never()).generateToken(any(), any(), any());
    }

    @Test
    void revokingAllSessionsClosesTheRetryWindows() {
        UUID userId = UUID.randomUUID();
        when(redisUtil.membersOfSet("user_refresh_tokens:" + userId)).thenReturn(java.util.Set.of("h1"));

        authService.revokeRefreshTokens(userId);

        verify(redisUtil).delete("refresh_token:h1");
        verify(redisUtil).set("refresh_revoked:" + userId, "1", AuthService.REFRESH_RETRY_SECONDS);
    }

    @Test
    void logoutRevokesOnlyTheGivenRefreshToken() {
        UUID userId = UUID.randomUUID();
        when(redisUtil.get("refresh_token:" + AuthService.hashToken("tok"))).thenReturn(userId.toString());

        authService.logout("tok");

        verify(redisUtil).delete("refresh_token:" + AuthService.hashToken("tok"));
        verify(redisUtil).removeFromSet("user_refresh_tokens:" + userId, AuthService.hashToken("tok"));
    }

    @Test
    void logoutWithAnUnknownTokenIsANoOp() {
        when(redisUtil.get("refresh_token:" + AuthService.hashToken("gone"))).thenReturn(null);

        authService.logout("gone");

        verify(redisUtil).delete("refresh_token:" + AuthService.hashToken("gone"));
        verify(redisUtil, never()).removeFromSet(anyString(), anyString());
    }

    @Test
    void confirmsIdentityWithThePassword() {
        UserEntity user = new UserEntity();
        user.setPassword(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode("secret"));

        assertTrue(authService.confirmsIdentity(user, "secret", null));
        assertFalse(authService.confirmsIdentity(user, "wrong", null));
        assertFalse(authService.confirmsIdentity(user, null, null));
        assertFalse(authService.confirmsIdentity(user, " ", " "));
    }

    @Test
    void confirmsIdentityWithTheLinkedGoogleAccountOnly() {
        UserEntity user = new UserEntity();
        user.setPassword("not-a-hash");
        user.setGoogleId("g-1");
        GoogleUserInfo mine = GoogleUserInfo.builder().googleId("g-1").build();
        GoogleUserInfo other = GoogleUserInfo.builder().googleId("g-2").build();
        when(googleTokenVerifierService.verifyToken("mine")).thenReturn(mine);
        when(googleTokenVerifierService.verifyToken("other")).thenReturn(other);
        when(googleTokenVerifierService.verifyToken("bad"))
                .thenThrow(new BusinessException(GlobalMessage.GOOGLE_UNAUTHORIZED, HttpStatus.UNAUTHORIZED));

        assertTrue(authService.confirmsIdentity(user, null, "mine"));
        assertFalse(authService.confirmsIdentity(user, null, "other"));
        assertFalse(authService.confirmsIdentity(user, null, "bad"));

        UserEntity noGoogle = new UserEntity();
        noGoogle.setPassword("not-a-hash");
        assertFalse(authService.confirmsIdentity(noGoogle, null, "mine"));
    }

    @Test
    void testRefreshToken_InvalidToken() {
        when(redisUtil.get("refresh_token:" + AuthService.hashToken("bad"))).thenReturn(null);

        assertThrows(BusinessException.class, () -> authService.refreshToken("bad"));
        verify(jwtService, never()).generateToken(any(), any(), any());
    }

    @Test
    void testRefreshToken_UserDeleted() {
        UUID userId = UUID.randomUUID();
        when(redisUtil.get("refresh_token:" + AuthService.hashToken("tok"))).thenReturn(userId.toString());
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThrows(BusinessException.class, () -> authService.refreshToken("tok"));
        verify(redisUtil).delete("refresh_token:" + AuthService.hashToken("tok"));
    }


    @Test
    void testRefreshToken_DeletedUser_DropsTheTokenAndIsUnauthorized() {
        UUID userId = UUID.randomUUID();
        UserEntity deleted = new UserEntity();
        deleted.setId(userId);
        deleted.setDeleted(true);
        when(redisUtil.get("refresh_token:" + AuthService.hashToken("tok"))).thenReturn(userId.toString());
        when(userRepository.findById(userId)).thenReturn(Optional.of(deleted));

        BusinessException exception = assertThrows(BusinessException.class, () -> authService.refreshToken("tok"));

        assertEquals(GlobalMessage.UNAUTHORIZED.getMessage(), exception.getMessage());
        verify(redisUtil).delete("refresh_token:" + AuthService.hashToken("tok"));
    }

    @Test
    void testRefreshToken_BannedUser_GetsTheBanReasonAndKeepsTheTokenSoEveryRetryExplainsIt() {
        UUID userId = UUID.randomUUID();
        UserEntity banned = new UserEntity();
        banned.setId(userId);
        banned.setStatus(UserStatus.BANNED);
        banned.setBanReason("posting spam");
        when(redisUtil.get("refresh_token:" + AuthService.hashToken("tok"))).thenReturn(userId.toString());
        when(userRepository.findById(userId)).thenReturn(Optional.of(banned));

        for (int attempt = 0; attempt < 2; attempt++) {
            BusinessException exception = assertThrows(BusinessException.class, () -> authService.refreshToken("tok"));
            assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, exception.getHttpStatus());
            assertEquals("Your account has been banned by an admin. Reason: posting spam", exception.getMessage());
        }

        verify(redisUtil, never()).delete(anyString());
        verifyNoInteractions(jwtService);
    }

    @Test
    void testRevokeRefreshTokens_DeletesEveryIndexedTokenAndTheIndex() {
        UUID userId = UUID.randomUUID();
        when(redisUtil.membersOfSet("user_refresh_tokens:" + userId)).thenReturn(java.util.Set.of("t1", "t2"));

        authService.revokeRefreshTokens(userId);

        verify(redisUtil).delete("refresh_token:t1");
        verify(redisUtil).delete("refresh_token:t2");
        verify(redisUtil).delete("user_refresh_tokens:" + userId);
    }

    @Test
    void testLogin_BannedUser_IsRejectedAfterPasswordCheckAndIssuesNothing() {
        UserLoginRequest loginRequest = new UserLoginRequest();
        loginRequest.setUsername("banned");
        loginRequest.setPassword("password");
        Authentication authentication = mock(Authentication.class);
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);

        UserEntity banned = new UserEntity();
        banned.setId(UUID.randomUUID());
        banned.setUsername("banned");
        banned.setStatus(UserStatus.BANNED);
        banned.setBanReason("posting spam");
        when(userRepository.findByUsername("banned")).thenReturn(Optional.of(banned));

        BusinessException exception = assertThrows(BusinessException.class, () -> authService.login(loginRequest));

        assertEquals(org.springframework.http.HttpStatus.UNAUTHORIZED, exception.getHttpStatus());
        assertEquals("Your account has been banned by an admin. Reason: posting spam", exception.getMessage());
        verifyNoInteractions(jwtService, redisUtil);
    }

    @Test
    void testGoogleLogin_BannedUser_IsRejectedBeforeAnythingIsSavedOrIndexed() {
        GoogleLoginRequest request = new GoogleLoginRequest();
        request.setIdToken("id-token");
        GoogleUserInfo info = GoogleUserInfo.builder().email("banned@mail.com").googleId("g-1").build();
        when(googleTokenVerifierService.verifyToken("id-token")).thenReturn(info);

        UserEntity banned = new UserEntity();
        banned.setId(UUID.randomUUID());
        banned.setGoogleId("g-1");
        banned.setStatus(UserStatus.BANNED);
        when(userRepository.findByEmail("banned@mail.com")).thenReturn(Optional.of(banned));

        assertThrows(BusinessException.class, () -> authService.googleLogin(request));

        verify(userRepository, never()).save(any());
        verifyNoInteractions(jwtService);
    }

    // ---- accounts an admin creates (POST /admin/users)

    private static com.rizkysiregar.narrativ.user.internal.AdminCreateUserRequest createRequest() {
        return new com.rizkysiregar.narrativ.user.internal.AdminCreateUserRequest(
                "sari", "password123", " Sari@Mail.com ", " Sari ", "Wulandari ");
    }

    @Test
    void createSeededUser_SavesASeededUserWithoutOtpAndAudits() {
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity saved = invocation.getArgument(0);
            saved.setId(java.util.UUID.fromString("0193a000-0000-7000-8000-0000000000aa"));
            return saved;
        });

        UserEntity saved = authService.createSeededUser(createRequest());

        assertTrue(saved.isSeeded());
        assertEquals(com.rizkysiregar.narrativ.user.Role.USER, saved.getRole());
        assertEquals("sari", saved.getUsername());
        assertEquals("sari@mail.com", saved.getEmail());
        assertEquals("Sari", saved.getFirstName());
        assertEquals("Wulandari", saved.getLastName());
        // stored hashed, and the admin's password signs in
        assertNotEquals("password123", saved.getPassword());
        assertTrue(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("password123", saved.getPassword()));
        verifyNoInteractions(registrationOtpService);
        verify(auditLogService).record(eq(com.rizkysiregar.narrativ.audit.AdminAuditAction.USER_CREATE),
                eq(com.rizkysiregar.narrativ.audit.AuditTargetType.USER),
                eq("0193a000-0000-7000-8000-0000000000aa"), isNull(), any());
    }

    @Test
    void createSeededUser_TakenUsernameOrEmail_CreatesNothing() {
        when(userRepository.findByUsername("sari")).thenReturn(Optional.of(new UserEntity()));
        BusinessException taken = assertThrows(BusinessException.class, () -> authService.createSeededUser(createRequest()));
        assertEquals(GlobalMessage.USERNAME_ALREADY_TAKEN.name(), taken.getErrorCode());

        when(userRepository.findByUsername("sari")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("sari@mail.com")).thenReturn(Optional.of(new UserEntity()));
        BusinessException emailTaken = assertThrows(BusinessException.class, () -> authService.createSeededUser(createRequest()));
        assertEquals(GlobalMessage.EMAIL_ALREADY_TAKEN.name(), emailTaken.getErrorCode());

        verify(userRepository, never()).save(any());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void testRegister_SelfSignUpIsNeverSeeded() {
        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        when(userRepository.save(captor.capture())).thenAnswer(invocation -> invocation.getArgument(0));

        authService.register(registerRequest("token-1"), false);

        assertFalse(captor.getValue().isSeeded());
    }

    @Test
    void searchUsers_passesTheTermAndItsPatternsAndAnswersAPage() {
        UUID viewerId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("rizkysiregar");
        user.setFirstName("Rizky");
        user.setLastName("Siregar");
        when(userRepository.searchActive("rizky_s", "%rizky!_s%", "rizky!_s%", viewerId, PageRequest.of(1, 5)))
                .thenReturn(new PageImpl<>(java.util.List.of(user), PageRequest.of(1, 5), 6));

        PaginatedResponse<PublicUserDTO> result = authService.searchUsers(" Rizky_S ", viewerId, 1, 5);

        assertEquals("rizkysiregar", result.getContent().get(0).username());
        assertEquals(6, result.getTotalElements());
        assertEquals(1, result.getPageNumber());
    }

    @Test
    void searchUsers_noMatchIsAnEmptyPageNotA404() {
        UUID viewerId = UUID.randomUUID();
        when(userRepository.searchActive(eq("nobody"), anyString(), anyString(), eq(viewerId), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 20)));

        PaginatedResponse<PublicUserDTO> result = authService.searchUsers("nobody", viewerId, 0, 20);

        assertTrue(result.getContent().isEmpty());
        assertTrue(result.isLast());
    }

    @Test
    void searchUsers_aTermOfOneLetterIsABadRequest() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> authService.searchUsers("r", UUID.randomUUID(), 0, 20));
        assertEquals(org.springframework.http.HttpStatus.BAD_REQUEST, ex.getHttpStatus());
        verify(userRepository, never()).searchActive(any(), any(), any(), any(), any());
    }
}
