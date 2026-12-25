package com.stablecoin.payments.risk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.domain.SettlementChain;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.math.BigInteger;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import stablecoin.v1.Money;
import stablecoin.v1.Risk;
import stablecoin.v1.RiskServiceGrpc;

/** RiskClient against an in-memory risk server that answers however each test wants. */
class RiskClientTest {

    private static final PayoutRiskRequest PAYOUT = new PayoutRiskRequest(
            UUID.fromString("0193f1a2-0000-7000-8000-000000000001"),
            UUID.fromString("0193f1a2-0000-7000-8000-000000000002"),
            "alice",
            new BigInteger("1500000"), // 1.50
            SettlementChain.SEPOLIA,
            "0x52908400098527886E0F7030069857D2E4169EE7");

    private final AtomicReference<Risk.CheckPayoutRequest> received = new AtomicReference<>();
    private Server server;
    private ManagedChannel channel;

    @AfterEach
    void stop() {
        if (channel != null) channel.shutdownNow();
        if (server != null) server.shutdownNow();
    }

    /** Starts a fake risk service; answer returns a response, or throws a gRPC status. */
    private RiskClient clientFor(Function<Risk.CheckPayoutRequest, Risk.CheckPayoutResponse> answer, Duration deadline)
            throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name)
                .directExecutor()
                .addService(new RiskServiceGrpc.RiskServiceImplBase() {
                    @Override
                    public void checkPayout(
                            Risk.CheckPayoutRequest request, StreamObserver<Risk.CheckPayoutResponse> out) {
                        received.set(request);
                        try {
                            out.onNext(answer.apply(request));
                            out.onCompleted();
                        } catch (io.grpc.StatusRuntimeException e) {
                            out.onError(e);
                        }
                    }
                })
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(name).build();
        return new RiskClient(RiskServiceGrpc.newBlockingStub(channel), deadline);
    }

    private static Risk.CheckPayoutResponse answer(Risk.Decision decision, int score, String... reasons) {
        return Risk.CheckPayoutResponse.newBuilder()
                .setDecision(decision)
                .setScore(score)
                .addAllReasons(java.util.List.of(reasons))
                .setRulesVersion("rules-1")
                .build();
    }

    @Test
    void allowAllStubAllowsAndGetsEveryField() throws Exception {
        RiskClient client = clientFor(r -> answer(Risk.Decision.DECISION_ALLOW, 0), Duration.ofSeconds(2));

        RiskDecision decision = client.checkPayout(PAYOUT);

        assertThat(decision.outcome()).isEqualTo(RiskDecision.Outcome.ALLOW);
        assertThat(decision.rulesVersion()).isEqualTo("rules-1");
        assertThat(decision.modelVersion()).isEmpty();
        Risk.CheckPayoutRequest sent = received.get();
        assertThat(sent.getPaymentId()).isEqualTo(PAYOUT.paymentId().toString());
        assertThat(sent.getCustomerId()).isEqualTo(PAYOUT.customerId().toString());
        assertThat(sent.getRequestedBy()).isEqualTo("alice");
        assertThat(sent.getAmount().getUnits()).isEqualTo("1500000");
        assertThat(sent.getChain()).isEqualTo(Money.Chain.CHAIN_SEPOLIA);
        assertThat(sent.getDestinationAddress()).isEqualTo(PAYOUT.destinationAddress());
    }

    @Test
    void denyAndReviewKeepScoreAndReasons() throws Exception {
        RiskClient deny = clientFor(
                r -> answer(Risk.Decision.DECISION_DENY, 990, "sanctions_match"), Duration.ofSeconds(2));
        RiskDecision denied = deny.checkPayout(PAYOUT);
        assertThat(denied.outcome()).isEqualTo(RiskDecision.Outcome.DENY);
        assertThat(denied.score()).isEqualTo(990);
        assertThat(denied.reasons()).containsExactly("sanctions_match");
        stop();

        RiskClient review = clientFor(
                r -> answer(Risk.Decision.DECISION_REVIEW, 700, "over_daily_limit"), Duration.ofSeconds(2));
        assertThat(review.checkPayout(PAYOUT).outcome()).isEqualTo(RiskDecision.Outcome.REVIEW);
    }

    @Test
    void largeAmountsSurviveExactly() throws Exception {
        RiskClient client = clientFor(r -> answer(Risk.Decision.DECISION_ALLOW, 0), Duration.ofSeconds(2));
        BigInteger huge = new BigInteger("123456789012345678901234567890"); // more than a long holds
        client.checkPayout(new PayoutRiskRequest(
                PAYOUT.paymentId(), PAYOUT.customerId(), "alice", huge, SettlementChain.ANVIL, PAYOUT.destinationAddress()));
        assertThat(received.get().getAmount().getUnits()).isEqualTo(huge.toString());
        assertThat(received.get().getChain()).isEqualTo(Money.Chain.CHAIN_ANVIL);
    }

    @Test
    void failsClosedWhenRiskIsDown() throws Exception {
        RiskClient client = clientFor(
                r -> { throw Status.UNAVAILABLE.withDescription("risk restarting").asRuntimeException(); },
                Duration.ofSeconds(2));
        assertThatThrownBy(() -> client.checkPayout(PAYOUT))
                .isInstanceOf(RiskUnavailableException.class)
                .hasMessageContaining("UNAVAILABLE");
    }

    @Test
    void failsClosedWhenRiskIsTooSlow() throws Exception {
        RiskClient client = clientFor(r -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return answer(Risk.Decision.DECISION_ALLOW, 0);
        }, Duration.ofMillis(100));
        assertThatThrownBy(() -> client.checkPayout(PAYOUT))
                .isInstanceOf(RiskUnavailableException.class)
                .hasMessageContaining("DEADLINE_EXCEEDED");
    }

    @Test
    void failsClosedWhenRiskGivesNoDecision() throws Exception {
        RiskClient client = clientFor(r -> Risk.CheckPayoutResponse.getDefaultInstance(), Duration.ofSeconds(2));
        assertThatThrownBy(() -> client.checkPayout(PAYOUT))
                .isInstanceOf(RiskUnavailableException.class)
                .hasMessageContaining("no decision");
    }

    @Test
    void failsClosedOnAnOutOfRangeScore() throws Exception {
        RiskClient client = clientFor(r -> answer(Risk.Decision.DECISION_ALLOW, 5000), Duration.ofSeconds(2));
        assertThatThrownBy(() -> client.checkPayout(PAYOUT)).isInstanceOf(RiskUnavailableException.class);
    }

    @Test
    void rejectsNonPositiveAmountsBeforeCallingRisk() {
        assertThatThrownBy(() -> new PayoutRiskRequest(
                        PAYOUT.paymentId(), PAYOUT.customerId(), "alice", BigInteger.ZERO,
                        SettlementChain.SEPOLIA, PAYOUT.destinationAddress()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
