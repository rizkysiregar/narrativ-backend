package com.rizkysiregar.narrativ.util;

import com.rizkysiregar.narrativ.model.entity.UserEntity;
import com.rizkysiregar.narrativ.model.request.constraint.UsernameRules;
import com.rizkysiregar.narrativ.repository.UserRepository;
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

    @Test
    void aLongNameIsCutToWhatTheDatabaseAllows() {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());

        String username = generator.generateFromEmail("firstname.lastname.verylong@gmail.com");

        // users.username is VARCHAR(16): the first 16 characters of the name, not the whole of it
        assertEquals("firstnamelastnam", username);
        assertEquals(16, username.length());
    }

    @Test
    void aNameOfExactlySixteenCharactersIsKeptAsItIs() {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());

        assertEquals("abcdefghijklmnop", generator.generateFromEmail("abcdefghijklmnop@mail.com"));
    }

    @Test
    void aTakenLongNameKeepsRoomForTheSuffixSoItStillFits() {
        when(userRepository.findByUsername("firstnamelastnam")).thenReturn(Optional.of(new UserEntity()));
        when(userRepository.findByUsername(org.mockito.ArgumentMatchers.argThat(name -> name != null && name.matches("firstnamelas\\d{4}"))))
                .thenReturn(Optional.empty());

        String username = generator.generateFromEmail("firstname.lastname.verylong@gmail.com");

        // 12 letters of the name + 4 digits = 16
        assertTrue(username.matches("firstnamelas\\d{4}"), username);
        assertEquals(16, username.length());
    }

    @Test
    void everyGeneratedNameIsAValidUsername() {
        when(userRepository.findByUsername(anyString())).thenReturn(Optional.empty());

        for (String email : new String[]{"a@x.com", "x.y.z@x.com", "ÉMILE.zola@x.com", "__@x.com",
                "a-very-long-and-complicated.address+tag@x.com"}) {
            String username = generator.generateFromEmail(email);

            assertTrue(username.length() >= 3 && username.length() <= 16, email + " -> " + username);
            assertTrue(username.matches(UsernameRules.PATTERN), email + " -> " + username);
        }
    }
}
