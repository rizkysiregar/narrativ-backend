package com.rizkysiregar.narrativ.support;

import com.rizkysiregar.narrativ.support.DockerTestsCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import com.rizkysiregar.narrativ.NarrativApplication;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Base of the repository tests: the JPA slice of the application on a real PostgreSQL (same major version as
 * docker-compose.yml) whose schema is built by the Flyway migrations, so a query is run exactly as in production.
 * <p>
 * One container serves the whole test run. A container per test class would be stopped when its class ends while
 * Spring keeps the cached context, which then points at a port nobody listens on any more. It is started when the
 * first context is built, so a run without Docker skips these tests (nothing is started) instead of failing them;
 * the Testcontainers reaper removes the container when the JVM ends.
 * <p>
 * A run inside a container (the Jenkins Test stage) skips them, see {@link DockerTestsCondition}, which also has the
 * switch to force them on or off.
 */
@DataJpaTest
// The application class, named instead of discovered: discovery walks up from the test's package and takes the first
// @SpringBootConfiguration it finds, which can be a nested test configuration of another test in the same module
// package (EngagementEventConsumerKafkaTest.TestApp in engagement.internal). Same configuration as before.
@ContextConfiguration(classes = NarrativApplication.class)
@ExtendWith(DockerTestsCondition.class)
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        // do not load application.yml: it needs the deployment env vars (SPRING_PROFILES_ACTIVE and more), which come from
        // a .env file that a fresh checkout or CI does not have; the context then failed in 0.3 s before any container started
        "spring.config.name=repository-test",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.baseline-on-migrate=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
public abstract class PostgresRepositoryTest {

    private static PostgreSQLContainer postgres;

    private static synchronized PostgreSQLContainer postgres() {
        if (postgres == null) {
            PostgreSQLContainer container = new PostgreSQLContainer("postgres:17-alpine");
            try {
                container.start();
            } catch (RuntimeException e) {
                // the failure of the first test is the real one, the others only repeat "failure threshold exceeded"
                System.out.println("DB-TEST-DIAG the database container did not start: " + rootCause(e));
                throw e;
            }
            postgres = container;
            report(container);
        }
        return postgres;
    }

    /** One line in the build log that says where the database container is and whether this JVM can reach it. */
    private static void report(PostgreSQLContainer container) {
        String host = container.getHost();
        int port = container.getFirstMappedPort();
        String reachable;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 3000);
            reachable = "yes";
        } catch (Exception e) {
            reachable = "NO (" + e + ")";
        }
        String dockerVersion;
        try {
            dockerVersion = DockerClientFactory.instance().client().versionCmd().exec().getVersion();
        } catch (Exception e) {
            dockerVersion = "unknown (" + e.getClass().getSimpleName() + ")";
        }
        System.out.println("DB-TEST-DIAG database container at " + host + ":" + port + ", reachable from the test JVM: " + reachable
                + " | Docker " + dockerVersion
                + " | TESTCONTAINERS_HOST_OVERRIDE=" + System.getenv("TESTCONTAINERS_HOST_OVERRIDE")
                + " DOCKER_HOST=" + System.getenv("DOCKER_HOST"));
    }

    private static String rootCause(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSQLContainer container = postgres();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }
}
