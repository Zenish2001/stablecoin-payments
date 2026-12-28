package com.stablecoin.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.TestDatabase;
import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigInteger;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Balances summed from real postings. Other test classes share this
 * database, so platform-wide totals are checked through the accounting
 * equation, and exact amounts only for this test's own customer.
 */
@SpringBootTest
@Import(TestDatabase.class)
class BalancesTest {

    // Amounts in smallest units: 1.00 = 1_000_000.
    private static final BigInteger DEPOSIT = units("100.00");
    private static final BigInteger PAYOUT = units("30.00");
    private static final BigInteger FEE = units("0.50");

    @Autowired
    Ledger ledger;

    @Autowired
    Balances balances;

    @Autowired
    AccountRepository accounts;

    @Autowired
    JdbcClient jdbc;

    private UUID customer;
    private CustomerAccounts mine;
    private UUID wallet;
    private UUID fees;
    private UUID suspense;

    @BeforeEach
    void setUp() {
        customer = jdbc.sql("INSERT INTO customer (name) VALUES ('Balance test') RETURNING id")
                .query(UUID.class)
                .single();
        mine = accounts.openCustomerAccounts(customer);
        wallet = accounts.platformWallet(SettlementChain.SEPOLIA);
        fees = accounts.feeRevenue();
        suspense = accounts.suspense();
    }

    /** "12.34" -> 12340000 smallest units. */
    private static BigInteger units(String amount) {
        return new java.math.BigDecimal(amount).movePointRight(6).toBigIntegerExact();
    }

    private static String txHash() {
        return "0x" + (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    private void assertBalance(String available, String held) {
        CustomerBalance b = balances.customer(customer);
        assertThat(b.available()).as("available").isEqualTo(units(available));
        assertThat(b.held()).as("held").isEqualTo(units(held));
    }

    // One customer's story, checked after every step

    @Test
    void aCustomersBalanceFollowsEveryMoneyMovement() {
        assertBalance("0", "0");

        // 1. Deposit of 100.00 from their registered wallet is finalized.
        ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .debit(wallet, DEPOSIT).credit(mine.balance(), DEPOSIT).build());
        assertBalance("100.00", "0");

        // 2. A payout of 30.00 plus the 0.50 fee passes risk: set aside.
        BigInteger withFee = PAYOUT.add(FEE);
        ledger.post(LedgerPosting.of(LedgerEntryKind.PAYOUT_HELD)
                .debit(mine.balance(), withFee).credit(mine.payoutsHeld(), withFee).build());
        assertBalance("69.50", "30.50");

        // 3. The payout is finalized on chain: 30.00 leaves the wallet, 0.50 is our fee.
        ledger.post(LedgerPosting.of(LedgerEntryKind.PAYOUT_SETTLED)
                .debit(mine.payoutsHeld(), withFee).credit(wallet, PAYOUT).credit(fees, FEE).build());
        assertBalance("69.50", "0");

        // 4. A second payout of 10.00 is held, then rejected: the hold goes back.
        BigInteger second = units("10.50");
        ledger.post(LedgerPosting.of(LedgerEntryKind.PAYOUT_HELD)
                .debit(mine.balance(), second).credit(mine.payoutsHeld(), second).build());
        assertBalance("59.00", "10.50");
        ledger.post(LedgerPosting.of(LedgerEntryKind.PAYOUT_RELEASED)
                .debit(mine.payoutsHeld(), second).credit(mine.balance(), second).build());
        assertBalance("69.50", "0");

        // 5. A deposit of 5.00 from an unknown sender sits in suspense, then
        //    an operator assigns it to this customer.
        BigInteger unknown = units("5.00");
        ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .debit(wallet, unknown).credit(suspense, unknown).build());
        assertBalance("69.50", "0");
        ledger.post(LedgerPosting.of(LedgerEntryKind.SUSPENSE_ASSIGNED)
                .debit(suspense, unknown).credit(mine.balance(), unknown).build());
        assertBalance("74.50", "0");
    }

    @Test
    void aCustomerWithNoMovementsHasZero() {
        assertThat(balances.customer(UUID.randomUUID()))
                .extracting(CustomerBalance::available, CustomerBalance::held)
                .containsExactly(BigInteger.ZERO, BigInteger.ZERO);
    }

    // Snapshots

    @Test
    void aSnapshotShowsBalancesAsTheyWereAtAPastPosition() {
        PostedEntry deposited = ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .debit(wallet, DEPOSIT).credit(mine.balance(), DEPOSIT).build());
        BigInteger withFee = PAYOUT.add(FEE);
        PostedEntry heldEntry = ledger.post(LedgerPosting.of(LedgerEntryKind.PAYOUT_HELD)
                .debit(mine.balance(), withFee).credit(mine.payoutsHeld(), withFee).build());

        CustomerBalance before = find(balances.snapshot(deposited.seq()));
        CustomerBalance after = find(balances.snapshot(heldEntry.seq()));

        assertThat(before.available()).isEqualTo(units("100.00"));
        assertThat(before.held()).isZero();
        assertThat(after.available()).isEqualTo(units("69.50"));
        assertThat(after.held()).isEqualTo(units("30.50"));
        // The same position always gives the same answer, even after more postings.
        assertThat(find(balances.snapshot(deposited.seq()))).isEqualTo(before);
    }

    @Test
    void zeroMeansTheLatestPosition() {
        ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .debit(wallet, DEPOSIT).credit(mine.balance(), DEPOSIT).build());
        long head = jdbc.sql("SELECT last_seq FROM ledger_head").query(Long.class).single();

        BalanceSnapshot latest = balances.snapshot(0);

        assertThat(latest.atSeq()).isEqualTo(head);
        assertThat(find(latest).available()).isEqualTo(DEPOSIT);
    }

    @Test
    void theAccountingEquationAlwaysHolds() {
        // Run a full story first, so the snapshot has every kind of entry in it.
        aCustomersBalanceFollowsEveryMoneyMovement();

        BalanceSnapshot s = balances.snapshot(0);

        // What we owe is every customer's money plus suspense; nothing twice.
        BigInteger owedToCustomers = s.customers().stream()
                .map(CustomerBalance::total)
                .reduce(BigInteger.ZERO, BigInteger::add);
        assertThat(s.totalLiabilities()).isEqualTo(owedToCustomers.add(s.suspense()));

        // Tokens in our wallets = what we owe + what we earned. If this ever
        // fails, money appeared or disappeared somewhere.
        BigInteger inWallets = s.platformWallets().stream()
                .map(ChainBalance::balance)
                .reduce(BigInteger.ZERO, BigInteger::add);
        assertThat(inWallets).isEqualTo(s.totalLiabilities().add(s.feeRevenue()));
    }

    @Test
    void customersWithNothingAreLeftOutOfTheSnapshot() {
        // This customer has accounts but no movements.
        assertThat(balances.snapshot(0).customers())
                .extracting(CustomerBalance::customerId)
                .doesNotContain(customer);
    }

    @Test
    void aSnapshotGivesTheLastBookedTransferPerChain() {
        UUID baseWallet = accounts.platformWallet(SettlementChain.BASE_SEPOLIA);
        // Booked in block order, as payments will book chain.transfers.
        ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .transfer(new ChainTransferRef(SettlementChain.BASE_SEPOLIA, txHash(), 0, 50_000_100L))
                .debit(baseWallet, DEPOSIT).credit(suspense, DEPOSIT).build());
        PostedEntry last = ledger.post(LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .transfer(new ChainTransferRef(SettlementChain.BASE_SEPOLIA, txHash(), 4, 50_000_101L))
                .debit(baseWallet, DEPOSIT).credit(suspense, DEPOSIT).build());

        ChainBalance base = balances.snapshot(last.seq()).platformWallets().stream()
                .filter(w -> w.chain() == SettlementChain.BASE_SEPOLIA)
                .findFirst()
                .orElseThrow();

        assertThat(base.bookedThroughBlock()).isEqualTo(50_000_101L);
        assertThat(base.bookedThroughLogIndex()).isEqualTo(4);
    }

    @Test
    void aSnapshotListsEveryChainEvenWithNothingBooked() {
        assertThat(balances.snapshot(0).platformWallets())
                .extracting(ChainBalance::chain)
                .containsExactly(SettlementChain.values());
    }

    @Test
    void refusesAPositionBeyondTheLedger() {
        long head = jdbc.sql("SELECT last_seq FROM ledger_head").query(Long.class).single();
        assertThatThrownBy(() -> balances.snapshot(head + 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> balances.snapshot(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    private CustomerBalance find(BalanceSnapshot snapshot) {
        return snapshot.customers().stream()
                .filter(c -> c.customerId().equals(customer))
                .findFirst()
                .orElseThrow();
    }
}
