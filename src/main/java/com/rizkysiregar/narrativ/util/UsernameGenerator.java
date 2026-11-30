package com.rizkysiregar.narrativ.util;

import com.rizkysiregar.narrativ.model.request.constraint.UsernameRules;
import com.rizkysiregar.narrativ.repository.UserRepository;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

@Component
@AllArgsConstructor
public class UsernameGenerator {
    // nextInt(1000, 9999) always has four digits
    private static final int SUFFIX_DIGITS = 4;

    private final UserRepository userRepository;

    public String generateFromEmail(String email) {
        String base = email.split("@")[0]
                .replaceAll("[^a-zA-Z0-9]", "")
                .toLowerCase();

        if (base.length() < 3) base = "user" + base;

        String candidate = cut(base, UsernameRules.MAX_LENGTH);
        while (userRepository.findByUsername(candidate).isPresent()) {
            // the base is cut first so that base + suffix still fits in what the database allows
            candidate = cut(base, UsernameRules.MAX_LENGTH - SUFFIX_DIGITS)
                    + ThreadLocalRandom.current().nextInt(1000, 9999);
        }
        return candidate;
    }

    private static String cut(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
