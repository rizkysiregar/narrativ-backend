package com.rizkysiregar.narrativ.support;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.File;

/**
 * Keeps the tests that start a database container out of a run that itself happens inside a container.
 * <p>
 * Testcontainers' own check ({@code disabledWithoutDocker}) only asks whether a Docker socket answers, and inside the
 * Maven container of the Jenkins Test stage one does: {@code --volumes-from} hands over every mount of the Jenkins
 * container, the Docker socket included. Testcontainers then starts PostgreSQL next to that container, but from inside
 * it {@code localhost} is not the Docker host, so every connection is refused and each of these tests fails.
 * <p>
 * Pass {@code -Dnarrativ.docker-tests=true} to run them anyway, for example once the pipeline is set up for it.
 */
public class DockerTestsCondition implements ExecutionCondition {

    static final String FORCE_PROPERTY = "narrativ.docker-tests";
    // present in every Docker container, absent on a developer machine
    private static final String CONTAINER_MARKER = "/.dockerenv";

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        if (Boolean.getBoolean(FORCE_PROPERTY)) {
            return ConditionEvaluationResult.enabled("forced by -D" + FORCE_PROPERTY + "=true");
        }
        if (new File(CONTAINER_MARKER).exists()) {
            return ConditionEvaluationResult.disabled("running inside a container, where a database container cannot be reached; "
                    + "pass -D" + FORCE_PROPERTY + "=true to run it anyway");
        }
        return ConditionEvaluationResult.enabled("not running inside a container");
    }
}
