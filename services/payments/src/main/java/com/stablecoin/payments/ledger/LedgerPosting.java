package com.stablecoin.payments.ledger;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A ledger entry ready to be posted. It can only be built if it follows the
 * ledger's rules, so a broken entry fails here, in plain Java, before it
 * ever reaches the database (which checks the same rules again).
 *
 * <pre>{@code
 * LedgerPosting.of(LedgerEntryKind.PAYOUT_HELD)
 *         .payment(paymentId)
 *         .debit(customerBalance, amountPlusFee)
 *         .credit(payoutsHeld, amountPlusFee)
 *         .build();
 * }</pre>
 *
 * @param paymentId the payment that caused this entry, or null
 * @param transfer the on-chain transfer this entry books, or null
 */
public record LedgerPosting(LedgerEntryKind kind, UUID paymentId, ChainTransferRef transfer, List<LedgerLine> lines) {

    public LedgerPosting {
        Objects.requireNonNull(kind, "kind");
        lines = List.copyOf(lines);
        if (lines.size() < 2) {
            throw new IllegalArgumentException("a ledger entry needs at least 2 lines, has " + lines.size());
        }
        BigInteger debits = total(lines, EntrySide.DEBIT);
        BigInteger credits = total(lines, EntrySide.CREDIT);
        if (!debits.equals(credits)) {
            throw new IllegalArgumentException(
                    "a ledger entry must balance: debits " + debits + ", credits " + credits);
        }
    }

    public static Builder of(LedgerEntryKind kind) {
        return new Builder(kind);
    }

    private static BigInteger total(List<LedgerLine> lines, EntrySide side) {
        return lines.stream()
                .filter(l -> l.side() == side)
                .map(LedgerLine::amount)
                .reduce(BigInteger.ZERO, BigInteger::add);
    }

    public static final class Builder {

        private final LedgerEntryKind kind;
        private final List<LedgerLine> lines = new ArrayList<>();
        private UUID paymentId;
        private ChainTransferRef transfer;

        private Builder(LedgerEntryKind kind) {
            this.kind = kind;
        }

        public Builder payment(UUID paymentId) {
            this.paymentId = paymentId;
            return this;
        }

        public Builder transfer(ChainTransferRef transfer) {
            this.transfer = transfer;
            return this;
        }

        public Builder debit(UUID accountId, BigInteger amount) {
            lines.add(new LedgerLine(accountId, EntrySide.DEBIT, amount));
            return this;
        }

        public Builder credit(UUID accountId, BigInteger amount) {
            lines.add(new LedgerLine(accountId, EntrySide.CREDIT, amount));
            return this;
        }

        public LedgerPosting build() {
            return new LedgerPosting(kind, paymentId, transfer, lines);
        }
    }
}
