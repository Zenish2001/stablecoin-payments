-- Ledger entries and their lines (design doc 3.2).
--
-- An entry is one money movement, such as "deposit finalized" or "payout
-- held". Its lines say which accounts it debits and credits, and by how
-- much. The rule that debits equal credits, and the rule that nothing is
-- ever edited, come in the next migration.

CREATE TYPE ledger_entry_kind AS ENUM (
    'deposit',            -- finalized deposit: wallet up, customer balance or suspense up
    'suspense_assigned',  -- operator moves an unattributed deposit to a customer
    'payout_held',        -- payout passed risk: customer balance down, payouts held up
    'payout_released',    -- payout rejected, expired or failed: the hold goes back
    'payout_settled',     -- payout finalized: held down, wallet down, fee revenue up
    'agent_charge',       -- x402 charge finalized: wallet up, fee revenue up
    'lawful_freeze',      -- customer balance moved to suspense on a lawful order
    'lawful_seizure'      -- frozen tokens seized on chain: suspense down, wallet down
);

CREATE TYPE entry_side AS ENUM ('debit', 'credit');

CREATE TABLE ledger_entry (
    id           uuid              PRIMARY KEY DEFAULT uuidv7(),
    -- Position in the ledger: 1, 2, 3 ... with no gaps, assigned when the
    -- entry is posted. The balance snapshot and the hash chain use it.
    seq          bigint            NOT NULL UNIQUE CHECK (seq > 0),
    kind         ledger_entry_kind NOT NULL,
    -- The payment this entry belongs to; the foreign key is added with the
    -- payment table (#29). Empty for entries no payment caused.
    payment_id   uuid,
    -- Which on-chain transfer this entry books, for chain movements only.
    chain        chain,
    tx_hash      text              CHECK (tx_hash ~ '^0x[0-9a-f]{64}$'),
    log_index    integer           CHECK (log_index >= 0),
    block_number bigint            CHECK (block_number >= 0),
    created_at   timestamptz       NOT NULL DEFAULT now(),

    -- A chain movement names its transfer completely, or not at all.
    CONSTRAINT ledger_entry_transfer_complete CHECK (
        (chain IS NULL AND tx_hash IS NULL AND log_index IS NULL AND block_number IS NULL)
        OR (chain IS NOT NULL AND tx_hash IS NOT NULL AND log_index IS NOT NULL AND block_number IS NOT NULL)
    ),
    -- One on-chain transfer can be booked only once, however many times
    -- the indexer reports it.
    CONSTRAINT ledger_entry_transfer_once UNIQUE (chain, tx_hash, log_index),
    -- Lets each line carry its entry's seq, checked by the foreign key below.
    CONSTRAINT ledger_entry_id_seq UNIQUE (id, seq)
);

CREATE TABLE ledger_line (
    entry_id   uuid       NOT NULL,
    entry_seq  bigint     NOT NULL,
    line_no    smallint   NOT NULL CHECK (line_no > 0),
    account_id uuid       NOT NULL REFERENCES account (id),
    side       entry_side NOT NULL,
    -- Smallest token unit (6 decimals), so 1.00 is 1000000. Plain numeric
    -- rather than numeric(78,0), because that would quietly round 1.5 to 2;
    -- the check refuses fractions instead. 78 digits fits any uint256.
    amount     numeric    NOT NULL,

    PRIMARY KEY (entry_id, line_no),
    -- The line's seq must be its entry's seq, so it can never point at the
    -- wrong position.
    FOREIGN KEY (entry_id, entry_seq) REFERENCES ledger_entry (id, seq),
    CONSTRAINT ledger_line_amount_whole_positive CHECK (
        amount > 0 AND amount = trunc(amount) AND amount < 1e78
    )
);

-- An account's balance is the sum of its lines; this keeps that fast and
-- lets a snapshot stop at any seq.
CREATE INDEX ledger_line_account_seq ON ledger_line (account_id, entry_seq);
