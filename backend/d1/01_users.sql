-- 【第 1 份 / 共 4 份】用户与会话
CREATE TABLE IF NOT EXISTS users (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  sid_hash     TEXT NOT NULL UNIQUE,
  sid_tail     TEXT NOT NULL,
  email_hash   TEXT NOT NULL UNIQUE,
  email_enc    TEXT NOT NULL,
  nickname     TEXT NOT NULL UNIQUE,
  realname_enc TEXT,
  pw_hash      TEXT NOT NULL,
  pw_salt      TEXT NOT NULL,
  status       TEXT NOT NULL DEFAULT 'pending'
               CHECK (status IN ('pending','active','banned')),
  ban_until    INTEGER,
  ban_reason   TEXT,
  created_at   INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_users_status ON users(status);

CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  expires_at INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);