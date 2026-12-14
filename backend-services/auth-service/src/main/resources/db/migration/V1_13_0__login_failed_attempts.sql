-- Brute-force protection: count consecutive failed password attempts per account and lock the
-- account once the threshold is reached (see LoginAttemptService).
ALTER TABLE user_account
    ADD COLUMN failed_login_attempts INT NOT NULL DEFAULT 0;
