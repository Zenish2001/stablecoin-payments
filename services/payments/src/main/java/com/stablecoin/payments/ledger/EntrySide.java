package com.stablecoin.payments.ledger;

import java.util.Locale;

/** Which side of an account a ledger line goes on. Matches the {@code entry_side} database type. */
public enum EntrySide {
    DEBIT,
    CREDIT;

    String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
