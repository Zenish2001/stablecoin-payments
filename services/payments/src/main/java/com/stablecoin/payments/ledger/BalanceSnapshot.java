package com.stablecoin.payments.ledger;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

/**
 * Every balance in the ledger as of one position (interface 7, ledger.proto).
 *
 * @param customers every customer with a non-zero balance
 * @param totalLiabilities what the platform owes: every customer's available
 *     plus held, plus suspense. Nothing is counted twice.
 * @param feeRevenue the platform's own income; not owed to anyone
 */
public record BalanceSnapshot(
        long atSeq,
        List<CustomerBalance> customers,
        BigInteger suspense,
        BigInteger totalLiabilities,
        BigInteger feeRevenue,
        List<ChainBalance> platformWallets,
        Instant takenAt) {

    public BalanceSnapshot {
        customers = List.copyOf(customers);
        platformWallets = List.copyOf(platformWallets);
    }
}
