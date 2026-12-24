-- ============================================================
-- V26: Lock the seeded accounts
--
-- V2, V8 and V15 seed accounts whose passwords are published in
-- this repository, including an ADMIN. Any account that still has
-- one of those passwords is locked ('!' matches no password) and
-- its sessions are ended. Accounts with another password are left
-- alone.
--
-- To sign in again, set APP_SEED_ACCOUNTS_PASSWORD: on startup it
-- is applied to the accounts that are still locked.
-- ============================================================

UPDATE employees
SET password_hash = '!'
WHERE password_hash IN (
    '$2y$10$F6wd7byiF/x/tDMGyRaI5eOwoDxOnBGVr4ErZiePCymd.rCcu.jdG',
    '$2y$10$SfoK1I2DqkZ1dq4t8Sknv.cfuegYhb1SuFTtXA47zhuKrHxj/Tov.',
    '$2y$10$pdKRANkm7/SEkP7Hw6FJeueZwmY0hNyMFbQ2i80ONCg8xhv5u.SSG',
    '$2y$10$I83gW7r2x6/4pWeja6luy.gBrh4E2J8JDeHwN3ngBOkjC0V.joxQW',
    '$2y$10$0ghQWG.CFbbp.YokiC7MWOvo9whoKUaiAsVSrrP86OrSWKgi7fE/O',
    '$2y$10$ON6yL1LoUAru6r6Wrahkm.21KOxzzfm51ALzHcNFm0CVBqlJ44T9i',
    '$2y$10$tWts2Hf9o7pxpGnS7q0CCujImdhEDid9kY4tmBe8MnG4rhuyYl/dy',
    '$2y$10$JyxI5Xft5qlUMoQvjRSyUuwqglhlzQ0S3EKRTkotaiD/kdkenONnO'
);

UPDATE refresh_tokens
SET revoked_at = NOW()
WHERE revoked_at IS NULL
  AND employee_id IN (SELECT id FROM employees WHERE password_hash = '!');
