-- ============================================================
-- V30: Half-year annual leave of people hired in the second half of a year
--
-- They complete six months only in the year after they were hired, which is also
-- the year they complete one year. LeaveBalanceService granted 7 days for that
-- year and now adds the 3 days for six months. New balances pick that up by
-- themselves; this migration corrects the balances that already exist.
--
-- Only rows still holding the old default are touched, so quotas an admin has
-- adjusted by hand keep their value.
-- ============================================================

-- 7 days (3360 min) → 10 days (4800 min)
UPDATE employee_leave_balances b
SET quota_minutes = 4800,
    updated_at = NOW()
FROM employees e
WHERE e.id = b.employee_id
  AND b.leave_type = 'ANNUAL'
  AND b.quota_minutes = 3360
  AND b.year = EXTRACT(YEAR FROM e.hire_date)::int + 1
  AND e.hire_date > make_date(EXTRACT(YEAR FROM e.hire_date)::int, 7, 1);
