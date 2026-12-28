package com.stablecoin.payments.ledger;

import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigInteger;

/**
 * The ledger's platform wallet on one chain, and how far the ledger has
 * booked that chain, so proof of reserves reads the chain at the same point
 * (ledger.proto, ChainBalance).
 *
 * @param bookedThroughBlock block of the last transfer booked on this chain; 0 if none
 * @param bookedThroughLogIndex log index of that transfer within its block
 */
public record ChainBalance(
        SettlementChain chain, BigInteger balance, long bookedThroughBlock, int bookedThroughLogIndex) {}
