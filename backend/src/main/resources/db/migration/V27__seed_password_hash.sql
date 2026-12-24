-- ============================================================
-- V27: Remember the password hash APP_SEED_ACCOUNTS_PASSWORD set
--
-- An account follows that setting for as long as password_hash
-- still equals seed_password_hash. Once somebody gives the account
-- a password of its own the two differ, and the setting no longer
-- touches it.
-- ============================================================

ALTER TABLE employees
    ADD COLUMN seed_password_hash VARCHAR(255);
