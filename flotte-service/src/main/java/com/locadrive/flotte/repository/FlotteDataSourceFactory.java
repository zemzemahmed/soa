package com.locadrive.flotte.repository;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Objects;

/**
 * Builds the PostgreSQL {@link HikariDataSource} and applies Flyway migrations when {@code DB_URL} is configured.
 */
public final class FlotteDataSourceFactory {

    public static final String DEFAULT_DB_USER = "flotte";
    public static final String DEFAULT_DB_PASSWORD = "flotte";

    private static final Logger log = LoggerFactory.getLogger(FlotteDataSourceFactory.class);

    private FlotteDataSourceFactory() {
    }

    public static String resolveDbUrl(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");
        String prop = System.getProperty("flotte.db.url");
        if (prop != null) {
            return prop.isBlank() ? null : prop.trim();
        }
        String envVal = env.get("DB_URL");
        return (envVal == null || envVal.isBlank()) ? null : envVal.trim();
    }

    public static String resolveDbUser(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");
        String prop = System.getProperty("flotte.db.user");
        if (prop != null && !prop.isBlank()) {
            return prop.trim();
        }
        String envVal = env.get("DB_USER");
        return (envVal == null || envVal.isBlank()) ? DEFAULT_DB_USER : envVal.trim();
    }

    public static String resolveDbPassword(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");
        String prop = System.getProperty("flotte.db.password");
        if (prop != null) {
            return prop;
        }
        String envVal = env.get("DB_PASSWORD");
        return envVal != null ? envVal : DEFAULT_DB_PASSWORD;
    }

    public static HikariDataSource createAndMigrate(String jdbcUrl, String username, String password) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalArgumentException("jdbcUrl must not be blank");
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl.trim());
        config.setUsername(username);
        config.setPassword(password);
        config.setPoolName("flotte-hikari-pool");
        config.setMaximumPoolSize(16);
        config.setMinimumIdle(2);
        config.setConnectionTimeout(5_000L);

        HikariDataSource dataSource = new HikariDataSource(config);
        try {
            var result = Flyway.configure()
                    .dataSource(dataSource)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            log.info("Migrations Flyway appliquees pour flotte-service (version courante : {}, migrations executees : {})",
                    result.targetSchemaVersion, result.migrationsExecuted);
            return dataSource;
        } catch (RuntimeException ex) {
            dataSource.close();
            throw ex;
        }
    }
}
