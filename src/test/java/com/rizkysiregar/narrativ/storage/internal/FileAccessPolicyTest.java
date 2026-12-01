package com.rizkysiregar.narrativ.storage.internal;

import com.rizkysiregar.narrativ.identity.internal.UserPrincipals;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileAccessPolicyTest {

    private final FileAccessPolicy policy = new FileAccessPolicy();
    private final UUID aliceId = UUID.randomUUID();

    private UserPrincipal principal(String username, Role role) {
        UserEntity user = new UserEntity();
        user.setId(username.equals("alice") ? aliceId : UUID.randomUUID());
        user.setUsername(username);
        user.setRole(role);
        return UserPrincipals.from(user);
    }

    private void assertFails(HttpStatus status, GlobalMessage message, Runnable action) {
        BusinessException e = assertThrows(BusinessException.class, action::run);
        assertEquals(status, e.getHttpStatus());
        assertEquals(message.getMessage(), e.getMessage());
    }

    @Test
    void ownerCanReadHisPostMedia() {
        assertDoesNotThrow(() -> policy.checkRead(principal("alice", Role.USER), aliceId + "/POST_FEED/a.jpg"));
        assertDoesNotThrow(() -> policy.checkRead(principal("alice", Role.USER), aliceId + "/POST_FEED/b_thumb.jpg"));
    }

    @Test
    void aKeyUnderAUsernameIsNotOwnedByWhoeverHoldsThatUsernameNow() {
        // older keys were written under the username; it may have been renamed and taken by somebody else since
        assertFails(HttpStatus.FORBIDDEN, GlobalMessage.ACCESS_DENIED,
                () -> policy.checkRead(principal("alice", Role.USER), "alice/POST_FEED/a.jpg"));
    }

    @Test
    void otherUsersCannotReadPostMediaThroughTheFilesEndpoint() {
        assertFails(HttpStatus.FORBIDDEN, GlobalMessage.ACCESS_DENIED,
                () -> policy.checkRead(principal("bob", Role.USER), aliceId + "/POST_FEED/a.jpg"));
    }

    @Test
    void everybodyCanReadProfilePictures() {
        assertDoesNotThrow(() -> policy.checkRead(principal("bob", Role.USER), "alice/PROFILE_PICTURE/x_upload.png"));
    }

    @Test
    void adminCanReadAnything() {
        assertDoesNotThrow(() -> policy.checkRead(principal("root", Role.ADMIN), "alice/POST_FEED/a.jpg"));
    }

    @Test
    void unknownGroupsAreForbidden() {
        assertFails(HttpStatus.FORBIDDEN, GlobalMessage.ACCESS_DENIED,
                () -> policy.checkRead(principal("alice", Role.USER), "alice/SECRETS/a.jpg"));
    }

    @Test
    void malformedPathsAreBadRequests() {
        UserPrincipal alice = principal("alice", Role.USER);
        for (String path : new String[]{null, " ", "/alice/POST_FEED/a.jpg", "alice/POST_FEED/../../bob/POST_FEED/a.jpg",
                "alice/POST_FEED", "alice//a.jpg", "alice\\POST_FEED\\a.jpg"}) {
            assertFails(HttpStatus.BAD_REQUEST, GlobalMessage.BAD_REQUEST, () -> policy.checkRead(alice, path));
        }
    }
}
