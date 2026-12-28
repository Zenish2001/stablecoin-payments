-- The two rules that make the ledger trustworthy, enforced by PostgreSQL
-- itself, so they hold even if a bug or a hand-written SQL statement
-- bypasses the Java code:
--
--   1. Every entry balances: at least two lines, and debits equal credits.
--   2. The ledger is append-only: nothing is ever edited or deleted. A
--      mistake is corrected with a new, reversing entry.

-- Rule 1: every entry balances --------------------------------------------

-- The transaction that created each entry. Lines may only be added in that
-- same transaction; otherwise a balanced pair of lines could be slipped into
-- an old entry later, passing the debits-equal-credits check while still
-- rewriting history.
ALTER TABLE ledger_entry ADD COLUMN created_tx xid8 NOT NULL DEFAULT pg_current_xact_id();

CREATE FUNCTION ledger_line_only_in_entry_transaction() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM ledger_entry
        WHERE id = NEW.entry_id AND created_tx = pg_current_xact_id()
    ) THEN
        RAISE EXCEPTION 'ledger entry % is already posted; lines can only be added when it is created', NEW.entry_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER ledger_line_only_in_entry_transaction
    BEFORE INSERT ON ledger_line
    FOR EACH ROW EXECUTE FUNCTION ledger_line_only_in_entry_transaction();

CREATE FUNCTION ledger_entry_check_balanced() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    checked_entry uuid;
    line_count    integer;
    debits        numeric;
    credits       numeric;
BEGIN
    -- An IF, not a CASE: PL/pgSQL would check both CASE branches against
    -- the row, and an entry row has no entry_id field.
    IF TG_TABLE_NAME = 'ledger_entry' THEN
        checked_entry := NEW.id;
    ELSE
        checked_entry := NEW.entry_id;
    END IF;

    SELECT count(*),
           coalesce(sum(amount) FILTER (WHERE side = 'debit'), 0),
           coalesce(sum(amount) FILTER (WHERE side = 'credit'), 0)
      INTO line_count, debits, credits
      FROM ledger_line
     WHERE entry_id = checked_entry;

    IF line_count < 2 THEN
        RAISE EXCEPTION 'ledger entry % has % line(s); it needs at least 2', checked_entry, line_count
            USING ERRCODE = 'check_violation';
    END IF;
    IF debits <> credits THEN
        RAISE EXCEPTION 'ledger entry % does not balance: debits % and credits %', checked_entry, debits, credits
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

-- DEFERRABLE INITIALLY DEFERRED: the check runs at commit, once every line
-- of the entry is in. If it fails, the whole transaction rolls back. It is
-- on both tables so that an entry with no lines at all is caught too.
CREATE CONSTRAINT TRIGGER ledger_entry_balanced
    AFTER INSERT ON ledger_entry
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION ledger_entry_check_balanced();

CREATE CONSTRAINT TRIGGER ledger_line_balanced
    AFTER INSERT ON ledger_line
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION ledger_entry_check_balanced();

-- Rule 2: append-only ------------------------------------------------------

CREATE FUNCTION ledger_refuse_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% on % is not allowed: the ledger is append-only; post a reversing entry instead',
        TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$;

CREATE TRIGGER ledger_entry_append_only
    BEFORE UPDATE OR DELETE ON ledger_entry
    FOR EACH ROW EXECUTE FUNCTION ledger_refuse_change();

CREATE TRIGGER ledger_line_append_only
    BEFORE UPDATE OR DELETE ON ledger_line
    FOR EACH ROW EXECUTE FUNCTION ledger_refuse_change();

-- TRUNCATE skips row triggers, so it needs its own.
CREATE TRIGGER ledger_entry_no_truncate
    BEFORE TRUNCATE ON ledger_entry
    FOR EACH STATEMENT EXECUTE FUNCTION ledger_refuse_change();

CREATE TRIGGER ledger_line_no_truncate
    BEFORE TRUNCATE ON ledger_line
    FOR EACH STATEMENT EXECUTE FUNCTION ledger_refuse_change();

-- What this cannot stop: a database superuser can disable triggers. The
-- hash-chained ledger (#59, January) makes even that detectable.
