package com.rizkysiregar.narrativ.support;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * The switch of the tests that start a database container: they run, unless {@code -Dnarrativ.docker-tests=false} is
 * passed to Maven. (Without Docker they are skipped anyway, by Testcontainers' own check.)
 * <p>
 * The switch is there for a build where such a container cannot be reached, so that the tests can be turned off with
 * one option in the Maven command instead of a code change. Inside the Maven container of the Jenkins Test stage the
 * database container runs next to it on the host, and {@code localhost} there is not the host; the Jenkinsfile passes
 * {@code TESTCONTAINERS_HOST_OVERRIDE} and {@code --add-host} so that it can be reached.
 */
public class DockerTestsCondition implements ExecutionCondition {

    static final String PROPERTY = "narrativ.docker-tests";

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        if ("false".equalsIgnoreCase(System.getProperty(PROPERTY))) {
            return ConditionEvaluationResult.disabled("switched off by -D" + PROPERTY + "=false");
        }
        return ConditionEvaluationResult.enabled("run unless -D" + PROPERTY + "=false");
    }
}
