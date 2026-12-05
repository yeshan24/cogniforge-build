package com.cogniforge.support;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Stops any test run whose datasource is not a test database (name ending in "_test"),
 * so tests can never write to the development database by mistake.
 */
public class TestDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String url = context.getEnvironment().getProperty("spring.datasource.url", "");
        String path = url.contains("?") ? url.substring(0, url.indexOf('?')) : url;
        if (!path.endsWith("_test")) {
            throw new IllegalStateException(
                    "Tests must run against a database whose name ends in _test, not: " + path);
        }
    }
}
