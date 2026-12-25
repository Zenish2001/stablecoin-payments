package com.stablecoin.payments.ledger;

import com.stablecoin.payments.domain.SettlementChain;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Finds ledger accounts, and opens a customer's accounts the first time. */
@Repository
public class AccountRepository {

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Opens the customer's balance and held accounts, or returns them if they
     * already exist. Safe to call more than once, and safe if two requests
     * call it at the same time: the unique constraint lets only one insert in.
     */
    @Transactional
    public CustomerAccounts openCustomerAccounts(UUID customerId) {
        UUID balance = open(AccountKind.CUSTOMER_BALANCE, customerId);
        UUID held = open(AccountKind.PAYOUTS_HELD, customerId);
        return new CustomerAccounts(customerId, balance, held);
    }

    public UUID platformWallet(SettlementChain chain) {
        return jdbc.sql("SELECT id FROM account WHERE kind = 'platform_wallet' AND chain = :chain::chain")
                .param("chain", chain.name().toLowerCase(Locale.ROOT))
                .query(UUID.class)
                .single();
    }

    public UUID feeRevenue() {
        return platformAccount(AccountKind.FEE_REVENUE);
    }

    public UUID suspense() {
        return platformAccount(AccountKind.SUSPENSE);
    }

    private UUID platformAccount(AccountKind kind) {
        return jdbc.sql("SELECT id FROM account WHERE kind = :kind::account_kind AND customer_id IS NULL")
                .param("kind", kind.dbValue())
                .query(UUID.class)
                .single();
    }

    private UUID open(AccountKind kind, UUID customerId) {
        jdbc.sql("""
                INSERT INTO account (kind, customer_id) VALUES (:kind::account_kind, :customer)
                ON CONFLICT ON CONSTRAINT account_one_per_owner DO NOTHING
                """)
                .param("kind", kind.dbValue())
                .param("customer", customerId)
                .update();
        return jdbc.sql("SELECT id FROM account WHERE kind = :kind::account_kind AND customer_id = :customer")
                .param("kind", kind.dbValue())
                .param("customer", customerId)
                .query(UUID.class)
                .single();
    }
}
