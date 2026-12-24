-- Optimistic lock for leave balances, as V5 did for requests and approval steps.
-- Without it two transactions could read the same balance and the later commit
-- would silently overwrite the earlier one.
ALTER TABLE employee_leave_balances ADD COLUMN version BIGINT DEFAULT 0 NOT NULL;
