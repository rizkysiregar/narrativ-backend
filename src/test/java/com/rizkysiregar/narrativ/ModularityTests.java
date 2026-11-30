package com.rizkysiregar.narrativ;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.Violations;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The module structure as Spring Modulith sees it (docs/modulith-migration.md).
 *
 * <p>Phases 2 and 3: a ratchet (D9). The number of violations may not exceed {@link #BASELINE}; when a change
 * removes violations, lower the baseline to the new count in the same commit and record it in §7 of the plan. Never
 * raise it. Phase 4 replaces this with a strict {@code verify()}.
 */
class ModularityTests {

    /** Violations allowed now: 1061 at the end of Phase 1, lowered as Phases 2 and 3 remove them (history in §7). */
    static final int BASELINE = 181;

    private final ApplicationModules modules = ApplicationModules.of(NarrativApplication.class);

    @Test
    void theApplicationConsistsOfThePlannedModules() {
        assertThat(modules.stream().map(module -> module.getIdentifier().toString()))
                .containsExactlyInAnyOrder("common", "identity", "user", "social", "post", "engagement", "feed",
                        "notification", "moderation", "audit", "parameter", "chat", "storage", "email", "metrics",
                        "legal");
    }

    @Test
    void theNumberOfViolationsNeverGrows() {
        Violations violations = modules.detectViolations();
        int count = violations.getMessages().size();

        System.out.println(modules);
        System.out.println("MODULITH violations=" + count + " baseline=" + BASELINE);
        // the full list is long; ask for it with: ./mvnw test -Dtest=ModularityTests -Dmodulith.violations=print
        if ("print".equals(System.getProperty("modulith.violations"))) {
            violations.getMessages().forEach(message -> System.out.println("MODULITH violation: " + message));
        }

        assertThat(count)
                .as("Spring Modulith violations (docs/modulith-migration.md, D9); lower BASELINE when this goes down")
                .isLessThanOrEqualTo(BASELINE);
    }
}
