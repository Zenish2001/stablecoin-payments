package com.stablecoin.payments.ledger;

import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads balances. They are always summed from ledger lines (account_balance_at), never stored. */
@Service
public class Balances {

    private final JdbcClient jdbc;

    public Balances(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One customer's balance now. A customer with no accounts yet has zero. */
    @Transactional(readOnly = true)
    public CustomerBalance customer(UUID customerId) {
        Map<String, BigInteger> byKind = new HashMap<>();
        jdbc.sql("SELECT kind::text, balance FROM account_balance_at(NULL) WHERE customer_id = :c")
                .param("c", customerId)
                .query((rs, n) -> byKind.put(rs.getString(1), whole(rs.getBigDecimal(2))))
                .list();
        return new CustomerBalance(
                customerId,
                byKind.getOrDefault("customer_balance", BigInteger.ZERO),
                byKind.getOrDefault("payouts_held", BigInteger.ZERO));
    }

    /**
     * Every balance as of entry {@code atSeq}, or the latest entry if
     * {@code atSeq} is 0. Repeatable read, so the head position and every
     * line come from the same moment even while postings continue.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BalanceSnapshot snapshot(long atSeq) {
        long head = jdbc.sql("SELECT last_seq FROM ledger_head").query(Long.class).single();
        if (atSeq < 0 || atSeq > head) {
            throw new IllegalArgumentException("atSeq must be between 0 and the ledger head " + head + ", was " + atSeq);
        }
        long seq = atSeq == 0 ? head : atSeq;

        Map<UUID, BigInteger[]> customers = new HashMap<>(); // customer -> {available, held}
        Map<String, BigInteger> walletByChain = new HashMap<>();
        BigInteger[] platform = {BigInteger.ZERO, BigInteger.ZERO}; // {suspense, fee revenue}

        jdbc.sql("SELECT kind::text, customer_id, chain::text, balance FROM account_balance_at(:seq)")
                .param("seq", seq)
                .query((rs, n) -> {
                    BigInteger balance = whole(rs.getBigDecimal(4));
                    switch (rs.getString(1)) {
                        case "customer_balance" -> customerRow(customers, rs.getObject(2, UUID.class))[0] = balance;
                        case "payouts_held" -> customerRow(customers, rs.getObject(2, UUID.class))[1] = balance;
                        case "platform_wallet" -> walletByChain.put(rs.getString(3), balance);
                        case "suspense" -> platform[0] = balance;
                        case "fee_revenue" -> platform[1] = balance;
                        default -> throw new IllegalStateException("unknown account kind " + rs.getString(1));
                    }
                    return null;
                })
                .list();

        List<CustomerBalance> owed = new ArrayList<>();
        BigInteger totalLiabilities = platform[0];
        for (Map.Entry<UUID, BigInteger[]> c : customers.entrySet()) {
            CustomerBalance b = new CustomerBalance(c.getKey(), c.getValue()[0], c.getValue()[1]);
            totalLiabilities = totalLiabilities.add(b.total());
            if (b.available().signum() != 0 || b.held().signum() != 0) {
                owed.add(b);
            }
        }

        return new BalanceSnapshot(
                seq, owed, platform[0], totalLiabilities, platform[1], wallets(walletByChain, seq), Instant.now());
    }

    private List<ChainBalance> wallets(Map<String, BigInteger> walletByChain, long seq) {
        // The last transfer booked on each chain up to this position. Payments
        // books each chain's transfers in block order (design doc 3.4), so
        // the highest (block, log index) is the last one booked.
        Map<String, long[]> booked = new HashMap<>();
        jdbc.sql("""
                SELECT DISTINCT ON (chain) chain::text, block_number, log_index
                  FROM ledger_entry
                 WHERE chain IS NOT NULL AND seq <= :seq
                 ORDER BY chain, block_number DESC, log_index DESC
                """)
                .param("seq", seq)
                .query((rs, n) -> booked.put(rs.getString(1), new long[] {rs.getLong(2), rs.getLong(3)}))
                .list();

        List<ChainBalance> wallets = new ArrayList<>();
        for (SettlementChain chain : SettlementChain.values()) {
            String key = chain.name().toLowerCase(Locale.ROOT);
            long[] last = booked.getOrDefault(key, new long[] {0, 0});
            wallets.add(new ChainBalance(
                    chain, walletByChain.getOrDefault(key, BigInteger.ZERO), last[0], (int) last[1]));
        }
        return wallets;
    }

    private static BigInteger[] customerRow(Map<UUID, BigInteger[]> customers, UUID customerId) {
        return customers.computeIfAbsent(customerId, id -> new BigInteger[] {BigInteger.ZERO, BigInteger.ZERO});
    }

    /** Amounts are whole numbers (a database check guarantees it), so this never loses anything. */
    private static BigInteger whole(BigDecimal amount) {
        return amount.toBigIntegerExact();
    }
}
