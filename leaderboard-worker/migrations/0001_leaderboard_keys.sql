-- Additive migration for existing live D1 databases.
-- Run once before deploying the updated Worker; new databases use schema.sql only.
ALTER TABLE leaderboard_entries ADD COLUMN public_key TEXT;
ALTER TABLE leaderboard_entries ADD COLUMN last_sig_ts INTEGER;
