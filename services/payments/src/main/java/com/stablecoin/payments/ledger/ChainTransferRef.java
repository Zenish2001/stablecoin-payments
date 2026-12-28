package com.stablecoin.payments.ledger;

import com.stablecoin.payments.domain.SettlementChain;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The on-chain transfer a ledger entry books. (chain, txHash, logIndex)
 * identifies it exactly, because one transaction can hold several transfers.
 */
public record ChainTransferRef(SettlementChain chain, String txHash, int logIndex, long blockNumber) {

    // Lowercase, as the indexer sends it, so the same transfer is never
    // stored in two spellings.
    private static final Pattern TX_HASH = Pattern.compile("0x[0-9a-f]{64}");

    public ChainTransferRef {
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(txHash, "txHash");
        if (!TX_HASH.matcher(txHash).matches()) {
            throw new IllegalArgumentException("txHash must be 0x and 64 lowercase hex characters, was " + txHash);
        }
        if (logIndex < 0 || blockNumber < 0) {
            throw new IllegalArgumentException("logIndex and blockNumber cannot be negative");
        }
    }
}
