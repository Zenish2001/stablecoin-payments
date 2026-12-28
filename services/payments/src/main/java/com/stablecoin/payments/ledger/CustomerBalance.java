package com.stablecoin.payments.ledger;

import java.math.BigInteger;
import java.util.UUID;

/**
 * What the platform owes one customer, in smallest units.
 *
 * @param available their Customer balance account: what they can spend
 * @param held their Payouts held account: set aside for payouts not yet settled
 */
public record CustomerBalance(UUID customerId, BigInteger available, BigInteger held) {

    public BigInteger total() {
        return available.add(held);
    }
}
