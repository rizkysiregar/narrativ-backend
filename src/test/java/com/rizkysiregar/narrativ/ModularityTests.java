package com.rizkysiregar.narrativ;

import org.junit.jupiter.api.Test;
import com.rizkysiregar.narrativ.support.ModulithModel;
import org.springframework.modulith.core.ApplicationModules;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The module structure as Spring Modulith sees it (docs/modulith-migration.md, Phase 4).
 *
 * <p>{@code verify()} fails the build on any boundary violation: a dependency between modules that the module's
 * {@code @ApplicationModule(allowedDependencies = ...)} does not list, a use of a type that is not part of the other
 * module's API (its root package or a named interface such as {@code entity} or {@code events}), and any cycle. The
 * allowed dependencies are the graph of §3.3 of the plan; changing one is a decision (§5), not a fix of this test.
 */
class ModularityTests {

    private final ApplicationModules modules = ModulithModel.load();

    @Test
    void theApplicationConsistsOfThePlannedModules() {
        assertThat(modules.stream().map(module -> module.getIdentifier().toString()))
                .containsExactlyInAnyOrder("common", "identity", "user", "social", "post", "engagement", "feed",
                        "notification", "moderation", "audit", "parameter", "chat", "storage", "email", "metrics",
                        "legal");
    }

    @Test
    void theModulesRespectTheirBoundaries() {
        modules.verify();
    }
}
