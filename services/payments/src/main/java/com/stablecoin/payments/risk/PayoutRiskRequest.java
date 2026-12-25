package com.stablecoin.payments.risk;

import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * What payments asks risk about a payout, before any balance is held.
 *
 * @param amountUnits amount in the token's smallest unit (6 decimals); never a float
 */
public record PayoutRiskRequest(
        UUID paymentId,
        UUID customerId,
        String requestedBy,
        BigInteger amountUnits,
        SettlementChain chain,
        String destinationAddress) {

    public PayoutRiskRequest {
        Objects.requireNonNull(paymentId, "paymentId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(requestedBy, "requestedBy");
        Objects.requireNonNull(amountUnits, "amountUnits");
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(destinationAddress, "destinationAddress");
        if (amountUnits.signum() <= 0) {
            throw new IllegalArgumentException("amountUnits must be positive");
        }
    }
}
