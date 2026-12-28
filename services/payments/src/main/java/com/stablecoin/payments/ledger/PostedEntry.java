package com.stablecoin.payments.ledger;

import java.util.UUID;

/** A ledger entry once posted: its id, and its position in the ledger. */
public record PostedEntry(UUID id, long seq) {}
