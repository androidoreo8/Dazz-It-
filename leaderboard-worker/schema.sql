CREATE TABLE IF NOT EXISTS leaderboard_entries (
  device_id TEXT PRIMARY KEY,
  handle TEXT NOT NULL,
  total_minutes INTEGER NOT NULL DEFAULT 0,
  streak_days INTEGER NOT NULL DEFAULT 0,
  lossless_pct INTEGER NOT NULL DEFAULT 0,
  abx_best_pct INTEGER NOT NULL DEFAULT 0,
  abx_xp INTEGER NOT NULL DEFAULT 0,
  dazu_high_score INTEGER NOT NULL DEFAULT 0,
  dazhu_high_score INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL,
  public_key TEXT,
  last_sig_ts INTEGER
);

CREATE INDEX IF NOT EXISTS idx_lb_minutes ON leaderboard_entries(total_minutes DESC);
CREATE INDEX IF NOT EXISTS idx_lb_streak ON leaderboard_entries(streak_days DESC);
CREATE INDEX IF NOT EXISTS idx_lb_lossless ON leaderboard_entries(lossless_pct DESC);
CREATE INDEX IF NOT EXISTS idx_lb_abx_pct ON leaderboard_entries(abx_best_pct DESC, abx_xp DESC);
CREATE INDEX IF NOT EXISTS idx_lb_dazu ON leaderboard_entries(dazu_high_score DESC);
CREATE INDEX IF NOT EXISTS idx_lb_dazhu ON leaderboard_entries(dazhu_high_score DESC);

-- No public submissions or public reads. Keep only the latest random result.
CREATE TABLE IF NOT EXISTS match_skill (
  player TEXT PRIMARY KEY,
  score INTEGER NOT NULL,
  finished INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS match_queue (
  band INTEGER PRIMARY KEY,
  code TEXT NOT NULL
);
