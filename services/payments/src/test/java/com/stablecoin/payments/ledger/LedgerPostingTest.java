package com.stablecoin.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.domain.SettlementChain;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The rules a posting checks in plain Java, before the database sees it. No database needed. */
class LedgerPostingTest {

    private static final UUID WALLET = UUID.randomUUID();
    private static final UUID SUSPENSE = UUID.randomUUID();
    private static final UUID FEES = UUID.randomUUID();
    private static final BigInteger ONE_FIFTY = new BigInteger("1500000");

    @Test
    void buildsABalancedEntry() {
        LedgerPosting posting = LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                .debit(WALLET, ONE_FIFTY)
                .credit(SUSPENSE, ONE_FIFTY)
                .build();

        assertThat(posting.lines()).hasSize(2);
        assertThat(posting.lines().get(0).side()).isEqualTo(EntrySide.DEBIT);
        assertThat(posting.paymentId()).isNull();
        assertThat(posting.transfer()).isNull();
    }

    @Test
    void refusesAnEntryThatDoesNotBalance() {
        assertThatThrownBy(() -> LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                        .debit(WALLET, ONE_FIFTY)
                        .credit(SUSPENSE, ONE_FIFTY.subtract(BigInteger.ONE))
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must balance")
                .hasMessageContaining("1500000")
                .hasMessageContaining("1499999");
    }

    @Test
    void refusesAnEntryWithFewerThanTwoLines() {
        assertThatThrownBy(() -> LedgerPosting.of(LedgerEntryKind.DEPOSIT).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2 lines");
        assertThatThrownBy(() -> LedgerPosting.of(LedgerEntryKind.DEPOSIT).debit(WALLET, ONE_FIFTY).build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2 lines");
    }

    @Test
    void refusesTwoLinesOnTheSameSide() {
        // Two debits can never balance; the totals check catches it.
        assertThatThrownBy(() -> LedgerPosting.of(LedgerEntryKind.DEPOSIT)
                        .debit(WALLET, ONE_FIFTY)
                        .debit(SUSPENSE, ONE_FIFTY)
                        .build())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must balance");
    }

    @Test
    void refusesZeroAndNegativeAmounts() {
        assertThatThrownBy(() -> new LedgerLine(WALLET, EntrySide.DEBIT, BigInteger.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LedgerLine(WALLET, EntrySide.DEBIT, BigInteger.valueOf(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void balancesWithAmountsFarBeyondALong() {
        BigInteger huge = new BigInteger("9".repeat(40));
        LedgerPosting posting = LedgerPosting.of(LedgerEntryKind.PAYOUT_SETTLED)
                .debit(WALLET, huge.add(BigInteger.TEN))
                .credit(SUSPENSE, huge)
                .credit(FEES, BigInteger.TEN)
                .build();
        assertThat(posting.lines()).hasSize(3);
    }

    @Test
    void linesCannotBeChangedAfterBuilding() {
        List<LedgerLine> lines = new ArrayList<>(List.of(
                new LedgerLine(WALLET, EntrySide.DEBIT, ONE_FIFTY),
                new LedgerLine(SUSPENSE, EntrySide.CREDIT, ONE_FIFTY)));
        LedgerPosting posting = new LedgerPosting(LedgerEntryKind.DEPOSIT, null, null, lines);

        lines.add(new LedgerLine(FEES, EntrySide.CREDIT, BigInteger.ONE)); // changing the caller's list...
        assertThat(posting.lines()).hasSize(2); // ...does not change the posting

        assertThatThrownBy(() -> posting.lines().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void transferNeedsALowercaseTxHash() {
        String good = "0x" + "ab".repeat(32);
        new ChainTransferRef(SettlementChain.SEPOLIA, good, 0, 1L);

        assertThatThrownBy(() -> new ChainTransferRef(SettlementChain.SEPOLIA, good.toUpperCase().replace("0X", "0x"), 0, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChainTransferRef(SettlementChain.SEPOLIA, "0xabc", 0, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChainTransferRef(SettlementChain.SEPOLIA, good, -1, 1L))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
