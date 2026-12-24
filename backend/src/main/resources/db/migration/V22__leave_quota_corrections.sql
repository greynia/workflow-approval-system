-- ============================================================
-- V22: Leave quota corrections
--
-- LeaveBalanceService now grants 14 days of personal leave (勞工請假規則 第7條)
-- and adds the first extra annual-leave day at 10 completed years, not 11
-- (勞基法 第38條第1項第6款). New balances pick that up by themselves; this
-- migration corrects the balances that already exist.
--
-- Only rows still holding the old default are touched, so quotas an admin has
-- adjusted by hand keep their value.
-- ============================================================

-- PERSONAL: 7 days (3360 min) → 14 days (6720 min)
UPDATE employee_leave_balances
SET quota_minutes = 6720,
    updated_at = NOW()
WHERE leave_type = 'PERSONAL'
  AND quota_minutes = 3360;

-- ANNUAL, 10+ completed years: 15 + (years - 10) days → 16 + (years - 10) days, capped at 30
UPDATE employee_leave_balances b
SET quota_minutes = LEAST(16 + s.completed_years - 10, 30) * 480,
    updated_at = NOW()
FROM (
    SELECT lb.id,
           EXTRACT(YEAR FROM age(
               e.hire_date + make_interval(years => lb.year - EXTRACT(YEAR FROM e.hire_date)::int),
               e.hire_date
           ))::int AS completed_years
    FROM employee_leave_balances lb
    JOIN employees e ON e.id = lb.employee_id
    WHERE lb.leave_type = 'ANNUAL'
) s
WHERE b.id = s.id
  AND s.completed_years >= 10
  AND b.quota_minutes = LEAST(15 + s.completed_years - 10, 30) * 480;
