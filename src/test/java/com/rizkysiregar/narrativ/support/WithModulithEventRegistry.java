package com.rizkysiregar.narrativ.support;

import org.springframework.boot.autoconfigure.ImportAutoConfiguration;

import java.lang.annotation.Documented;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.annotation.ElementType;

/**
 * Loads the Spring Modulith event publication registry into a test slice through Spring Boot's own auto-configuration
 * import mechanism (the list is in {@code META-INF/spring/<this class>.imports}), so ordering and the registry's own
 * entity registration behave as in the application.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@ImportAutoConfiguration
public @interface WithModulithEventRegistry {
}
