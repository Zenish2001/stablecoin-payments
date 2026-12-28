package com.stablecoin.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.TestDatabase;
import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Posting through {@link Ledger} against a real PostgreSQL, with real commits. */
@SpringBootTest
@Import(TestDatabase.class)
class LedgerTest {

    private static final BigInteger ONE_FIFTY = new BigInteger("1500000");

    @Autowired
    Ledger ledger;

    @Autowired
    AccountRepository accounts;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate tx;

    private UUID wallet;
    private UUID suspense;

    @BeforeEach
    void setUp() {
        wallet = accounts.platformWallet(SettlementChain.SEPOLIA);
        suspense = accounts.suspense();
    }

    private LedgerPosting deposit(BigInteger amount) {
        return LedgerPosting.of(LedgerEntryKind.DEPOSIT).debit(wallet, amount).credit(suspense, amount).build();
    }

    private long head() {
        return jdbc.sql("SELECT last_seq FROM ledger_head").query(Long.class).single();
    }

    private static String randomTxHash() {
        return "0x" + (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    // Posting

    @Test
    void postsAnEntryAndItsLinesExactlyAsGiven() {
        UUID payment = UUID.randomUUID();
        PostedEntry posted = ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .payment(payment)
                .debit(wallet, ONE_FIFTY)
                .credit(suspense, ONE_FIFTY)
                .build());

        assertThat(posted.id().version()).isEqualTo(7);
        Map<String, Object> entry = jdbc.sql("SELECT seq, kind::text AS kind, payment_id FROM ledger_entry WHERE id = :id")
                .param("id", posted.id())
                .query()
                .singleRow();
        assertThat(entry).containsEntry("seq", posted.seq()).containsEntry("kind", "deposit").containsEntry("payment_id", payment);

        List<String> lines = jdbc.sql("""
                SELECT line_no || ' ' || side || ' ' || amount FROM ledger_line
                WHERE entry_id = :id ORDER BY line_no
                """)
                .param("id", posted.id())
                .query(String.class)
                .list();
        assertThat(lines).containsExactly("1 debit 1500000", "2 credit 1500000");
    }

    @Test
    void storesTheTransferAnEntryBooks() {
        String txHash = randomTxHash();
        PostedEntry posted = ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .transfer(new ChainTransferRef(SettlementChain.SEPOLIA, txHash, 2, 7_000_123L))
                .debit(wallet, ONE_FIFTY)
                .credit(suspense, ONE_FIFTY)
                .build());

        Map<String, Object> row = jdbc.sql("SELECT chain::text AS chain, tx_hash, log_index, block_number FROM ledger_entry WHERE id = :id")
                .param("id", posted.id())
                .query()
                .singleRow();
        assertThat(row)
                .containsEntry("chain", "sepolia")
                .containsEntry("tx_hash", txHash)
                .containsEntry("log_index", 2)
                .containsEntry("block_number", 7_000_123L);
    }

    @Test
    void storesAmountsFarBeyondALongExactly() {
        BigInteger huge = new BigInteger("9".repeat(70));
        PostedEntry posted = ledger.post(deposit(huge));
        String stored = jdbc.sql("SELECT amount::text FROM ledger_line WHERE entry_id = :id AND line_no = 1")
                .param("id", posted.id())
                .query(String.class)
                .single();
        assertThat(stored).isEqualTo(huge.toString());
    }

    // Positions: consecutive, no gaps, no repeats

    @Test
    void eachPostingTakesTheNextPosition() {
        PostedEntry first = ledger.post(deposit(ONE_FIFTY));
        PostedEntry second = ledger.post(deposit(ONE_FIFTY));

        assertThat(second.seq()).isEqualTo(first.seq() + 1);
        assertThat(head()).isGreaterThanOrEqualTo(second.seq());
    }

    @Test
    void twentyPostingsAtOnceGetTwentyConsecutivePositions() throws Exception {
        int n = 20;
        long before = head();
        CountDownLatch start = new CountDownLatch(1); // release all threads at the same moment
        List<Callable<PostedEntry>> calls = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            calls.add(() -> {
                start.await();
                return ledger.post(deposit(ONE_FIFTY));
            });
        }

        List<Long> seqs = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(n)) {
            List<Future<PostedEntry>> futures = new ArrayList<>();
            for (Callable<PostedEntry> call : calls) {
                futures.add(pool.submit(call));
            }
            start.countDown();
            for (Future<PostedEntry> f : futures) {
                seqs.add(f.get().seq());
            }
        }

        // No other test runs at the same time, so these are exactly the next 20.
        List<Long> expected = new ArrayList<>();
        for (long s = before + 1; s <= before + n; s++) {
            expected.add(s);
        }
        assertThat(seqs).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(head()).isEqualTo(before + n);
    }

    @Test
    void aRolledBackPostingLeavesNoGap() {
        long before = head();

        // The caller's transaction fails after posting, e.g. the outbox insert
        // failed: the entry and its position both disappear.
        tx.executeWithoutResult(status -> {
            ledger.post(deposit(ONE_FIFTY));
            status.setRollbackOnly();
        });
        assertThat(head()).isEqualTo(before);

        assertThat(ledger.post(deposit(ONE_FIFTY)).seq()).isEqualTo(before + 1);
    }

    @Test
    void postingJoinsTheCallersTransaction() {
        UUID payment = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                    .payment(payment).debit(wallet, ONE_FIFTY).credit(suspense, ONE_FIFTY).build());
            status.setRollbackOnly();
        });
        int stored = jdbc.sql("SELECT count(*) FROM ledger_entry WHERE payment_id = :p")
                .param("p", payment)
                .query(Integer.class)
                .single();
        assertThat(stored).isZero();
    }

    @Test
    void bookingTheSameTransferTwiceFailsAndUsesNoPosition() {
        ChainTransferRef transfer = new ChainTransferRef(SettlementChain.SEPOLIA, randomTxHash(), 0, 42L);
        LedgerPosting posting = LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .transfer(transfer).debit(wallet, ONE_FIFTY).credit(suspense, ONE_FIFTY).build();
        ledger.post(posting);
        long before = head();

        assertThatThrownBy(() -> ledger.post(posting))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ledger_entry_transfer_once");
        assertThat(head()).isEqualTo(before);
    }

    // The head itself

    @Test
    void theHeadCannotBeMovedBackOrSkipped() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE ledger_head SET last_seq = 0").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("forward by one");
        assertThatThrownBy(() -> jdbc.sql("UPDATE ledger_head SET last_seq = last_seq + 5").update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM ledger_head").update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
