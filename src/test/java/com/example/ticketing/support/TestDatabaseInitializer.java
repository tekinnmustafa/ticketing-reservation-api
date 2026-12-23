package com.example.ticketing.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Tests use H2 unless they are started with {@code -Dtest.database=postgres}. Then a real PostgreSQL server is started
 * (without Docker), and every application context gets its own empty database on it.
 */
public class TestDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final String USER = "postgres";

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        if ("postgres".equals(System.getProperty("test.database"))) {
            String database = "test_" + UUID.randomUUID().toString().replace("-", "");
            createDatabase(database);
            String lockTimeout = context.getEnvironment().getProperty("test.lock-timeout-ms", "10000");
            TestPropertyValues.of(
                            "spring.datasource.url=" + Server.INSTANCE.getJdbcUrl(USER, database),
                            "spring.datasource.username=" + USER,
                            "spring.datasource.hikari.connection-init-sql=set lock_timeout = " + lockTimeout)
                    .applyTo(context);
        }
    }

    private static void createDatabase(String name) {
        try (Connection connection = Server.INSTANCE.getPostgresDatabase().getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not create the test database", exception);
        }
    }

    /** Started on first use and shared by all tests; it stops together with the JVM. */
    private static final class Server {

        private static final EmbeddedPostgres INSTANCE = start();

        private static EmbeddedPostgres start() {
            try {
                return EmbeddedPostgres.start();
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }
    }
}
