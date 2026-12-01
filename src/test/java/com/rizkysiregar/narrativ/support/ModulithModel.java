package com.rizkysiregar.narrativ.support;

import com.rizkysiregar.narrativ.NarrativApplication;
import org.springframework.modulith.core.ApplicationModules;

/**
 * The Spring Modulith model of the application, loaded without the application's configuration. Modulith reads the
 * Spring configuration while it builds the model, and {@code application.yml} needs the environment of a deployment
 * ({@code spring.profiles.active: ${SPRING_PROFILES_ACTIVE}} stays a literal placeholder in a CI container and fails
 * to bind). Pointing {@code spring.config.name} at a file that does not exist keeps the model independent of it, which
 * is what the other tests of this project do as well. The property is restored afterwards.
 */
public final class ModulithModel {

    private static final String CONFIG_NAME = "spring.config.name";

    private ModulithModel() {
    }

    public static ApplicationModules load() {
        String previous = System.getProperty(CONFIG_NAME);
        System.setProperty(CONFIG_NAME, "modulith-model");
        try {
            return ApplicationModules.of(NarrativApplication.class);
        } finally {
            if (previous == null) {
                System.clearProperty(CONFIG_NAME);
            } else {
                System.setProperty(CONFIG_NAME, previous);
            }
        }
    }
}
