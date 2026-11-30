package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.identity.internal.UserDetailsServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserDetailsServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserDetailsServiceImpl service;

    private UserEntity user(UUID id) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setUsername("budi");
        user.setPassword("hash");
        user.setRole(Role.ADMIN);
        return user;
    }

    @Test
    void loadsTheUserByUsernameAsAPrincipalWithItsRole() {
        UUID id = UUID.randomUUID();
        when(userRepository.findByUsername("budi")).thenReturn(Optional.of(user(id)));

        UserDetails details = service.loadUserByUsername("budi");

        assertEquals("budi", details.getUsername());
        assertEquals("hash", details.getPassword());
        assertEquals("ROLE_ADMIN", details.getAuthorities().iterator().next().getAuthority());
        assertEquals(id, ((UserPrincipal) details).getUserId());
    }

    @Test
    void anUnknownUsernameIsRefusedWithTheSameMessageAsAWrongPassword() {
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

        UsernameNotFoundException error = assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername("ghost"));

        // one message for both cases, so a caller cannot tell a missing account from a wrong password
        assertEquals(com.rizkysiregar.narrativ.common.constant.Constants.INVALID_USERNAME_PASSWORD, error.getMessage());
    }

    @Test
    void loadsTheUserByIdForTheSubjectOfAnAccessToken() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.of(user(id)));

        assertEquals(id, service.loadUserById(id).getUserId());
    }

    @Test
    void anUnknownIdIsRefusedTheSameWay() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());

        UsernameNotFoundException error = assertThrows(UsernameNotFoundException.class, () -> service.loadUserById(id));

        assertEquals(com.rizkysiregar.narrativ.common.constant.Constants.INVALID_USERNAME_PASSWORD, error.getMessage());
    }
}
