package com.rizkysiregar.narrativ.identity.internal;


import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.UserAccounts;
import com.rizkysiregar.narrativ.common.constant.Constants;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;


@Service
@Slf4j
public class UserDetailsServiceImpl implements UserDetailsService {

    final UserAccounts userAccounts;
    public UserDetailsServiceImpl(UserAccounts userAccounts) {
        this.userAccounts = userAccounts;
    }


    @Override
    public @NonNull UserDetails loadUserByUsername(@NonNull String username) throws UsernameNotFoundException {
        Optional<UserEntity> user = userAccounts.findByUsername(username);

        if (user.isEmpty()) {
            throw new UsernameNotFoundException(Constants.INVALID_USERNAME_PASSWORD);
        }

        return UserPrincipals.from(user.get());
    }

    /** The lookup behind an access token: its subject is the user id, which never changes. */
    public @NonNull UserPrincipal loadUserById(@NonNull UUID userId) throws UsernameNotFoundException {
        return userAccounts.findById(userId)
                .map(UserPrincipals::from)
                .orElseThrow(() -> new UsernameNotFoundException(Constants.INVALID_USERNAME_PASSWORD));
    }
}
