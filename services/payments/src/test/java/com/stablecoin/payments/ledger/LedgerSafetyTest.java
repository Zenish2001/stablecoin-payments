package com.stablecoin.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.TestDatabase;
import com.stablecoin.payments.domain.SettlementChain;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The ledger's two safety rules, enforced by PostgreSQL: every entry
 * balances, and nothing is ever changed. These tests really commit, because
 * the balance check runs at commit time.
 */
@SpringBootTest
@Import(TestDatabase.class)
class LedgerSafetyTest {

    // Far from LedgerTablesTest's numbers, so the two classes never collide.
    private static final AtomicLong NEXT_SEQ = new AtomicLong(2_000_000);

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    AccountRepository accounts;

    private UUID wallet;
    private UUID held;
    private UUID fees;
    private UUID suspense;

    @org.junit.jupiter.api.BeforeEach
    void accounts() {
        wallet = accounts.platformWallet(SettlementChain.SEPOLIA);
        fees = accounts.feeRevenue();
        suspense = accounts.suspense();
        UUID customer = jdbc.sql("INSERT INTO customer (name) VALUES ('Safety test') RETURNING id")
                .query(UUID.class)
                .single();
        held = accounts.openCustomerAccounts(customer).payoutsHeld();
    }

    /** One line: account, side ("debit" or "credit") and amount in smallest units. */
    private record Line(UUID account, String side, String amount) {}

    /** Inserts an entry and its lines in the current transaction; returns the entry id. */
    private UUID post(long seq, Line... lines) {
        UUID entry = jdbc.sql("INSERT INTO ledger_entry (seq, kind) VALUES (:seq, 'deposit') RETURNING id")
                .param("seq", seq)
                .query(UUID.class)
                .single();
        for (int i = 0; i < lines.length; i++) {
            addLine(entry, seq, i + 1, lines[i]);
        }
        return entry;
    }

    private void addLine(UUID entry, long seq, int lineNo, Line line) {
        jdbc.sql("""
                INSERT INTO ledger_line (entry_id, entry_seq, line_no, account_id, side, amount)
                VALUES (:entry, :seq, :no, :account, :side::entry_side, :amount::numeric)
                """)
                .param("entry", entry)
                .param("seq", seq)
                .param("no", lineNo)
                .param("account", line.account())
                .param("side", line.side())
                .param("amount", line.amount())
                .update();
    }

    /** Posts in its own transaction and commits. */
    private UUID commit(long seq, Line... lines) {
        return tx.execute(status -> post(seq, lines));
    }

    private boolean entryExists(long seq) {
        return jdbc.sql("SELECT count(*) FROM ledger_entry WHERE seq = :seq")
                .param("seq", seq)
                .query(Integer.class)
                .single() == 1;
    }

    // Rule 1: every entry balances

    @Test
    void aBalancedEntryCommits() {
        long seq = NEXT_SEQ.incrementAndGet();
        commit(seq, new Line(wallet, "debit", "1500000"), new Line(suspense, "credit", "1500000"));
        assertThat(entryExists(seq)).isTrue();
    }

    @Test
    void aBalancedEntryWithThreeLinesCommits() {
        // Payout of 10.00 with a 0.50 fee settles: held down 10.50, wallet
        // down 10.00, fee revenue up 0.50.
        long seq = NEXT_SEQ.incrementAndGet();
        commit(seq,
                new Line(held, "debit", "10500000"),
                new Line(wallet, "credit", "10000000"),
                new Line(fees, "credit", "500000"));
        assertThat(entryExists(seq)).isTrue();
    }

    @Test
    void anUnbalancedEntryIsRefusedAtCommitAndLeavesNothingBehind() {
        long seq = NEXT_SEQ.incrementAndGet();
        assertThatThrownBy(() -> commit(seq,
                        new Line(wallet, "debit", "1500000"), new Line(suspense, "credit", "1499999")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("does not balance")
                .hasMessageContaining("1500000")
                .hasMessageContaining("1499999");
        assertThat(entryExists(seq)).isFalse();
    }

    @Test
    void anEntryWithNoLinesIsRefused() {
        long seq = NEXT_SEQ.incrementAndGet();
        assertThatThrownBy(() -> commit(seq))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("has 0 line(s)");
        assertThat(entryExists(seq)).isFalse();
    }

    @Test
    void anEntryWithOneLineIsRefused() {
        long seq = NEXT_SEQ.incrementAndGet();
        assertThatThrownBy(() -> commit(seq, new Line(wallet, "debit", "1500000")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("has 1 line(s)");
    }

    @Test
    void anEntryMayBeUnbalancedWhileItIsBeingWritten() {
        // Line by line, the entry is unbalanced after the first line; only
        // the state at commit counts.
        long seq = NEXT_SEQ.incrementAndGet();
        tx.executeWithoutResult(status -> {
            UUID entry = post(seq, new Line(wallet, "debit", "700"));
            addLine(entry, seq, 2, new Line(suspense, "credit", "300"));
            addLine(entry, seq, 3, new Line(fees, "credit", "400"));
        });
        assertThat(entryExists(seq)).isTrue();
    }

    @Test
    void linesCannotBeAddedToAnEntryAfterItIsPosted() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = commit(seq, new Line(wallet, "debit", "100"), new Line(suspense, "credit", "100"));

        // Even a balanced pair would rewrite history, so it is refused.
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                    addLine(entry, seq, 3, new Line(wallet, "debit", "5"));
                    addLine(entry, seq, 4, new Line(fees, "credit", "5"));
                }))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("already posted");
    }

    // Rule 2: append-only

    @Test
    void aLineCannotBeEdited() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = commit(seq, new Line(wallet, "debit", "100"), new Line(suspense, "credit", "100"));

        assertThatThrownBy(() -> jdbc.sql("UPDATE ledger_line SET amount = 1 WHERE entry_id = :e")
                        .param("e", entry)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void aLineCannotBeDeleted() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = commit(seq, new Line(wallet, "debit", "100"), new Line(suspense, "credit", "100"));

        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ledger_line WHERE entry_id = :e")
                        .param("e", entry)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void anEntryCannotBeEditedOrDeleted() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = commit(seq, new Line(wallet, "debit", "100"), new Line(suspense, "credit", "100"));

        assertThatThrownBy(() -> jdbc.sql("UPDATE ledger_entry SET kind = 'agent_charge' WHERE id = :e")
                        .param("e", entry)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ledger_entry WHERE id = :e")
                        .param("e", entry)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("append-only");
    }

    @Test
    void theLedgerCannotBeTruncated() {
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE ledger_line").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE ledger_entry CASCADE").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("append-only");
    }
}
