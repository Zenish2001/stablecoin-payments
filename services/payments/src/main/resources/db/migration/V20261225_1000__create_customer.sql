-- First table of the payments database. Every primary key is a PostgreSQL 18
-- uuidv7() (decision 0011): time-ordered, so indexes stay compact.
-- There is no balance column: balances are always computed from ledger
-- entries (#27), so nothing can drift.
CREATE TABLE customer (
    id         uuid        PRIMARY KEY DEFAULT uuidv7(),
    name       text        NOT NULL CHECK (length(name) BETWEEN 1 AND 200),
    created_at timestamptz NOT NULL DEFAULT now()
);
