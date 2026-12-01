package com.rizkysiregar.narrativ.user.internal;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateMyUserRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static UpdateMyUserRequest withBio(String bio) {
        return new UpdateMyUserRequest(null, null, null, null, null, bio);
    }

    @Test
    void noBioAnEmptyBioAndABioOfExactlyTheLimitAreAccepted() {
        assertTrue(validator.validate(withBio(null)).isEmpty());
        assertTrue(validator.validate(withBio("")).isEmpty());
        assertTrue(validator.validate(withBio("x".repeat(160))).isEmpty());
    }

    @Test
    void aBioOverTheLimitIsRejectedOnTheBioField() {
        var violations = validator.validate(withBio("x".repeat(161)));

        assertEquals(1, violations.size());
        assertEquals("bio", violations.iterator().next().getPropertyPath().toString());
    }
}
