package pt.ua.tqs.ecodelivery.integration;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A real PostgreSQL 16 database for integration tests: the same image as docker-compose.yml, so
 * the tests catch what the in-memory H2 database hides (SQL dialect, enum columns, constraints).
 *
 * <p>{@code @ServiceConnection} points the datasource at the container, replacing the H2 URL of
 * src/test/resources/application.yml. Spring starts one container per test context and reuses it.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresContainerConfiguration {

    static final String IMAGE = "postgres:16-alpine";

    /** Hibernate must speak PostgreSQL, not the H2 dialect set for the other tests. */
    static final String DIALECT = "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(IMAGE);
    }
}
