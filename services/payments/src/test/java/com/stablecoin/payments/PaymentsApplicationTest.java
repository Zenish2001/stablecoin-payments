package com.stablecoin.payments;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Starts the whole service against a real PostgreSQL 18, the same version as docker-compose. */
// No collector runs in tests, so spans are created but not exported.
@SpringBootTest(properties = "management.tracing.export.enabled=false")
@Testcontainers
class PaymentsApplicationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    HealthEndpoint health;

    @Autowired
    Tracer tracer;

    @Test
    void startsHealthyWithTheDatabaseUp() {
        assertThat(health.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void flywayAppliedTheMigrations() {
        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(1);
    }

    @Test
    void primaryKeysAreUuidVersion7() {
        UUID id = jdbc.queryForObject(
                "INSERT INTO customer (name) VALUES ('Alice') RETURNING id", UUID.class);
        assertThat(id.version()).isEqualTo(7);
    }

    @Test
    void tracingIsOnWithW3cTraceIds() {
        Span span = tracer.nextSpan().name("test").start();
        try {
            assertThat(span.context().traceId()).matches("[0-9a-f]{32}");
        } finally {
            span.end();
        }
    }
}
