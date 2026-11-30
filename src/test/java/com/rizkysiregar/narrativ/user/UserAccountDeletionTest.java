package com.rizkysiregar.narrativ.user;

import com.rizkysiregar.narrativ.audit.AuditLogService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.util.Operation;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.events.UserDeleted;
import com.rizkysiregar.narrativ.user.internal.DeleteAccountRequest;
import com.rizkysiregar.narrativ.user.internal.ProfileImageService;
import com.rizkysiregar.narrativ.user.internal.UserActivityCountsRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * What the user module itself does when an account is deleted: check the proof, anonymize the row, announce it.
 * What the other modules remove in reaction is tested next to their listeners (post, engagement, social,
 * notification, identity).
 */
@ExtendWith(MockitoExtension.class)
class UserAccountDeletionTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private CredentialsPort credentialsPort;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private ProfileImageService profileImageService;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private UserActivityCountsRepository activityCounts;
    @Mock
    private ProfileImageUrlResolver profileImageUrlResolver;

    @InjectMocks
    private UserManagementService service;

    private final UUID userId = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private UserEntity user(Role role) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("someone");
        user.setEmail("someone@mail.com");
        user.setFirstName("Some");
        user.setLastName("One");
        user.setPhoneNumber("0812345678");
        user.setGoogleId("google-1");
        user.setProfileImage("u/PROFILE_PICTURE/a.jpg");
        user.setRole(role);
        return user;
    }

    @Test
    void deleteWithWrongProofChangesNothing() {
        UserEntity user = user(Role.USER);
        when(userRepository.findActiveById(userId)).thenReturn(Optional.of(user));
        when(credentialsPort.confirmsIdentity(user, "wrong", null)).thenReturn(false);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.deleteMyAccount(userId, new DeleteAccountRequest("wrong", null)));

        assertEquals(GlobalMessage.CONFIRMATION_FAILED.getMessage(), e.getMessage());
        assertEquals(HttpStatus.FORBIDDEN, e.getHttpStatus());
        assertFalse(user.isDeleted());
        verify(userRepository, never()).save(user);
        verifyNoInteractions(profileImageService, events);
        verify(credentialsPort, never()).revokeSessions(userId);
    }

    @Test
    void adminAccountsCannotBeDeletedFromTheApp() {
        when(userRepository.findActiveById(userId)).thenReturn(Optional.of(user(Role.ADMIN)));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.deleteMyAccount(userId, new DeleteAccountRequest("pw", null)));

        assertEquals(GlobalMessage.CANNOT_DELETE_ADMIN.getMessage(), e.getMessage());
        verifyNoInteractions(events, profileImageService);
    }

    @Test
    void deleteRemovesTheProfileImageAnonymizesTheAccountThenAnnouncesIt() {
        UserEntity user = user(Role.USER);
        String oldPassword = user.getPassword();
        when(userRepository.findActiveById(userId)).thenReturn(Optional.of(user));
        when(credentialsPort.confirmsIdentity(user, "pw", null)).thenReturn(true);
        when(credentialsPort.unusablePasswordHash()).thenReturn("random-hash");

        assertEquals(Operation.DELETED, service.deleteMyAccount(userId, new DeleteAccountRequest("pw", null)));

        // every other module removes its part in a listener of this event, inside the same transaction
        InOrder order = inOrder(profileImageService, userRepository, events);
        order.verify(profileImageService).deleteProfileImage(userId);
        order.verify(userRepository).save(user);
        order.verify(events).publishEvent(new UserDeleted(userId));
        assertTrue(user.isDeleted());
        assertEquals("del_111111112222", user.getUsername());
        assertEquals("deleted-11111111222233334444555555555555@deleted.invalid", user.getEmail());
        assertEquals("Deleted", user.getFirstName());
        assertEquals("User", user.getLastName());
        assertNull(user.getPhoneNumber());
        assertNull(user.getGoogleId());
        assertNull(user.getProfileImage());
        assertEquals("random-hash", user.getPassword());
        assertFalse(oldPassword != null && oldPassword.equals(user.getPassword()));
    }

    @Test
    void usernameFitsTheColumn() {
        ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
        UserEntity user = user(Role.USER);
        when(userRepository.findActiveById(userId)).thenReturn(Optional.of(user));
        when(credentialsPort.confirmsIdentity(user, null, "id-token")).thenReturn(true);

        service.deleteMyAccount(userId, new DeleteAccountRequest(null, "id-token"));

        verify(userRepository).save(saved.capture());
        assertTrue(saved.getValue().getUsername().length() <= 16);
    }
}
