package com.rizkysiregar.narrativ.common.web;

import com.rizkysiregar.narrativ.support.ControllerTestSupport;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The envelope applies to every controller of the application, wherever its package is. Controllers live in their
 * module's {@code web} package (docs/modulith-migration.md), not in one fixed controller package; when the scope was a
 * package name, a moved controller silently lost the envelope and its OpenAPI error responses.
 */
class ResponseEnvelopeScopeTest {

    /** Declared outside the old {@code com.rizkysiregar.narrativ.controller} package on purpose. */
    @RestController
    static class ModuleController {
        @GetMapping("/module-thing")
        public Thing thing() {
            return new Thing("a");
        }
    }

    record Thing(String name) {
    }

    @Test
    void wrapsTheAnswerOfAControllerOutsideTheOldControllerPackage() throws Exception {
        ControllerTestSupport.standalone(new ModuleController())
                .perform(get("/module-thing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("a"));
    }

    @Test
    void documentsTheErrorsOfAControllerOutsideTheOldControllerPackage() throws Exception {
        Operation operation = new Operation().responses(new ApiResponses().addApiResponse("200", new ApiResponse()));
        HandlerMethod handler = new HandlerMethod(new ModuleController(), ModuleController.class.getMethod("thing"));

        new ResponseEnvelopeCustomizer().customize(operation, handler);

        assertThat(operation.getResponses()).containsKey("default");
    }
}
