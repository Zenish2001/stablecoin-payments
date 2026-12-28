package com.stablecoin.payments.ledger;

import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * One line of a ledger entry: an account, a side and an amount.
 *
 * @param amount in the token's smallest unit (6 decimals), so 1.00 is 1000000
 */
public record LedgerLine(UUID accountId, EntrySide side, BigInteger amount) {

    public LedgerLine {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("a ledger line amount must be positive, was " + amount);
        }
    }
}
