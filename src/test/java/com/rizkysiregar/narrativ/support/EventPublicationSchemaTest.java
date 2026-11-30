package com.rizkysiregar.narrativ.support;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V24 creates the table of the Spring Modulith event publication registry. The repository tests run with
 * {@code ddl-auto=validate}, so loading the registry's JPA mapping next to the migrated schema makes Hibernate check
 * that every column the registry maps exists with a compatible type.
 */
class EventPublicationSchemaTest extends PostgresRepositoryTest {

    /** The application's entities plus the registry's own, so {@code validate} checks both against the schema. */
    @TestConfiguration
    @EntityScan(basePackages = {"com.rizkysiregar.narrativ", "org.springframework.modulith.events.jpa"})
    static class WithTheRegistryEntities {
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theMigratedTableMatchesTheRegistryMapping() {
        Integer columns = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_name = 'event_publication'", Integer.class);

        assertThat(columns).isEqualTo(9);
    }
}
