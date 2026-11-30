package com.rizkysiregar.narrativ.support;

/**
 * The auto-configurations of the Spring Modulith event publication registry. It stores events with JPA, so a test
 * context that excludes the data source and Hibernate (the security, OpenAPI and i18n tests) excludes the registry
 * too: add {@code + ModulithEventRegistry.EXCLUDES} to its {@code spring.autoconfigure.exclude} property.
 */
public final class ModulithEventRegistry {

    public static final String EXCLUDES =
            "org.springframework.modulith.events.config.EventPublicationAutoConfiguration,"
                    + "org.springframework.modulith.events.jpa.JpaEventPublicationAutoConfiguration,"
                    + "org.springframework.modulith.events.jpa.archiving.ArchivingAutoConfiguration";

    private ModulithEventRegistry() {
    }
}
