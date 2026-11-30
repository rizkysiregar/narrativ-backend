package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.user.internal.AdminCreateUserRequest;
import com.rizkysiregar.narrativ.social.web.UserSearchRequest;
import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.identity.internal.GoogleUserInfo;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.model.request.*;
import com.rizkysiregar.narrativ.identity.internal.GoogleTokenVerifierService;
import com.rizkysiregar.narrativ.identity.internal.LoginAttemptGuard;
import com.rizkysiregar.narrativ.identity.internal.IRegistrationOtpService;
import com.rizkysiregar.narrativ.common.util.RedisUtil;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.user.PublicUserDTO;
import com.rizkysiregar.narrativ.identity.internal.LoginResponse;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.social.internal.UserBlockRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.user.BanMessages;
import com.rizkysiregar.narrativ.common.util.EmailMasking;
import com.rizkysiregar.narrativ.common.util.EmailNormalizer;
import com.rizkysiregar.narrativ.common.util.LikePatterns;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.common.util.Paging;
import com.rizkysiregar.narrativ.common.util.SearchTerm;
import com.rizkysiregar.narrativ.user.UsernameGenerator;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class AuthService {

    private static final String REFRESH_TOKEN_PREFIX = "refresh_token:";
    // set of the refresh tokens a user currently holds, so they can all be revoked at once (ban, force logout)
    private static final String USER_REFRESH_TOKENS_PREFIX = "user_refresh_tokens:";
    public static final long REFRESH_TOKEN_TTL_SECONDS = 60L * 60 * 24 * 30; // 30 days
    /**
     * A rotated refresh token is accepted once more for a few seconds. The answer of a refresh can get lost after the
     * backend rotated the token (a browser that reloads or navigates while the call is under way drops it, a mobile
     * connection breaks): the client still holds the old token, and without this window its next refresh would end a
     * perfectly valid session.
     */
    static final String REFRESH_RETRY_PREFIX = "refresh_token_retry:";
    static final long REFRESH_RETRY_SECONDS = 20;
    // set when all of a user's sessions are revoked, so a retry window opened just before cannot bring one back
    static final String REFRESH_REVOKED_PREFIX = "refresh_revoked:";

    final UserRepository userRepository;
    final AuthenticationManager authManager;
    final JWTService jwtService;
    private final RedisUtil redisUtil;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final GoogleTokenVerifierService googleTokenVerifierService;
    private final UsernameGenerator usernameGenerator;
    private final AuditLogService auditLogService;
    private final ProfileImageUrlResolver profileImageUrlResolver;
    private final UserBlockRepository userBlockRepository;
    private final IRegistrationOtpService registrationOtpService;
    private final LoginAttemptGuard loginAttemptGuard;

    public AuthService(UserRepository userRepository,
                       AuthenticationManager authManager,
                       JWTService jwtService,
                       RedisUtil redisUtil,
                       GoogleTokenVerifierService googleTokenVerifierService,
                       UsernameGenerator usernameGenerator,
                       AuditLogService auditLogService,
                       ProfileImageUrlResolver profileImageUrlResolver,
                       UserBlockRepository userBlockRepository,
                       IRegistrationOtpService registrationOtpService,
                       LoginAttemptGuard loginAttemptGuard
    ) {
        this.userRepository = userRepository;
        this.authManager = authManager;
        this.jwtService = jwtService;
        this.redisUtil = redisUtil;
        this.googleTokenVerifierService = googleTokenVerifierService;
        this.usernameGenerator = usernameGenerator;
        this.auditLogService = auditLogService;
        this.profileImageUrlResolver = profileImageUrlResolver;
        this.userBlockRepository = userBlockRepository;
        this.registrationOtpService = registrationOtpService;
        this.loginAttemptGuard = loginAttemptGuard;
    }

    @Transactional
    public Operation register(RegisterUserRequest registerUserRequest, Boolean isAdmin) {
        String email = EmailNormalizer.normalize(registerUserRequest.getEmail());
        assertAvailable(registerUserRequest.getUsername(), email);

        // admins are created by an admin, only self-registration has to prove the mailbox
        if (!isAdmin && registrationOtpService.isVerificationRequired()) {
            registrationOtpService.consumeRegistrationToken(email, registerUserRequest.getRegistrationToken());
        }

        Role role = Role.USER;

        if (isAdmin) {
            log.debug("AUTH.REGISTER.ROLE role=ADMIN");
            role = Role.ADMIN;
        }

        UserEntity entity = newAccount(registerUserRequest.getUsername(), registerUserRequest.getPassword(), email,
                registerUserRequest.getFirstName(), registerUserRequest.getLastName(), role);

        UserEntity saved = userRepository.save(entity);

        if (isAdmin) {
            auditLogService.record(AdminAuditAction.ADMIN_REGISTER, AuditTargetType.USER,
                    saved.getId().toString(), null,
                    AuditLogService.metadata("username", entity.getUsername()));
        }
        return Operation.CREATED;
    }

    /**
     * A user account an admin creates from App management, to fill the app with first content: the same rules as a
     * sign-up but no OTP (the admin is signed in), flagged as seeded and audited. It signs in like any other account.
     */
    @Transactional
    public UserEntity createSeededUser(AdminCreateUserRequest request) {
        String email = EmailNormalizer.normalize(request.email());
        assertAvailable(request.username(), email);

        UserEntity entity = newAccount(request.username(), request.password(), email,
                request.firstName().trim(), request.lastName().trim(), Role.USER);
        entity.setSeeded(true);
        UserEntity saved = userRepository.save(entity);

        auditLogService.record(AdminAuditAction.USER_CREATE, AuditTargetType.USER, saved.getId().toString(), null,
                AuditLogService.metadata("username", saved.getUsername(), "seeded", true));
        log.info("ADMIN.USER.CREATED userId={} username={}", saved.getId(), saved.getUsername());
        return saved;
    }

    private void assertAvailable(String username, String normalizedEmail) {
        // case-insensitive: "Alice" next to "alice" would be an impersonation waiting to happen
        if (userRepository.findByUsername(username).isPresent()) {
            throw new BusinessException(GlobalMessage.USERNAME_ALREADY_TAKEN, HttpStatus.BAD_REQUEST);
        }
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new BusinessException(GlobalMessage.EMAIL_ALREADY_TAKEN, HttpStatus.BAD_REQUEST);
        }
    }

    private UserEntity newAccount(String username, String rawPassword, String normalizedEmail,
                                  String firstName, String lastName, Role role) {
        UserEntity entity = new UserEntity();
        entity.setUsername(username);
        entity.setPassword(encoder.encode(rawPassword));
        entity.setEmail(normalizedEmail);
        entity.setFirstName(firstName);
        entity.setLastName(lastName);
        entity.setRole(role);
        return entity;
    }

    public LoginResponse login(UserLoginRequest userLoginRequest) {
        return issueSession(authenticate(userLoginRequest));
    }

    public LoginResponse adminLogin(UserLoginRequest request) {
        UserEntity user = authenticate(request);

        // checked before a session exists: a user account must not walk away with a refresh token from here
        if (user.getRole() != Role.ADMIN) {
            throw new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN);
        }

        return issueSession(user);
    }

    private UserEntity authenticate(UserLoginRequest userLoginRequest) {
        // per account, from any IP: the per-IP rate limit alone does not stop guessing from many IPs
        loginAttemptGuard.assertNotLocked(userLoginRequest.getUsername());
        Authentication authentication;
        try {
            authentication = authManager.authenticate(
                    new UsernamePasswordAuthenticationToken(userLoginRequest.getUsername(), userLoginRequest.getPassword()));
        } catch (BadCredentialsException e) {
            loginAttemptGuard.recordFailure(userLoginRequest.getUsername());
            throw e;
        }
        loginAttemptGuard.reset(userLoginRequest.getUsername());

        if (!authentication.isAuthenticated()) {
            throw new BadCredentialsException("Bad Credentials!");
        }

        Optional<UserEntity> userEntity = userRepository.findByUsername(userLoginRequest.getUsername());

        if (userEntity.isEmpty()) {
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        // after the password was verified, so the ban status is never revealed to someone guessing credentials
        assertNotBanned(userEntity.get());
        return userEntity.get();
    }

    /** A new access and refresh token pair for a user whose identity was already proven. */
    public LoginResponse startSession(UserEntity user) {
        return issueSession(user);
    }

    private LoginResponse issueSession(UserEntity user) {
        return LoginResponse.builder()
                .token(jwtService.generateToken(user.getUsername(), user.getId(), user.getRole()))
                .refreshToken(issueRefreshToken(user.getId()))
                .username(user.getUsername())
                .userId(user.getId().toString())
                .role(user.getRole())
                .build();
    }

    public LoginResponse googleLogin(GoogleLoginRequest request) {
        log.debug("AUTH.LOGIN.GOOGLE");
        // Verify idToken with Google and extract user info from it
        GoogleUserInfo googleUser = googleTokenVerifierService.verifyToken(request.getIdToken());

        // the linked account first: its email may have been changed since it was linked. Then by email, or a new one
        UserEntity user = userRepository.findByGoogleId(googleUser.getGoogleId())
                .or(() -> userRepository.findByEmail(googleUser.getEmail()))
                .map(existing -> {
                    if (existing.getGoogleId() == null) {
                        existing.setGoogleId(googleUser.getGoogleId());
                        return userRepository.save(existing);
                    }

                    return existing;
                })
                .orElseGet(() -> createGoogleUser(googleUser));

        assertNotBanned(user);
        userRepository.save(user);
        return issueSession(user);
    }

    public LoginResponse refreshToken(String refreshToken) {
        String tokenHash = hashToken(refreshToken);
        String key = REFRESH_TOKEN_PREFIX.concat(tokenHash);
        Object storedUserId = redisUtil.get(key);
        boolean retry = false;

        if (storedUserId == null) {
            // just rotated and the answer may never have arrived: one more use within the retry window
            storedUserId = redisUtil.getAndDelete(REFRESH_RETRY_PREFIX.concat(tokenHash));
            retry = true;
        }
        if (storedUserId == null || (retry && redisUtil.hasKey(REFRESH_REVOKED_PREFIX.concat(storedUserId.toString())))) {
            throw new BusinessException(GlobalMessage.UNAUTHORIZED, HttpStatus.UNAUTHORIZED);
        }

        UserEntity user;
        try {
            user = userRepository.findById(UUID.fromString(storedUserId.toString()))
                    .filter(found -> !found.isDeleted())
                    .orElse(null);
        } catch (IllegalArgumentException e) {
            user = null;
        }

        if (user == null) {
            // the token belongs to nobody (anymore): it is useless, drop it
            redisUtil.delete(key);
            throw new BusinessException(GlobalMessage.UNAUTHORIZED, HttpStatus.UNAUTHORIZED);
        }

        // a banned user keeps the token on purpose: every retry must tell the app the account is banned, and why.
        // The tokens are revoked on unban, so a session from before the ban never silently comes back.
        assertNotBanned(user);

        // rotation: a refresh token can only be used once, apart from the short retry window
        if (!retry) {
            redisUtil.delete(key);
            redisUtil.removeFromSet(USER_REFRESH_TOKENS_PREFIX.concat(storedUserId.toString()), tokenHash);
            redisUtil.set(REFRESH_RETRY_PREFIX.concat(tokenHash), storedUserId.toString(), REFRESH_RETRY_SECONDS);
        }

        return issueSession(user);
    }

    /**
     * Ends one session: the refresh token stops working at once. Unknown or already used tokens are ignored, so
     * a retry (or a logout after the session already expired) never fails.
     */
    public void logout(String refreshToken) {
        String tokenHash = hashToken(refreshToken);
        String key = REFRESH_TOKEN_PREFIX.concat(tokenHash);
        Object storedUserId = redisUtil.get(key);
        redisUtil.delete(key);
        redisUtil.delete(REFRESH_RETRY_PREFIX.concat(tokenHash));
        if (storedUserId != null) {
            redisUtil.removeFromSet(USER_REFRESH_TOKENS_PREFIX.concat(storedUserId.toString()), tokenHash);
        }
    }

    /**
     * Whether the caller proved they own the account, for destructive actions a stolen access token must not be
     * enough for: the current password, or a fresh Google id token of the Google account linked to the user.
     */
    public boolean confirmsIdentity(UserEntity user, String password, String idToken) {
        if (password != null && !password.isBlank() && encoder.matches(password, user.getPassword())) {
            return true;
        }
        if (idToken != null && !idToken.isBlank() && user.getGoogleId() != null) {
            try {
                return user.getGoogleId().equals(googleTokenVerifierService.verifyToken(idToken).getGoogleId());
            } catch (BusinessException e) {
                return false;
            }
        }
        return false;
    }

    /** A password nobody knows, for accounts that no longer sign in. */
    public String unusablePasswordHash() {
        return encoder.encode(UUID.randomUUID().toString());
    }

    private String issueRefreshToken(UUID userId) {
        String refreshToken = UUID.randomUUID().toString();
        String tokenHash = hashToken(refreshToken);
        redisUtil.set(REFRESH_TOKEN_PREFIX.concat(tokenHash), userId.toString(), REFRESH_TOKEN_TTL_SECONDS);
        redisUtil.addToSet(USER_REFRESH_TOKENS_PREFIX.concat(userId.toString()), tokenHash, REFRESH_TOKEN_TTL_SECONDS);
        return refreshToken;
    }

    /**
     * Redis only ever holds the SHA-256 of a refresh token, so a dump or a look at the keys hands out no session.
     * The token itself is a random UUID, so a plain (unsalted) hash is enough.
     */
    static String hashToken(String refreshToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(refreshToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Revokes every refresh token the user holds (force logout, unban). Access tokens stay valid until they
     * expire (15 minutes), tokens issued before the per-user index existed are not covered and die on their
     * own TTL or on use.
     */
    public void revokeRefreshTokens(UUID userId) {
        String indexKey = USER_REFRESH_TOKENS_PREFIX.concat(userId.toString());
        for (String tokenHash : redisUtil.membersOfSet(indexKey)) {
            redisUtil.delete(REFRESH_TOKEN_PREFIX.concat(tokenHash));
        }
        redisUtil.delete(indexKey);
        // tokens rotated in the last seconds are no longer in the index; their retry window closes too
        redisUtil.set(REFRESH_REVOKED_PREFIX.concat(userId.toString()), "1", REFRESH_RETRY_SECONDS);
    }

    private void assertNotBanned(UserEntity user) {
        if (user.getStatus() == UserStatus.BANNED) {
            throw BanMessages.bannedException(user.getBanReason());
        }
    }

    private UserEntity createGoogleUser(GoogleUserInfo googleUser) {
        UserEntity entity = new UserEntity();
        entity.setEmail(googleUser.getEmail());
        entity.setUsername(usernameGenerator.generateFromEmail(googleUser.getEmail()));
        entity.setFirstName(googleUser.getFirstName() != null ? googleUser.getFirstName() : "");
        entity.setLastName(googleUser.getLastName() != null ? googleUser.getLastName() : "");
        entity.setProfileImage(googleUser.getPicture());

        // random unusable password - Google uses authenticate via token, not password
        entity.setPassword(encoder.encode(UUID.randomUUID().toString()));
        entity.setRole(Role.USER);
        return entity;
    }


    @Transactional
    public Operation confirmResetPassword(ResetPasswordRequest resetPasswordRequest) {

        // The token is checked before the user is looked up, so an unknown email, a missing or expired token and a
        // wrong token all get the same answer and the endpoint never tells which emails are registered.
        String email = EmailNormalizer.normalize(resetPasswordRequest.getEmail());
        String resetTokenKey = "reset_token:".concat(email);
        Object actualResetToken = redisUtil.get(resetTokenKey);

        if (actualResetToken == null || !MessageDigest.isEqual(
                actualResetToken.toString().getBytes(StandardCharsets.UTF_8),
                resetPasswordRequest.getResetToken().getBytes(StandardCharsets.UTF_8))) {
            log.warn("AUTH.RESET.TOKEN.INVALID email={}", EmailMasking.maskEmail(email));
            throw new BusinessException(GlobalMessage.INVALID_RESET_TOKEN, HttpStatus.BAD_REQUEST);
        }

        UserEntity user = userRepository.findByEmail(email)
                .filter(found -> !found.isDeleted())
                .orElse(null);

        // one time use: burn the token before anything else, it never works twice
        redisUtil.delete(resetTokenKey);

        if (user == null) {
            throw new BusinessException(GlobalMessage.INVALID_RESET_TOKEN, HttpStatus.BAD_REQUEST);
        }

        log.info("AUTH.PASSWORD.RESET email={}", EmailMasking.maskEmail(user.getEmail()));
        user.setPassword(encoder.encode(resetPasswordRequest.getNewPassword()));
        userRepository.save(user);

        // whoever knew the old password (or stole a session) must not stay logged in after the reset
        revokeRefreshTokens(user.getId());
        // the owner proved themselves through their email: a pause from wrong passwords ends here
        loginAttemptGuard.reset(user.getUsername());

        return Operation.UPDATED;
    }

    public PublicUserDTO getUserById(String userId, UUID viewerId) {
        log.debug("USER.GET userId={}", userId);
        try {
            UUID id = UUID.fromString(userId);
            if (userBlockRepository.existsBetween(viewerId, id)) {
                throw new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND);
            }
            return userRepository.findActiveById(id)
                    .map(this::toPublicUser)
                    .orElseThrow(() ->
                            new BusinessException(
                                    GlobalMessage.NOT_FOUND,
                                    HttpStatus.NOT_FOUND
                            )
                    );
        } catch (IllegalArgumentException illegalArgumentException) { // not a valid UUID Pattern
            log.warn("USER.GET.REJECTED reason=invalid_id userId={}", userId);
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("USER.GET.FAILED userId={}", userId, e);
            throw new BusinessException(GlobalMessage.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /** Like {@link #getUserById}, by username (case-insensitive). Blocked either way reads as not found. */
    public PublicUserDTO getUserByUsername(String username, UUID viewerId) {
        log.debug("USER.GET username={}", username);
        return userRepository.findActiveByUsername(username)
                .filter(user -> !userBlockRepository.existsBetween(viewerId, user.getId()))
                .map(this::toPublicUser)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    public PaginatedResponse<PublicUserDTO> search(UserSearchRequest request, UUID viewerId, Pageable pageable) {
        log.debug("USER.SEARCH request={}", request);

        // the people the viewer blocked or was blocked by never show up
        List<UUID> hiddenUserIds = userBlockRepository.findRelatedUserIds(viewerId);

        Page<UserEntity> users = userRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            predicates.add(cb.isFalse(root.get("isDeleted")));
            predicates.add(cb.equal(root.get("status"), UserStatus.ACTIVE));
            if (!hiddenUserIds.isEmpty()) {
                predicates.add(cb.not(root.get("id").in(hiddenUserIds)));
            }

            if (request.username() != null && !request.username().isBlank()) {
                // % and _ typed by the user are matched literally, not as wildcards
                predicates.add(cb.like(
                        cb.lower(root.get("username")),
                        LikePatterns.contains(request.username()),
                        LikePatterns.ESCAPE
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);

        if (users.isEmpty()) {
            throw new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND);
        }

        List<PublicUserDTO> usersContent = users.getContent().stream()
                .map(this::toPublicUser)
                .toList();

        return new PaginatedResponse<>(
                usersContent,
                users.getNumber(),
                users.getSize(),
                users.getTotalElements(),
                users.getTotalPages(),
                users.isLast()
        );
    }

    /**
     * Active users whose username or name contains {@code query}, best match first (see
     * UserRepository#searchActive), without the people on either side of a block. No match is an empty page, not
     * a 404 like {@link #search}.
     */
    public PaginatedResponse<PublicUserDTO> searchUsers(String query, UUID viewerId, int page, int size) {
        SearchTerm term = SearchTerm.of(query);
        Pageable pageable = Paging.of(page, size);
        log.debug("USER.SEARCH.TERM termLength={} page={} size={} viewerId={}", term.value().length(), page, size, viewerId);

        Page<UserEntity> users = userRepository.searchActive(
                term.value(), term.containsPattern(), term.prefixPattern(), viewerId, pageable);
        return new PaginatedResponse<>(
                users.getContent().stream().map(this::toPublicUser).toList(),
                users.getNumber(),
                users.getSize(),
                users.getTotalElements(),
                users.getTotalPages(),
                users.isLast()
        );
    }

    private PublicUserDTO toPublicUser(UserEntity user) {
        return PublicUserDTO.from(user).withProfileImageUrl(profileImageUrlResolver.resolve(user.getProfileImage()));
    }

}
