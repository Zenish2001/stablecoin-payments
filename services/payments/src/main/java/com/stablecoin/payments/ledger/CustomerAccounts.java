package com.stablecoin.payments.ledger;

import java.util.UUID;

/** The two accounts every customer has. */
public record CustomerAccounts(UUID customerId, UUID balance, UUID payoutsHeld) {}
