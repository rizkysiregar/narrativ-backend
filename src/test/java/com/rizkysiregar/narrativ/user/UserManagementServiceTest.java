package com.rizkysiregar.narrativ.user;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.user.internal.AdminUserDetailDTO;
import com.rizkysiregar.narrativ.user.internal.UserDetailDTO;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.audit.AdminAuditAction;
import com.rizkysiregar.narrativ.audit.AuditTargetType;
import com.rizkysiregar.narrativ.user.internal.AdminUpdateUserRequest;
import com.rizkysiregar.narrativ.user.internal.AdminUserSearchRequest;
import com.rizkysiregar.narrativ.user.internal.UnbanUserRequest;
import com.rizkysiregar.narrativ.user.internal.UpdateMyUserRequest;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.common.util.AdminDates;
import com.rizkysiregar.narrativ.user.events.UserBanned;
import com.rizkysiregar.narrativ.user.events.UserUnbanned;
import com.rizkysiregar.narrativ.user.internal.UserActivityCountsRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserManagementServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private CredentialsPort credentialsPort;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private UserActivityCountsRepository activityCounts;
    @Mock
    private ProfileImageUrlResolver profileImageUrlResolver;

    @InjectMocks
    private UserManagementService userManagementService;

    private final UUID adminId = UUID.randomUUID();

    private UserEntity user(UUID id, Role role) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername("someone");
        user.setEmail("someone@mail.com");
        user.setFirstName("Some");
        user.setLastName("One");
        user.setRole(role);
        return user;
    }

    private void assertFails(GlobalMessage expected, HttpStatus status, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(expected.getMessage(), exception.getMessage());
        assertEquals(status, exception.getHttpStatus());
    }

    // ---------------------------------------------------------------- update

    @Test
    @SuppressWarnings("unchecked")
    void updateUserForAdmin_auditsChangedFieldNamesAndRoleChangeButNoValues() {
        UUID id = UUID.randomUUID();
        UserEntity existing = user(id, Role.USER);
        when(userRepository.findById(id)).thenReturn(Optional.of(existing));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        userManagementService.updateUserForAdmin(id.toString(),
                new AdminUpdateUserRequest(null, null, "Jane", null, null, null, Role.ADMIN), adminId);

        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq(AdminAuditAction.USER_UPDATE), eq(AuditTargetType.USER),
                eq(id.toString()), isNull(), metadata.capture());
        assertEquals(List.of("firstName", "role"), metadata.getValue().get("fields"));
        assertEquals(Role.USER, metadata.getValue().get("previousRole"));
        assertEquals(Role.ADMIN, metadata.getValue().get("newRole"));
        assertFalse(metadata.getValue().containsValue("Jane"));
    }

    @Test
    void updateMyProfile_cannotChangeTheEmailWithoutVerification() {
        UUID id = UUID.randomUUID();
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(user(id, Role.USER)));

        assertFails(GlobalMessage.EMAIL_CHANGE_NOT_ALLOWED, HttpStatus.BAD_REQUEST, () -> userManagementService.updateMyProfile(id,
                new UpdateMyUserRequest(null, "victim@mail.com", null, null, null, null)));
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateMyProfile_sendingTheCurrentEmailAgainIsFine() {
        UUID id = UUID.randomUUID();
        UserEntity me = user(id, Role.USER);
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(me));
        when(userRepository.save(me)).thenReturn(me);

        userManagementService.updateMyProfile(id, new UpdateMyUserRequest(null, "SomeOne@mail.com", "New", null, null, null));

        assertEquals("someone@mail.com", me.getEmail());
        assertEquals("New", me.getFirstName());
    }

    @Test
    void updateUserForAdmin_adminCannotChangeOwnRole() {
        UserEntity self = user(adminId, Role.ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(self));

        assertFails(GlobalMessage.CANNOT_CHANGE_OWN_ROLE, HttpStatus.FORBIDDEN, () ->
                userManagementService.updateUserForAdmin(adminId.toString(),
                        new AdminUpdateUserRequest(null, null, null, null, null, null, Role.USER), adminId));

        verify(userRepository, never()).save(any());
        verifyNoInteractions(auditLogService);
    }

    @Test
    void updateUserForAdmin_sameRoleOnSelfIsNotARoleChange() {
        UserEntity self = user(adminId, Role.ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(self));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        userManagementService.updateUserForAdmin(adminId.toString(),
                new AdminUpdateUserRequest(null, null, "Jane", null, null, null, Role.ADMIN), adminId);

        assertEquals(Role.ADMIN, self.getRole());
    }

    @Test
    void updateUserForAdmin_cannotDemoteTheLastActiveAdmin() {
        UUID otherAdminId = UUID.randomUUID();
        UserEntity otherAdmin = user(otherAdminId, Role.ADMIN);
        when(userRepository.findById(otherAdminId)).thenReturn(Optional.of(otherAdmin));
        when(userRepository.countByRoleAndIsDeletedFalse(Role.ADMIN)).thenReturn(1L);

        assertFails(GlobalMessage.LAST_ADMIN, HttpStatus.CONFLICT, () ->
                userManagementService.updateUserForAdmin(otherAdminId.toString(),
                        new AdminUpdateUserRequest(null, null, null, null, null, null, Role.USER), adminId));

        verify(userRepository, never()).save(any());
    }

    @Test
    void banUser_marksBannedAuditsAndRemovesTheUserFromSearchButKeepsTheSessionsSoTheAppCanShowTheReason() {
        UUID id = UUID.randomUUID();
        UserEntity target = user(id, Role.USER);
        when(userRepository.findById(id)).thenReturn(Optional.of(target));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AdminUserDetailDTO result = userManagementService.banUserForAdmin(id.toString(),
                new BanUserRequest("  spam account  "), adminId);

        assertEquals(UserStatus.BANNED, target.getStatus());
        assertEquals(adminId, target.getBannedBy());
        assertNotNull(target.getBannedAt());
        assertEquals("spam account", target.getBanReason());
        assertEquals(UserStatus.BANNED, result.status());
        assertEquals("spam account", result.banReason());
        assertEquals(adminId.toString(), result.bannedBy());

        // the reports on the user are closed by moderation's listener of this event, in the same transaction
        InOrder order = inOrder(userRepository, events, auditLogService);
        order.verify(userRepository).save(target);
        order.verify(events).publishEvent(new UserBanned(id, adminId));
        order.verify(auditLogService).record(AdminAuditAction.USER_BAN, AuditTargetType.USER, id.toString(),
                "spam account", null);
        verifyNoInteractions(credentialsPort);
    }

    @Test
    void banUser_rejectsSelfAdminDeletedAndAlreadyBannedTargets() {
        // self
        UserEntity self = user(adminId, Role.ADMIN);
        when(userRepository.findById(adminId)).thenReturn(Optional.of(self));
        assertFails(GlobalMessage.CANNOT_BAN_SELF, HttpStatus.FORBIDDEN, () ->
                userManagementService.banUserForAdmin(adminId.toString(), new BanUserRequest("some reason"), adminId));

        // another admin
        UUID otherAdminId = UUID.randomUUID();
        when(userRepository.findById(otherAdminId)).thenReturn(Optional.of(user(otherAdminId, Role.ADMIN)));
        assertFails(GlobalMessage.CANNOT_BAN_ADMIN, HttpStatus.FORBIDDEN, () ->
                userManagementService.banUserForAdmin(otherAdminId.toString(), new BanUserRequest("some reason"), adminId));

        // deleted by the user
        UUID deletedId = UUID.randomUUID();
        UserEntity deleted = user(deletedId, Role.USER);
        deleted.setDeleted(true);
        when(userRepository.findById(deletedId)).thenReturn(Optional.of(deleted));
        assertFails(GlobalMessage.USER_ALREADY_DELETED, HttpStatus.CONFLICT, () ->
                userManagementService.banUserForAdmin(deletedId.toString(), new BanUserRequest("some reason"), adminId));

        // already banned
        UUID bannedId = UUID.randomUUID();
        UserEntity banned = user(bannedId, Role.USER);
        banned.setStatus(UserStatus.BANNED);
        when(userRepository.findById(bannedId)).thenReturn(Optional.of(banned));
        assertFails(GlobalMessage.USER_ALREADY_BANNED, HttpStatus.CONFLICT, () ->
                userManagementService.banUserForAdmin(bannedId.toString(), new BanUserRequest("some reason"), adminId));

        verify(userRepository, never()).save(any());
        verifyNoInteractions(auditLogService, credentialsPort, events);
    }

    @Test
    void banUser_unknownUserIsNotFoundAndInvalidIdIsBadRequest() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());

        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () ->
                userManagementService.banUserForAdmin(id.toString(), new BanUserRequest("some reason"), adminId));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () ->
                userManagementService.banUserForAdmin("not-a-uuid", new BanUserRequest("some reason"), adminId));
    }

    // ----------------------------------------------------------------- unban

    @Test
    void unbanUser_clearsBanFieldsAuditsAndReindexes() {
        UUID id = UUID.randomUUID();
        UserEntity target = user(id, Role.USER);
        target.setStatus(UserStatus.BANNED);
        target.setBanReason("spam");
        target.setBannedBy(adminId);
        target.setBannedAt(java.time.Instant.now());
        when(userRepository.findById(id)).thenReturn(Optional.of(target));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AdminUserDetailDTO result = userManagementService.unbanUserForAdmin(id.toString(), new UnbanUserRequest("appeal accepted"));

        assertEquals(UserStatus.ACTIVE, target.getStatus());
        assertNull(target.getBanReason());
        assertNull(target.getBannedBy());
        assertNull(target.getBannedAt());
        assertEquals(UserStatus.ACTIVE, result.status());
        verify(auditLogService).record(AdminAuditAction.USER_UNBAN, AuditTargetType.USER, id.toString(),
                "appeal accepted", null);
        // identity revokes the sessions in the same transaction: those from before the ban must not silently come back
        verify(events).publishEvent(new UserUnbanned(id));
        verifyNoInteractions(credentialsPort);
    }

    @Test
    void unbanUser_withoutBodyStillWorksAndNotBannedIsConflict() {
        UUID id = UUID.randomUUID();
        UserEntity target = user(id, Role.USER);
        target.setStatus(UserStatus.BANNED);
        when(userRepository.findById(id)).thenReturn(Optional.of(target));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        userManagementService.unbanUserForAdmin(id.toString(), null);
        verify(auditLogService).record(AdminAuditAction.USER_UNBAN, AuditTargetType.USER, id.toString(), null, null);

        // now ACTIVE: a second unban changes nothing
        assertFails(GlobalMessage.USER_NOT_BANNED, HttpStatus.CONFLICT, () ->
                userManagementService.unbanUserForAdmin(id.toString(), null));
    }

    @Test
    void forceLogout_revokesRefreshTokensAndAudits() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.of(user(id, Role.USER)));

        userManagementService.forceLogoutForAdmin(id.toString());

        verify(credentialsPort).revokeSessions(id);
        verifyNoInteractions(events);
        verify(auditLogService).record(AdminAuditAction.USER_FORCE_LOGOUT, AuditTargetType.USER, id.toString(), null, null);
    }

    // ---------------------------------------------------------------- detail

    @Test
    void getUserByIdForAdmin_includesRawCounts() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.of(user(id, Role.USER)));
        when(activityCounts.countsOf(id)).thenReturn(new UserActivityCountsRepository.Counts(3L, 5L, 7L, 11L));

        AdminUserDetailDTO result = userManagementService.getUserByIdForAdmin(id.toString());

        assertEquals(new AdminUserDetailDTO.Stats(3, 5, 7, 11), result.stats());
    }

    // ----------------------------------------------------------------- list

    @Test
    void searchUsersForAdmin_rejectsInvalidFilters() {
        PageRequest page = PageRequest.of(0, 20);

        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> userManagementService.searchUsersForAdmin(
                new AdminUserSearchRequest(null, null, "SUPERUSER", null, null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> userManagementService.searchUsersForAdmin(
                new AdminUserSearchRequest(null, null, null, "SLEEPING", null, null), page));
        assertFails(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST, () -> userManagementService.searchUsersForAdmin(
                new AdminUserSearchRequest(null, null, null, null, LocalDate.of(2026, 11, 8), LocalDate.of(2026, 11, 7)), page));

        verifyNoInteractions(userRepository);
    }

    @SuppressWarnings("unchecked")
    private Specification<UserEntity> searchedSpecification(AdminUserSearchRequest request) {
        when(userRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.<UserEntity>of(), PageRequest.of(0, 10), 0));
        userManagementService.searchUsersForAdmin(request, PageRequest.of(0, 10));
        ArgumentCaptor<Specification<UserEntity>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(userRepository).findAll(spec.capture(), any(Pageable.class));
        return spec.getValue();
    }

    private Predicate[] predicatesBuiltBy(Specification<UserEntity> specification, CriteriaBuilder cb) {
        @SuppressWarnings("unchecked")
        Root<UserEntity> root = mock(Root.class, RETURNS_MOCKS);
        specification.toPredicate(root, mock(CriteriaQuery.class), cb);
        ArgumentCaptor<Predicate[]> predicates = ArgumentCaptor.forClass(Predicate[].class);
        verify(cb).and(predicates.capture());
        return predicates.getValue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchUsersForAdmin_returnsTheUsersWithTheirImageUrlAndThePageInfo() {
        UserEntity found = user(UUID.randomUUID(), Role.USER);
        found.setProfileImage("me.jpg");
        when(userRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(found), PageRequest.of(0, 1), 3));
        when(profileImageUrlResolver.resolve("me.jpg")).thenReturn("https://img/me");

        PaginatedResponse<AdminUserDetailDTO> result = userManagementService.searchUsersForAdmin(
                new AdminUserSearchRequest(null, null, null, null, null, null), PageRequest.of(0, 1));

        assertEquals(1, result.getContent().size());
        assertEquals("someone", result.getContent().get(0).username());
        assertEquals("https://img/me", result.getContent().get(0).profileImageUrl());
        assertEquals(3, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
        assertFalse(result.isLast());
    }

    @Test
    void searchUsersForAdmin_withoutFiltersAddsNoCondition() {
        Specification<UserEntity> specification = searchedSpecification(
                new AdminUserSearchRequest(" ", " ", " ", " ", null, null));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(0, predicatesBuiltBy(specification, cb).length);
    }

    @Test
    void searchUsersForAdmin_everyFilterBecomesAConditionAndTextIsMatchedCaseInsensitively() {
        Specification<UserEntity> specification = searchedSpecification(new AdminUserSearchRequest(
                "  JaNe ", " Mail@X.com", "admin", "banned",
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 7), true));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        // username, email, role, not deleted + status, from, to, seeded
        assertEquals(8, predicatesBuiltBy(specification, cb).length);
        verify(cb).like(any(Expression.class), eq("%jane%"));
        verify(cb).like(any(Expression.class), eq("%mail@x.com%"));
        verify(cb).equal(any(), eq(Role.ADMIN));
        verify(cb).isFalse(any());
        verify(cb).equal(any(), eq(UserStatus.BANNED));
        verify(cb).equal(any(), eq(true));
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(AdminDates.startInclusive(LocalDate.of(2026, 11, 1))));
        verify(cb).lessThan(any(Expression.class), eq(AdminDates.endExclusive(LocalDate.of(2026, 11, 7))));
    }

    @Test
    void searchUsersForAdmin_deletedMeansTheDeletedFlagWhateverTheBanStatus() {
        Specification<UserEntity> specification = searchedSpecification(
                new AdminUserSearchRequest(null, null, null, "deleted", null, null));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);

        assertEquals(1, predicatesBuiltBy(specification, cb).length);
        verify(cb).isTrue(any());
        verify(cb, never()).isFalse(any());
    }

    // --------------------------------------------------------------- profile

    @Test
    void getMyProfile_returnsTheProfileWithTheResolvedImageUrl() {
        UUID id = UUID.randomUUID();
        UserEntity me = user(id, Role.USER);
        me.setProfileImage("me.jpg");
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(me));
        when(profileImageUrlResolver.resolve("me.jpg")).thenReturn("https://img/me");

        UserDetailDTO result = userManagementService.getMyProfile(id);

        assertEquals(id.toString(), result.id());
        assertEquals("someone", result.username());
        assertEquals("Some One", result.fullName());
        assertEquals("https://img/me", result.profileImageUrl());
    }

    @Test
    void getMyProfile_aDeletedOrUnknownAccountIsNotFound() {
        UUID id = UUID.randomUUID();
        when(userRepository.findActiveById(id)).thenReturn(Optional.empty());

        assertFails(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND, () -> userManagementService.getMyProfile(id));
    }

    @Test
    void updateMyProfile_changesTheGivenFieldsAndLeavesTheOthers() {
        UUID id = UUID.randomUUID();
        UserEntity me = user(id, Role.USER);
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(me));
        when(userRepository.save(me)).thenReturn(me);

        userManagementService.updateMyProfile(id, new UpdateMyUserRequest("newname", null, "Jane", "Doe", "08123456789", null));

        assertEquals("newname", me.getUsername());
        assertEquals("Jane", me.getFirstName());
        assertEquals("Doe", me.getLastName());
        assertEquals("08123456789", me.getPhoneNumber());
        assertEquals("someone@mail.com", me.getEmail());
    }

    private UserEntity updateBio(String before, String sent) {
        UUID id = UUID.randomUUID();
        UserEntity me = user(id, Role.USER);
        me.setBio(before);
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(me));
        when(userRepository.save(me)).thenReturn(me);

        userManagementService.updateMyProfile(id, new UpdateMyUserRequest(null, null, null, null, null, sent));
        return me;
    }

    @Test
    void updateMyProfile_aBioIsStoredWithoutTheSpacesAroundIt() {
        assertEquals("Penulis kopi\ndan cerita", updateBio(null, "  Penulis kopi\ndan cerita \n").getBio());
    }

    @Test
    void updateMyProfile_aBlankBioRemovesTheBio() {
        assertNull(updateBio("old bio", "").getBio());
        assertNull(updateBio("old bio", "   \n ").getBio());
    }

    @Test
    void updateMyProfile_noBioInTheRequestLeavesTheBioAlone() {
        assertEquals("old bio", updateBio("old bio", null).getBio());
    }

    @Test
    void updateMyProfile_aUsernameSomeoneElseHasIsRefused() {
        UUID id = UUID.randomUUID();
        UserEntity me = user(id, Role.USER);
        when(userRepository.findActiveById(id)).thenReturn(Optional.of(me));
        when(userRepository.existsByUsernameAndIdNot("taken", id)).thenReturn(true);

        assertFails(GlobalMessage.USERNAME_ALREADY_TAKEN, HttpStatus.BAD_REQUEST, () -> userManagementService.updateMyProfile(id,
                new UpdateMyUserRequest("taken", null, null, null, null, null)));

        assertEquals("someone", me.getUsername());
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUserForAdmin_theEmailIsStoredNormalizedAndATakenOneIsRefused() {
        UUID id = UUID.randomUUID();
        UserEntity existing = user(id, Role.USER);
        when(userRepository.findById(id)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);

        userManagementService.updateUserForAdmin(id.toString(),
                new AdminUpdateUserRequest(null, "  New@Mail.COM ", null, null, null, null, null), adminId);
        assertEquals("new@mail.com", existing.getEmail());

        when(userRepository.existsByEmailAndIdNot("busy@mail.com", id)).thenReturn(true);
        assertFails(GlobalMessage.EMAIL_ALREADY_TAKEN, HttpStatus.BAD_REQUEST, () -> userManagementService.updateUserForAdmin(
                id.toString(), new AdminUpdateUserRequest(null, "Busy@Mail.com", null, null, null, null, null), adminId));
        assertEquals("new@mail.com", existing.getEmail());
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateUserForAdmin_everyFieldSentIsAppliedAndNamedInTheAuditOnce() {
        UUID id = UUID.randomUUID();
        UserEntity existing = user(id, Role.USER);
        when(userRepository.findById(id)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);

        userManagementService.updateUserForAdmin(id.toString(), new AdminUpdateUserRequest(
                "newname", "new@mail.com", "Jane", "Doe", "08123456789", "pic.jpg", Role.ADMIN), adminId);

        assertEquals("newname", existing.getUsername());
        assertEquals("Jane", existing.getFirstName());
        assertEquals("Doe", existing.getLastName());
        assertEquals("08123456789", existing.getPhoneNumber());
        assertEquals("pic.jpg", existing.getProfileImage());
        assertEquals(Role.ADMIN, existing.getRole());
        ArgumentCaptor<Map<String, Object>> metadata = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq(AdminAuditAction.USER_UPDATE), eq(AuditTargetType.USER),
                eq(id.toString()), isNull(), metadata.capture());
        assertEquals(List.of("username", "email", "firstName", "lastName", "phoneNumber", "profileImage", "role"),
                metadata.getValue().get("fields"));
    }

    // --------------------------------------------------------------- create

    @Test
    void createUserForAdmin_returnsTheSeededUserWithZeroCounts() {
        UUID id = UUID.randomUUID();
        UserEntity created = user(id, Role.USER);
        created.setSeeded(true);
        var request = new com.rizkysiregar.narrativ.user.AdminCreateUserRequest(
                "sari", "password123", "sari@mail.com", "Sari", "Wulandari");
        when(credentialsPort.createSeededUser(request)).thenReturn(created);

        AdminUserDetailDTO result = userManagementService.createUserForAdmin(request);

        assertEquals(id.toString(), result.id());
        org.junit.jupiter.api.Assertions.assertTrue(result.seeded());
        assertEquals(new AdminUserDetailDTO.Stats(0, 0, 0, 0), result.stats());
    }
}
