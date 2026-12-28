-- The ledger's current position: the seq of the last posted entry.
--
-- Posting an entry runs  UPDATE ledger_head SET last_seq = last_seq + 1
-- RETURNING last_seq  in its own transaction. The row lock makes concurrent
-- postings take turns, so no seq is handed out twice, and a rolled-back
-- posting rolls its increment back too, so there are never gaps. (A
-- PostgreSQL sequence would leave a gap on every rollback.)
--
-- The hash-chained ledger (#59) will keep the head hash in this row as well.
CREATE TABLE ledger_head (
    id       boolean PRIMARY KEY DEFAULT true CHECK (id), -- exactly one row
    last_seq bigint  NOT NULL CHECK (last_seq >= 0)
);

INSERT INTO ledger_head (last_seq) VALUES (0);

-- The position only ever moves forward by one, and the row is never removed.
CREATE FUNCTION ledger_head_forward_only() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'UPDATE' OR NEW.last_seq <> OLD.last_seq + 1 THEN
        RAISE EXCEPTION 'ledger_head can only move forward by one (% on %)', TG_OP, TG_TABLE_NAME
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER ledger_head_forward_only
    BEFORE UPDATE OR DELETE ON ledger_head
    FOR EACH ROW EXECUTE FUNCTION ledger_head_forward_only();

CREATE TRIGGER ledger_head_no_truncate
    BEFORE TRUNCATE ON ledger_head
    FOR EACH STATEMENT EXECUTE FUNCTION ledger_refuse_change();
