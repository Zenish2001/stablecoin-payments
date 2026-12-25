package com.stablecoin.payments.risk;

import com.stablecoin.payments.domain.SettlementChain;
import io.grpc.StatusRuntimeException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import stablecoin.v1.Money;
import stablecoin.v1.Risk;
import stablecoin.v1.RiskServiceGrpc;

/**
 * Calls RiskService.CheckPayout (interface 2, Track C). Every call has a
 * deadline, and any failure becomes {@link RiskUnavailableException}: an
 * error never turns into an allow.
 */
public class RiskClient {

    private final RiskServiceGrpc.RiskServiceBlockingStub stub;
    private final Duration deadline;

    public RiskClient(RiskServiceGrpc.RiskServiceBlockingStub stub, Duration deadline) {
        this.stub = stub;
        this.deadline = deadline;
    }

    public RiskDecision checkPayout(PayoutRiskRequest request) {
        Risk.CheckPayoutResponse response;
        try {
            response = stub.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS)
                    .checkPayout(toProto(request));
        } catch (StatusRuntimeException e) {
            throw new RiskUnavailableException(
                    "risk CheckPayout failed for payment " + request.paymentId() + ": " + e.getStatus(), e);
        }
        return fromProto(response, request);
    }

    static Risk.CheckPayoutRequest toProto(PayoutRiskRequest request) {
        return Risk.CheckPayoutRequest.newBuilder()
                .setPaymentId(request.paymentId().toString())
                .setCustomerId(request.customerId().toString())
                .setRequestedBy(request.requestedBy())
                .setAmount(Money.Amount.newBuilder().setUnits(request.amountUnits().toString()))
                .setChain(toProto(request.chain()))
                .setDestinationAddress(request.destinationAddress())
                .build();
    }

    static Money.Chain toProto(SettlementChain chain) {
        return switch (chain) {
            case SEPOLIA -> Money.Chain.CHAIN_SEPOLIA;
            case BASE_SEPOLIA -> Money.Chain.CHAIN_BASE_SEPOLIA;
            case ANVIL -> Money.Chain.CHAIN_ANVIL;
        };
    }

    static RiskDecision fromProto(Risk.CheckPayoutResponse response, PayoutRiskRequest request) {
        RiskDecision.Outcome outcome = switch (response.getDecision()) {
            case DECISION_ALLOW -> RiskDecision.Outcome.ALLOW;
            case DECISION_DENY -> RiskDecision.Outcome.DENY;
            case DECISION_REVIEW -> RiskDecision.Outcome.REVIEW;
            case DECISION_UNSPECIFIED, UNRECOGNIZED -> throw new RiskUnavailableException(
                    "risk returned no decision for payment " + request.paymentId(), null);
        };
        if (response.getScore() > 1000) {
            throw new RiskUnavailableException(
                    "risk score " + response.getScore() + " is out of range for payment " + request.paymentId(), null);
        }
        return new RiskDecision(
                outcome,
                response.getScore(),
                response.getReasonsList(),
                response.getRulesVersion(),
                response.getModelVersion());
    }
}
