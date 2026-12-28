package com.stablecoin.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.TestDatabase;
import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shape of ledger_entry and ledger_line, tested with plain SQL so the
 * database's own rules are what is checked, not the Java code.
 *
 * Each test runs in one transaction that is rolled back at the end, so the
 * commit-time rules (debits equal credits) never run here; those are tested
 * with real commits in {@link LedgerSafetyTest}.
 */
@SpringBootTest
@Import(TestDatabase.class)
@Transactional
class LedgerTablesTest {

    private static final String TX = "0x" + "ab".repeat(32);
    // Each test uses its own seq numbers, so tests never collide.
    private static final AtomicLong NEXT_SEQ = new AtomicLong(1_000_000);

    @Autowired
    JdbcClient jdbc;

    @Autowired
    AccountRepository accounts;

    private UUID insertEntry(long seq, String chain, String txHash, Integer logIndex, Long block) {
        return jdbc.sql("""
                INSERT INTO ledger_entry (seq, kind, chain, tx_hash, log_index, block_number)
                VALUES (:seq, 'deposit', :chain::chain, :tx, :log, :block)
                RETURNING id
                """)
                .param("seq", seq)
                .param("chain", chain)
                .param("tx", txHash)
                .param("log", logIndex)
                .param("block", block)
                .query(UUID.class)
                .single();
    }

    private UUID insertPlainEntry(long seq) {
        return insertEntry(seq, null, null, null, null);
    }

    private void insertLine(UUID entry, long entrySeq, int lineNo, UUID account, String side, String amount) {
        jdbc.sql("""
                INSERT INTO ledger_line (entry_id, entry_seq, line_no, account_id, side, amount)
                VALUES (:entry, :seq, :line, :account, :side::entry_side, :amount::numeric)
                """)
                .param("entry", entry)
                .param("seq", entrySeq)
                .param("line", lineNo)
                .param("account", account)
                .param("side", side)
                .param("amount", amount)
                .update();
    }

    // A normal deposit

    @Test
    void storesADepositWithItsTransferAndTwoLines() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID wallet = accounts.platformWallet(SettlementChain.SEPOLIA);
        UUID suspense = accounts.suspense();

        UUID entry = insertEntry(seq, "sepolia", TX, 0, 7_000_123L);
        insertLine(entry, seq, 1, wallet, "debit", "1500000");
        insertLine(entry, seq, 2, suspense, "credit", "1500000");

        assertThat(entry.version()).isEqualTo(7);
        BigInteger total = jdbc.sql("SELECT sum(amount) FROM ledger_line WHERE entry_id = :e")
                .param("e", entry)
                .query(BigInteger.class)
                .single();
        assertThat(total).isEqualTo(new BigInteger("3000000"));
    }

    @Test
    void amountsLargerThanALongAreStoredExactly() {
        long seq = NEXT_SEQ.incrementAndGet();
        String huge = "9".repeat(77); // the largest amount a uint256 column ever needs is 78 digits
        UUID entry = insertPlainEntry(seq);
        insertLine(entry, seq, 1, accounts.suspense(), "credit", huge);

        String stored = jdbc.sql("SELECT amount::text FROM ledger_line WHERE entry_id = :e")
                .param("e", entry)
                .query(String.class)
                .single();
        assertThat(stored).isEqualTo(huge);
    }

    // Amounts

    // One test per amount: after a failed statement PostgreSQL refuses the
    // rest of the transaction, so each bad amount needs its own.
    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "1.5", "0.000001", "1e78"})
    void refusesZeroNegativeFractionalAndOversizedAmounts(String bad) {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = insertPlainEntry(seq);
        assertThatThrownBy(() -> insertLine(entry, seq, 1, accounts.suspense(), "credit", bad))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_line_amount_whole_positive");
    }

    // Transfers

    @Test
    void refusesAHalfDescribedTransfer() {
        long seq = NEXT_SEQ.incrementAndGet();
        assertThatThrownBy(() -> insertEntry(seq, "sepolia", TX, null, 7_000_123L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_entry_transfer_complete");
    }

    @Test
    void refusesBookingTheSameTransferTwice() {
        String tx = "0x" + "cd".repeat(32);
        insertEntry(NEXT_SEQ.incrementAndGet(), "base_sepolia", tx, 3, 900L);

        long again = NEXT_SEQ.incrementAndGet();
        assertThatThrownBy(() -> insertEntry(again, "base_sepolia", tx, 3, 900L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_entry_transfer_once");
    }

    @Test
    void theSameTransactionCanHoldSeveralTransfers() {
        String tx = "0x" + "ef".repeat(32);
        insertEntry(NEXT_SEQ.incrementAndGet(), "sepolia", tx, 0, 1_000L);
        insertEntry(NEXT_SEQ.incrementAndGet(), "sepolia", tx, 1, 1_000L); // same tx, next log index
    }

    @Test
    void refusesABadlyFormattedTxHash() {
        long seq = NEXT_SEQ.incrementAndGet();
        String upperCase = "0x" + "AB".repeat(32); // the indexer sends lowercase
        assertThatThrownBy(() -> insertEntry(seq, "sepolia", upperCase, 0, 1L))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // Positions

    @Test
    void refusesTwoEntriesAtTheSamePosition() {
        long seq = NEXT_SEQ.incrementAndGet();
        insertPlainEntry(seq);
        assertThatThrownBy(() -> insertPlainEntry(seq)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void refusesALineThatClaimsTheWrongPosition() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = insertPlainEntry(seq);
        assertThatThrownBy(() -> insertLine(entry, seq + 1, 1, accounts.suspense(), "credit", "100"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void refusesALineForAnAccountThatDoesNotExist() {
        long seq = NEXT_SEQ.incrementAndGet();
        UUID entry = insertPlainEntry(seq);
        assertThatThrownBy(() -> insertLine(entry, seq, 1, UUID.randomUUID(), "credit", "100"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // Java and the database agree

    @Test
    void javaEnumsMatchTheDatabaseTypes() {
        assertThat(dbEnum("ledger_entry_kind")).containsExactlyElementsOf(javaValues(LedgerEntryKind.values()));
        assertThat(dbEnum("entry_side")).containsExactlyElementsOf(javaValues(EntrySide.values()));
        assertThat(dbEnum("account_kind")).containsExactlyElementsOf(javaValues(AccountKind.values()));
        assertThat(dbEnum("chain")).containsExactlyElementsOf(javaValues(SettlementChain.values()));
    }

    private List<String> dbEnum(String type) {
        return jdbc.sql("SELECT unnest(enum_range(NULL::" + type + "))::text").query(String.class).list();
    }

    private static List<String> javaValues(Enum<?>[] values) {
        return Arrays.stream(values).map(v -> v.name().toLowerCase(Locale.ROOT)).toList();
    }
}
