-- Balances are never stored: they are always summed from ledger lines, so
-- they can never drift from the history (design doc 3.2).
--
-- One rule turns lines into balances: the platform wallet is an asset and
-- grows with debits; every other account (what we owe, and fee revenue)
-- grows with credits. AccountKind.Category in Java says the same, and the
-- tests check that the two agree.
--
-- account_balance_at(NULL) gives every account's balance now;
-- account_balance_at(n) gives it as it was after entry n, which is what the
-- balance snapshot for proof of reserves needs. The (account_id, entry_seq)
-- index on ledger_line serves both.
CREATE FUNCTION account_balance_at(up_to_seq bigint)
RETURNS TABLE (account_id uuid, kind account_kind, customer_id uuid, chain chain, balance numeric)
LANGUAGE sql STABLE AS $$
    SELECT a.id,
           a.kind,
           a.customer_id,
           a.chain,
           coalesce(sum(
               CASE WHEN (l.side = 'debit') = (a.kind = 'platform_wallet')
                    THEN l.amount
                    ELSE -l.amount
               END), 0)
      FROM account a
      LEFT JOIN ledger_line l
        ON l.account_id = a.id
       AND (up_to_seq IS NULL OR l.entry_seq <= up_to_seq)
     GROUP BY a.id, a.kind, a.customer_id, a.chain
$$;
