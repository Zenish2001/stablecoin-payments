-- Runs once, when the PostgreSQL volume is empty. Each service has its own
-- database in the one instance; the payments database comes from POSTGRES_DB.
CREATE DATABASE risk;
CREATE DATABASE signer;
CREATE DATABASE chain;
