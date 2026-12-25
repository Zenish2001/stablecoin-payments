-- Ledger accounts (design doc 3.2). An account only says WHAT money is
-- tracked; how much is in it is always the sum of its ledger lines, so
-- there is no balance column here.

CREATE TYPE chain AS ENUM ('sepolia', 'base_sepolia', 'anvil');

CREATE TYPE account_kind AS ENUM (
    'customer_balance', -- liability: what we owe a customer and they can spend
    'payouts_held',     -- liability: set aside from that customer for payouts not yet settled
    'platform_wallet',  -- asset: tokens we hold on one chain
    'fee_revenue',      -- income: payout fees and x402 charges
    'suspense'          -- liability: deposits we cannot attribute yet, and lawful holds
);

CREATE TABLE account (
    id          uuid         PRIMARY KEY DEFAULT uuidv7(),
    kind        account_kind NOT NULL,
    customer_id uuid         REFERENCES customer (id),
    chain       chain,
    created_at  timestamptz  NOT NULL DEFAULT now(),

    -- Each kind says exactly which owner it has, so a customer account can
    -- never be missing its customer, and a wallet never its chain.
    CONSTRAINT account_owner_matches_kind CHECK (
        CASE kind
            WHEN 'customer_balance' THEN customer_id IS NOT NULL AND chain IS NULL
            WHEN 'payouts_held'     THEN customer_id IS NOT NULL AND chain IS NULL
            WHEN 'platform_wallet'  THEN customer_id IS NULL AND chain IS NOT NULL
            ELSE                         customer_id IS NULL AND chain IS NULL
        END
    ),

    -- One account per kind and owner: one balance and one held account per
    -- customer, one wallet per chain, one fee revenue and one suspense.
    -- NULLS NOT DISTINCT makes the two platform-wide accounts unique too.
    CONSTRAINT account_one_per_owner UNIQUE NULLS NOT DISTINCT (kind, customer_id, chain)
);

-- The accounts that exist from day one. Customer accounts are opened when a
-- customer is created.
INSERT INTO account (kind, chain) VALUES
    ('platform_wallet', 'sepolia'),
    ('platform_wallet', 'base_sepolia'),
    ('platform_wallet', 'anvil');
INSERT INTO account (kind) VALUES ('fee_revenue'), ('suspense');
