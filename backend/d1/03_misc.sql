-- 【第 3 份 / 共 4 份】验证码、限流、举报、日志
CREATE TABLE IF NOT EXISTS email_codes (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  email_hash TEXT NOT NULL,
  code_hash  TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  tries      INTEGER NOT NULL DEFAULT 0,
  used       INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_codes_email ON email_codes(email_hash, used);

CREATE TABLE IF NOT EXISTS rate_limits (
  k            TEXT NOT NULL,
  window_start INTEGER NOT NULL,
  cnt          INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (k, window_start)
);

CREATE TABLE IF NOT EXISTS reports (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  review_id  INTEGER REFERENCES reviews(id) ON DELETE CASCADE,
  user_id    INTEGER,
  reason     TEXT,
  status     TEXT NOT NULL DEFAULT 'open',
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS audit_log (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  actor      TEXT,
  action     TEXT,
  target     TEXT,
  detail     TEXT,
  created_at INTEGER NOT NULL
);