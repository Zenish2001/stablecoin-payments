package com.stablecoin.payments.ledger;

import java.util.Locale;

/** What a ledger entry records. Matches the {@code ledger_entry_kind} database type. */
public enum LedgerEntryKind {
    DEPOSIT,
    SUSPENSE_ASSIGNED,
    PAYOUT_HELD,
    PAYOUT_RELEASED,
    PAYOUT_SETTLED,
    AGENT_CHARGE,
    LAWFUL_FREEZE,
    LAWFUL_SEIZURE;

    String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
