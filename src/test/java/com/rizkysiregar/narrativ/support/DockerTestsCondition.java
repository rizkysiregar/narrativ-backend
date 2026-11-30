package com.rizkysiregar.narrativ.support;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.File;

/**
 * Decides whether the tests that start a database container run.
 * <ul>
 *   <li>On a developer machine they run (without Docker Testcontainers' own check skips them).</li>
 *   <li>Inside a container, such as the Maven container of the Jenkins Test stage, they are skipped. There a Docker
 *       socket is reachable ({@code --volumes-from} hands over every mount of the Jenkins container), so
 *       Testcontainers' own check passes, but the build failed with 132 errors there, and the database container is
 *       started next to the Maven container, where {@code localhost} is not the host.</li>
 *   <li>{@code -Dnarrativ.docker-tests=true} runs them anyway, {@code =false} skips them anywhere.</li>
 * </ul>
 * The first use of the container prints a {@code DB-TEST-DIAG} line (see PostgresRepositoryTest) to help with finding
 * out why it fails when the tests are switched on in a build.
 */
public class DockerTestsCondition implements ExecutionCondition {

    static final String PROPERTY = "narrativ.docker-tests";
    // present in every Docker container, absent on a developer machine
    private static final String CONTAINER_MARKER = "/.dockerenv";

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        String switchValue = System.getProperty(PROPERTY);
        if ("true".equalsIgnoreCase(switchValue)) {
            return ConditionEvaluationResult.enabled("forced by -D" + PROPERTY + "=true");
        }
        if ("false".equalsIgnoreCase(switchValue)) {
            return ConditionEvaluationResult.disabled("switched off by -D" + PROPERTY + "=false");
        }
        if (new File(CONTAINER_MARKER).exists()) {
            return ConditionEvaluationResult.disabled("running inside a container; pass -D" + PROPERTY + "=true to run it anyway");
        }
        return ConditionEvaluationResult.enabled("not running inside a container");
    }
}
