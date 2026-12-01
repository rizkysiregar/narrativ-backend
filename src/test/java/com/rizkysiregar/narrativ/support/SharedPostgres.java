package com.rizkysiregar.narrativ.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * The one PostgreSQL container of a test run, shared by the repository tests ({@link PostgresRepositoryTest}) and the
 * module tests ({@link ModuleTest}). A container per test class would be stopped when its class ends while Spring keeps
 * the cached context, which then points at a port nobody listens on any more. It is started when the first context is
 * built, so a run without Docker skips those tests (nothing is started) instead of failing them; the Testcontainers
 * reaper removes the container when the JVM ends.
 */
final class SharedPostgres {

    private static PostgreSQLContainer postgres;

    private static synchronized PostgreSQLContainer postgres() {
        if (postgres == null) {
            PostgreSQLContainer container = new PostgreSQLContainer("postgres:17-alpine")
                    // Spring caches every context of a test run, and each holds a connection pool: the default of 100
                    // connections ran out ("too many clients") once the module tests were added
                    .withCommand("postgres", "-c", "max_connections=400");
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

    /** Points the datasource of the context at the container. */
    static void register(DynamicPropertyRegistry registry) {
        PostgreSQLContainer container = postgres();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }

    private SharedPostgres() {
    }
}
