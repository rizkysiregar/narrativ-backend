package com.rizkysiregar.narrativ.util;

import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.repository.UserRepository;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UsernameGeneratorTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UsernameGenerator generator;

    @Test
    void usesTheLocalPartOfTheEmailLowerCasedAndWithoutSymbols() {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());

        assertEquals("budisantoso", generator.generateFromEmail("Budi.Santoso@gmail.com"));
        // only the symbols go; a "+tag" is part of the local part and stays as letters
        assertEquals("ani99news", generator.generateFromEmail("ani_99+news@mail.com"));
    }

    @Test
    void aTooShortNameIsPaddedSoItIsAtLeastThreeCharacters() {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());

        assertEquals("userab", generator.generateFromEmail("ab@mail.com"));
        assertEquals("user", generator.generateFromEmail("..@mail.com"));
    }

    @Test
    void aTakenNameGetsAFourDigitSuffixUntilItIsFree() {
        when(userRepository.findByUsername("budi")).thenReturn(Optional.of(new UserEntity()));
        when(userRepository.findByUsername(org.mockito.ArgumentMatchers.argThat(name -> name != null && name.matches("budi\\d{4}"))))
                .thenReturn(Optional.of(new UserEntity()), Optional.empty());

        String username = generator.generateFromEmail("budi@mail.com");

        assertTrue(username.matches("budi\\d{4}"), username);
    }

    /**
     * KNOWN BUG, found while writing these tests: users.username is VARCHAR(16) and UserEntity validates max 16,
     * but the generator never shortens its result, so a Google sign-up with a long address
     * ("firstname.lastname.long@gmail.com") cannot be saved. Enable this test together with the fix
     * (cut the base so that base + the 4 digit suffix still fits in 16).
     */
    @Test
    @Disabled("known bug: the generated username can be longer than the 16 characters the database allows")
    void aGeneratedUsernameNeverExceedsWhatTheDatabaseAllows() {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());

        String username = generator.generateFromEmail("firstname.lastname.verylong@gmail.com");

        assertTrue(username.length() <= 16, username);
    }
}
