package com.stablecoin.payments;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import com.stablecoin.payments.domain.SettlementChain;
import com.stablecoin.payments.risk.PayoutRiskRequest;
import com.stablecoin.payments.risk.RiskClient;
import com.stablecoin.payments.risk.RiskDecision;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.stub.StreamObserver;
import java.math.BigInteger;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import stablecoin.v1.Risk;
import stablecoin.v1.RiskServiceGrpc;

/** Starts the whole service against a real PostgreSQL 18, the same version as docker-compose. */
// No collector runs in tests, so spans are created but not exported.
@SpringBootTest(properties = "management.tracing.export.enabled=false")
@Testcontainers
class PaymentsApplicationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18");

    /** Stands in for Krishna's allow-all risk stub (#25) on a real port, over plain-text gRPC. */
    static Server allowAllRisk;

    @DynamicPropertySource
    static void riskTarget(DynamicPropertyRegistry registry) throws Exception {
        allowAllRisk = ServerBuilder.forPort(0)
                .addService(new RiskServiceGrpc.RiskServiceImplBase() {
                    @Override
                    public void checkPayout(
                            Risk.CheckPayoutRequest request, StreamObserver<Risk.CheckPayoutResponse> out) {
                        out.onNext(Risk.CheckPayoutResponse.newBuilder()
                                .setDecision(Risk.Decision.DECISION_ALLOW)
                                .setRulesVersion("stub")
                                .build());
                        out.onCompleted();
                    }
                })
                .build()
                .start();
        registry.add("spring.grpc.client.channel.risk.target", () -> "localhost:" + allowAllRisk.getPort());
    }

    @AfterAll
    static void stopRisk() {
        allowAllRisk.shutdownNow();
    }

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RiskClient risk;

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

    @Test
    void riskClientReachesTheRiskServiceFromConfig() {
        RiskDecision decision = risk.checkPayout(new PayoutRiskRequest(
                UUID.randomUUID(), UUID.randomUUID(), "alice", new BigInteger("1000000"),
                SettlementChain.SEPOLIA, "0x52908400098527886E0F7030069857D2E4169EE7"));
        assertThat(decision.outcome()).isEqualTo(RiskDecision.Outcome.ALLOW);
        assertThat(decision.rulesVersion()).isEqualTo("stub");
    }
}
