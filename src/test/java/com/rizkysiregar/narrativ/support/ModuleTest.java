package com.rizkysiregar.narrativ.support;

import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.AliasFor;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Put on a module test (docs/modulith-migration.md, step 4d): one module of the application is started on its own, on a
 * real PostgreSQL whose schema is built by the Flyway migrations, and exercised through its published API. The module
 * is the one whose package the annotated test class is in, which is why this is an annotation on each test and not a
 * base class (Modulith reads the package of the class that carries it). What a module uses from other modules is not
 * started: the test declares the beans it needs as {@code @MockitoBean}.
 *
 * <p>What is switched off, and why: {@code application.yml} (it needs the environment of a deployment), and the
 * auto-configuration of Redis, mail and Quartz, which no module test talks to (RabbitMQ and Kafka stay, with their
 * listeners not started). Like the repository
 * tests, these tests are skipped without Docker and inside the Jenkins container, see {@link DockerTestsCondition}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ApplicationModuleTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ExtendWith(DockerTestsCondition.class)
@Testcontainers(disabledWithoutDocker = true)
@ContextConfiguration(initializers = SharedPostgresInitializer.class)
@TestPropertySource(properties = {
        // src/test/resources/module-test.yml
        "spring.config.name=module-test",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.baseline-on-migrate=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        // small pools: many contexts stay cached in one run and share one database
        "spring.datasource.hikari.maximum-pool-size=3",
        "spring.datasource.hikari.minimum-idle=0",
        "management.tracing.export.zipkin.enabled=false",
        "management.zipkin.tracing.export.enabled=false",
        // the @RabbitListeners and @KafkaListeners of a module need their infrastructure to exist, but no module test talks
        // to a broker: the listener containers do not start, and no topic is created
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false",
        "spring.kafka.bootstrap-servers=localhost:1",
        "spring.autoconfigure.exclude="
                + "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
                + "org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration,"
                + "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration,"
                + "org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration,"
                + "org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration"
})
public @interface ModuleTest {

    /**
     * Modules whose beans and entities are started with the tested one. Needed when the module's JPA entities refer to
     * entities of other modules (decision D2 of the plan keeps those associations): Hibernate must know both.
     */
    @AliasFor(annotation = ApplicationModuleTest.class, attribute = "extraIncludes")
    String[] extraIncludes() default {};
}
