-- 【增量迁移】新增：回复表 + 管理员标记
-- 在 D1 控制台 Console 里执行一次即可
-- 如果报 "duplicate column name: is_admin" 说明已经跑过了，忽略

ALTER TABLE users ADD COLUMN is_admin INTEGER NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS replies (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  review_id  INTEGER NOT NULL REFERENCES reviews(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'approved',
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_replies_review ON replies(review_id, id);