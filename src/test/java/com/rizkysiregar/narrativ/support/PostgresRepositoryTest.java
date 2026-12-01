package com.rizkysiregar.narrativ.support;

import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import com.rizkysiregar.narrativ.NarrativApplication;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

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
        "spring.jpa.hibernate.ddl-auto=validate",
        // small pools: many contexts stay cached in one run and share one database
        "spring.datasource.hikari.maximum-pool-size=3",
        "spring.datasource.hikari.minimum-idle=0"
})
public abstract class PostgresRepositoryTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        SharedPostgres.register(registry);
    }
}
