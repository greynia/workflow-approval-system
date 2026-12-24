-- ============================================================
-- V23: Close the gap between the 3-day and the 4-day workflow rules
--
-- V3 converted "maxDays 3 / minDays 4" to minutes one by one, which left leave
-- longer than 3 days but shorter than 4 (1470-1890 min) matching no rule, so it
-- could not be submitted. The leave policy asks for the department manager from
-- 4 days up, so everything below that goes to the direct manager only.
-- ============================================================
UPDATE workflow_rules
SET condition_json = jsonb_set(condition_json, '{maxMinutes}', '1919')
WHERE (condition_json->>'maxMinutes')::int = 1440;
