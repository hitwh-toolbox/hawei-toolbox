-- 2.10.0：管理员 ↔ 用户私信与消息清空时间。
-- 后端也会在首次使用时懒建这两张表；这里保留迁移，方便全新部署和审计。
CREATE TABLE IF NOT EXISTS user_messages (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id     INTEGER NOT NULL,
  from_admin  INTEGER NOT NULL DEFAULT 0,
  body        TEXT    NOT NULL,
  admin_id    INTEGER,
  created_at  INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS user_notification_state (
  user_id    INTEGER PRIMARY KEY,
  cleared_at INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_user_messages_user ON user_messages(user_id, id);
