-- ============================================================
-- V25: Minutes a leave request takes from each calendar year's balance
--
-- Leave that crosses New Year is charged to the year each day falls in. The split
-- is stored so that a refund gives back exactly what was taken, even if the
-- holiday calendar changes in between.
-- ============================================================
CREATE TABLE leave_request_year_minutes (
    leave_request_id BIGINT  NOT NULL REFERENCES leave_requests(id) ON DELETE CASCADE,
    year             INTEGER NOT NULL,
    minutes          INTEGER NOT NULL CHECK (minutes > 0),
    PRIMARY KEY (leave_request_id, year)
);

-- Existing requests were charged to their start year in full.
INSERT INTO leave_request_year_minutes (leave_request_id, year, minutes)
SELECT id, EXTRACT(YEAR FROM start_time)::int, duration_minutes
FROM leave_requests
WHERE duration_minutes > 0;
