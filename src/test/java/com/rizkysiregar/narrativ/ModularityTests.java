package com.rizkysiregar.narrativ;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.Violations;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The module structure as Spring Modulith sees it (docs/modulith-migration.md).
 *
 * <p>Phase 0: informational only. It prints the modules and the number of violations and never fails, because the
 * code is still packaged by layer. At the end of Phase 1 this becomes a ratchet (the count may not exceed a recorded
 * baseline, D9), and in Phase 4 a strict {@code verify()}.
 */
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(NarrativApplication.class);

    @Test
    void printsTheModuleStructure() {
        Violations violations = modules.detectViolations();

        System.out.println(modules);
        System.out.println("MODULITH violations=" + violations.getMessages().size());
        // the full list is long; ask for it with: ./mvnw test -Dtest=ModularityTests -Dmodulith.violations=print
        if ("print".equals(System.getProperty("modulith.violations"))) {
            violations.getMessages().forEach(message -> System.out.println("MODULITH violation: " + message));
        }

        assertThat(modules.stream()).isNotEmpty();
    }
}
