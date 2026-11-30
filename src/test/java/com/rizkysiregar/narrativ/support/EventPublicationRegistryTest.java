package com.rizkysiregar.narrativ.support;

import com.rizkysiregar.narrativ.common.config.AsyncConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.DeferredImportSelector;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.stereotype.Component;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The event publication registry end to end, on Postgres with the real V24 table (docs/modulith-migration.md, D5,
 * D33): an event published in a transaction is stored with it, its {@code @ApplicationModuleListener} runs after the
 * commit on the module listener executor, a completed publication is deleted, and one whose listener failed stays
 * until it is resubmitted. The slice cannot load the registry's package-private auto-configurations by class, so a
 * deferred selector names them.
 */
@Import({AsyncConfig.class, EventPublicationRegistryTest.WithTheRegistryEntities.class, EventPublicationRegistryTest.RegistryConfigurations.class,
        EventPublicationRegistryTest.PingLog.class, EventPublicationRegistryTest.PingListener.class})
@TestPropertySource(properties = "spring.modulith.events.completion-mode=delete")
// the test of the listener must not run inside the rolled back transaction of the data JPA test
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EventPublicationRegistryTest extends PostgresRepositoryTest {

    record Ping(UUID id) {
    }

    /**
     * The registry's entities next to the application's. A normal application gets them through the registry's own
     * {@code @AutoConfigurationPackage}; the slice, which imports the configurations by hand, names them.
     */
    @TestConfiguration
    @EntityScan(basePackages = {"com.rizkysiregar.narrativ", "org.springframework.modulith.events.jpa.updating"})
    static class WithTheRegistryEntities {
    }

    static class RegistryConfigurations implements DeferredImportSelector {
        @Override
        public String[] selectImports(AnnotationMetadata importingClassMetadata) {
            return new String[]{
                    "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration",
                    // the JPA repository first: the registry of the core configuration is conditional on it
                    "org.springframework.modulith.events.jpa.JpaEventPublicationAutoConfiguration",
                    "org.springframework.modulith.events.config.EventPublicationAutoConfiguration",
                    "org.springframework.modulith.events.jackson.JacksonEventSerializationConfiguration"};
        }
    }

    /** What the listener saw; a plain bean, because the listener itself is an AOP proxy (@Async, @Transactional). */
    @Component
    static class PingLog {
        final List<String> threads = new CopyOnWriteArrayList<>();
        final List<UUID> received = new CopyOnWriteArrayList<>();
        final AtomicBoolean failing = new AtomicBoolean();
    }

    @Component
    static class PingListener {
        private final PingLog log;

        PingListener(PingLog log) {
            this.log = log;
        }

        @ApplicationModuleListener
        void on(Ping ping) {
            log.threads.add(Thread.currentThread().getName());
            if (log.failing.get()) {
                throw new IllegalStateException("broker down");
            }
            log.received.add(ping.id());
        }
    }

    @Autowired
    private ApplicationEventPublisher publisher;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PingLog listener;
    @Autowired
    private IncompleteEventPublications incomplete;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM event_publication");
        listener.threads.clear();
        listener.received.clear();
        listener.failing.set(false);
    }

    private int publications() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM event_publication", Integer.class);
    }

    @Test
    void anEventPublishedInATransactionIsHandledAfterTheCommitOnTheModuleExecutorAndThenForgotten() {
        UUID id = UUID.randomUUID();

        transactions.executeWithoutResult(status -> {
            publisher.publishEvent(new Ping(id));
            // not handled before the commit (the insert itself is flushed with it)
            assertThat(listener.received).isEmpty();
        });

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(listener.received).containsExactly(id));
        assertThat(listener.threads).allMatch(name -> name.startsWith("module-listener-"));
        // completion-mode delete: what was delivered leaves the table
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(publications()).isZero());
    }

    @Test
    void aRolledBackTransactionPublishesNothing() throws InterruptedException {
        transactions.executeWithoutResult(status -> {
            publisher.publishEvent(new Ping(UUID.randomUUID()));
            status.setRollbackOnly();
        });

        Thread.sleep(500);
        assertThat(listener.received).isEmpty();
        assertThat(publications()).isZero();
    }

    @Test
    void aFailedListenerLeavesThePublicationUntilItIsResubmitted() {
        UUID id = UUID.randomUUID();
        listener.failing.set(true);

        transactions.executeWithoutResult(status -> publisher.publishEvent(new Ping(id)));

        await().atMost(Duration.ofSeconds(10)).until(() -> !listener.threads.isEmpty());
        // the publication is kept, incomplete: this is what a crash or a broker outage leaves behind
        assertThat(publications()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM event_publication WHERE completion_date IS NULL", Integer.class))
                .isEqualTo(1);
        assertThat(listener.received).isEmpty();

        listener.failing.set(false);
        incomplete.resubmitIncompletePublications(publication -> true);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(listener.received).containsExactly(id));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(publications()).isZero());
    }
}
