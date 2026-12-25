package com.stablecoin.payments.ledger;

/**
 * The five account kinds in the ledger (design doc 3.2). Matches the
 * {@code account_kind} database type.
 */
public enum AccountKind {
    CUSTOMER_BALANCE(Category.LIABILITY),
    PAYOUTS_HELD(Category.LIABILITY),
    PLATFORM_WALLET(Category.ASSET),
    FEE_REVENUE(Category.INCOME),
    SUSPENSE(Category.LIABILITY);

    /**
     * Assets grow with debits; liabilities and income grow with credits.
     * This is what lets one rule (debits equal credits) keep every
     * balance right.
     */
    public enum Category {
        ASSET,
        LIABILITY,
        INCOME;

        public boolean growsWithDebits() {
            return this == ASSET;
        }
    }

    private final Category category;

    AccountKind(Category category) {
        this.category = category;
    }

    public Category category() {
        return category;
    }

    /** The value stored in the database, e.g. {@code customer_balance}. */
    String dbValue() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
