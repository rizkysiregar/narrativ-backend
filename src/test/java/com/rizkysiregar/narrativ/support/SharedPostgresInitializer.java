package com.rizkysiregar.narrativ.support;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Points the datasource of a test context at the shared PostgreSQL container (see {@link SharedPostgres}). */
public class SharedPostgresInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        SharedPostgres.register((name, supplier) ->
                TestPropertyValues.of(name + "=" + supplier.get()).applyTo(context));
    }
}
