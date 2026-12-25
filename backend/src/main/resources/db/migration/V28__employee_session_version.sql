-- ============================================================
-- V28: Let an employee's sessions be ended at once
--
-- An access token carries the session_version it was issued with
-- and is only accepted while the two are equal, so raising the
-- number signs the employee out everywhere. Revoking the refresh
-- tokens alone left the access token usable until it expired.
-- ============================================================

ALTER TABLE employees
    ADD COLUMN session_version INTEGER NOT NULL DEFAULT 0;
