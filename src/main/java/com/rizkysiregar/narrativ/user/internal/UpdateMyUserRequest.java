package com.rizkysiregar.narrativ.user.internal;

import com.rizkysiregar.narrativ.user.UsernameRules;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateMyUserRequest(
        @Size(min = 3, max = 16, message = "{validation.username.size16}")
        @Pattern(regexp = UsernameRules.PATTERN, message = "{validation.username.pattern}")
        String username,

        @Email(message = "{validation.email.invalid}")
        String email,

        @Size(min = 2, max = 50, message = "{validation.firstName.size}")
        String firstName,

        @Size(min = 2, max = 50, message = "{validation.lastName.size}")
        String lastName,

        @Pattern(regexp = "^[0-9]+$", message = "{validation.phone.digits}")
        @Size(min = 10, max = 13, message = "{validation.phone.size}")
        String phoneNumber,

        // null leaves the bio as it is, an empty or blank text removes it
        @Size(max = 160, message = "{validation.bio.size}")
        String bio
) {
}
