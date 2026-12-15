-- 09_user_data.sql —— 用户数据同步表（数据同步第二步，交接文档 6.3）
-- 用途：网页端与安卓端的实验存档等个人数据同步
-- key   = "exp.<实验id>"，value = {"字段名":"值", ...} 的 JSON 字符串
-- deleted 是墓碑：删除必须留痕，否则另一端会把数据"复活"
-- 冲突策略：逐条 LWW（updated_at 大者胜；相等比 rev），由接口层在 upsert 的
-- ON CONFLICT ... WHERE 子句里落实，不在表结构层面。

CREATE TABLE IF NOT EXISTS user_data (
  user_id    INTEGER NOT NULL,
  kind       TEXT    NOT NULL,   -- exp / fav / ui
  key        TEXT    NOT NULL,   -- exp.wheatstone
  value      TEXT    NOT NULL,   -- JSON 字符串
  rev        INTEGER NOT NULL DEFAULT 1,
  updated_at INTEGER NOT NULL,   -- 客户端时间戳（毫秒）
  deleted    INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, kind, key)
);

CREATE INDEX IF NOT EXISTS idx_user_data_sync ON user_data(user_id, updated_at);
