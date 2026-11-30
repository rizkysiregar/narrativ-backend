package com.rizkysiregar.narrativ.repository;

import com.rizkysiregar.narrativ.support.DockerTestsCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base of the repository tests: the JPA slice of the application on a real PostgreSQL (same major version as
 * docker-compose.yml) whose schema is built by the Flyway migrations, so a query is run exactly as in production.
 * <p>
 * One container serves the whole test run. A container per test class would be stopped when its class ends while
 * Spring keeps the cached context, which then points at a port nobody listens on any more. It is started when the
 * first context is built, so a run without Docker skips these tests (nothing is started) instead of failing them;
 * the Testcontainers reaper removes the container when the JVM ends.
 * <p>
 * A run inside a container (the Jenkins Test stage) skips them too, see {@link DockerTestsCondition}: there a Docker
 * socket is reachable but the database container is not.
 */
@DataJpaTest
@ExtendWith(DockerTestsCondition.class)
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.baseline-on-migrate=false",
        "spring.jpa.hibernate.ddl-auto=validate"
})
abstract class PostgresRepositoryTest {

    private static PostgreSQLContainer postgres;

    private static synchronized PostgreSQLContainer postgres() {
        if (postgres == null) {
            postgres = new PostgreSQLContainer("postgres:17-alpine");
            postgres.start();
        }
        return postgres;
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgreSQLContainer container = postgres();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }
}
