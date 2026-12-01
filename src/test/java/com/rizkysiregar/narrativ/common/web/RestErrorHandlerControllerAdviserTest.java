package com.rizkysiregar.narrativ.common.web;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RestErrorHandlerControllerAdviserTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new RestErrorHandlerControllerAdviser())
                .build();
    }

    @Test
    void missingRowIsA404NotA500() throws Exception {
        mockMvc.perform(get("/entity-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("404"));
    }

    @Test
    void wrongMethodIsA405NotA500() throws Exception {
        mockMvc.perform(post("/entity-not-found"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("405"));
    }

    @Test
    void missingRequestParameterIsA400NotA500() throws Exception {
        mockMvc.perform(get("/needs-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.message").value(GlobalMessage.BAD_REQUEST.getMessage()));
    }

    @Test
    void businessExceptionKeepsItsStatusAndCode() throws Exception {
        mockMvc.perform(get("/business"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(GlobalMessage.ACCESS_DENIED.getCode()));
    }

    @Test
    void anythingUnexpectedIsStillA500WithAGenericMessage() throws Exception {
        mockMvc.perform(get("/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value(GlobalMessage.INTERNAL_ERROR.getMessage()));
    }

    @Test
    void anUnreadableJsonBodyIsA400() throws Exception {
        mockMvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(GlobalMessage.BAD_REQUEST.getMessage()));
    }

    @Test
    void aBodyThatFailsValidationListsEachFieldWithItsMessage() throws Exception {
        mockMvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\",\"age\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("400"))
                .andExpect(jsonPath("$.message", containsString("name: name is required")))
                .andExpect(jsonPath("$.message", containsString("age: age must not be negative")));
    }

    @Test
    void aConstrainedRequestParameterIsA400WithItsMessage() throws Exception {
        mockMvc.perform(get("/constrained").param("q", "a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("q is too short"));
    }

    @Test
    void aBodyAndAConstrainedParameterTogetherReportTheFieldsOfTheBodyToo() throws Exception {
        mockMvc.perform(post("/mixed").param("q", "long enough").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"age\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("name: name is required"));
    }

    @Test
    void aParameterThatIsNotOfItsTypeIsA400NamingTheParameter() throws Exception {
        mockMvc.perform(get("/needs-param").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("page")));
    }

    @Test
    void aConstraintViolationIsA400() throws Exception {
        mockMvc.perform(get("/constraint-violation"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(GlobalMessage.BAD_REQUEST.getMessage()));
    }

    @Test
    void aTooLargeUploadIsA413() throws Exception {
        mockMvc.perform(get("/too-large"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value(GlobalMessage.BAD_REQUEST_FILE_TO_LARGE.getMessage()));
    }

    @Test
    void wrongCredentialsAndUnknownUsersAreTheSame401SoNobodyCanProbeForAccounts() throws Exception {
        mockMvc.perform(get("/bad-credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(GlobalMessage.BAD_CREDENTIALS.getMessage()));
        mockMvc.perform(get("/unknown-user"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(GlobalMessage.BAD_CREDENTIALS.getMessage()));
    }

    @Test
    void aDisabledAccountIsA401WithItsOwnMessage() throws Exception {
        mockMvc.perform(get("/disabled"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(GlobalMessage.USER_DISABLED.getMessage()));
    }

    @Test
    void aDeniedAuthorizationIsA403() throws Exception {
        mockMvc.perform(get("/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(GlobalMessage.ACCESS_DENIED.getMessage()));
    }

    @Test
    void aBusinessExceptionCarriesItsArgumentsToTheClient() throws Exception {
        mockMvc.perform(get("/locked"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.args[0]").value("15"));
    }

    @Test
    void aServerSideBusinessExceptionKeepsItsStatus() throws Exception {
        mockMvc.perform(get("/business-500"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(GlobalMessage.INTERNAL_ERROR.getCode()));
    }

    @Test
    void aSpringClientErrorOtherThanBadRequestKeepsItsStatusAndReason() throws Exception {
        mockMvc.perform(get("/teapot"))
                .andExpect(status().isIAmATeapot())
                .andExpect(jsonPath("$.code").value("418"))
                .andExpect(jsonPath("$.message").value("I'm a teapot"));
        mockMvc.perform(get("/status-not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(GlobalMessage.NOT_FOUND.getMessage()));
    }

    @RestController
    static class ThrowingController {

        record Person(@NotBlank(message = "name is required") String name,
                      @Min(value = 0, message = "age must not be negative") int age) {
        }

        @PostMapping("/body")
        String body(@Valid @RequestBody Person person) {
            return "ok";
        }

        @PostMapping("/mixed")
        String mixed(@RequestParam("q") @Size(min = 3, message = "q is too short") String q,
                     @Valid @RequestBody Person person) {
            return "ok";
        }

        @GetMapping("/constrained")
        String constrained(@RequestParam("q") @Size(min = 3, message = "q is too short") String q) {
            return "ok";
        }

        @GetMapping("/constraint-violation")
        String constraintViolation() {
            throw new ConstraintViolationException("invalid", java.util.Set.of());
        }

        @GetMapping("/too-large")
        String tooLarge() {
            throw new MaxUploadSizeExceededException(1024);
        }

        @GetMapping("/bad-credentials")
        String badCredentials() {
            throw new BadCredentialsException("bad");
        }

        @GetMapping("/unknown-user")
        String unknownUser() {
            throw new UsernameNotFoundException("nobody");
        }

        @GetMapping("/disabled")
        String disabled() {
            throw new DisabledException("off");
        }

        @GetMapping("/denied")
        String denied() {
            throw new AuthorizationDeniedException("no", new AuthorizationDecision(false));
        }

        @GetMapping("/locked")
        String locked() {
            throw new BusinessException(GlobalMessage.LOGIN_LOCKED, HttpStatus.TOO_MANY_REQUESTS, 15L);
        }

        @GetMapping("/business-500")
        String business500() {
            throw new BusinessException(GlobalMessage.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        }

        @GetMapping("/teapot")
        String teapot() {
            throw new ResponseStatusException(HttpStatus.I_AM_A_TEAPOT);
        }

        @GetMapping("/status-not-found")
        String statusNotFound() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        @GetMapping("/entity-not-found")
        String entityNotFound() {
            throw new EntityNotFoundException("Post Not Found");
        }

        @GetMapping("/needs-param")
        String needsParam(@RequestParam("page") int page) {
            return "ok";
        }

        @GetMapping("/business")
        String business() {
            throw new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN);
        }

        @GetMapping("/boom")
        String boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }
}
