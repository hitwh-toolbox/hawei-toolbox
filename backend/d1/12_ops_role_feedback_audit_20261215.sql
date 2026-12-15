-- 运营管理员 / 反馈来源 / 操作日志字段（2026-12-15）
-- 老库增量迁移；新库直接用 schema.sql，当前 worker.js 也会在第一次请求时懒补。
ALTER TABLE users ADD COLUMN is_ops INTEGER NOT NULL DEFAULT 0;
ALTER TABLE feedback ADD COLUMN source TEXT NOT NULL DEFAULT 'unknown';
ALTER TABLE audit_log ADD COLUMN actor_id INTEGER;
ALTER TABLE audit_log ADD COLUMN actor_role TEXT;
ALTER TABLE audit_log ADD COLUMN target_type TEXT;
ALTER TABLE audit_log ADD COLUMN target_id TEXT;
ALTER TABLE audit_log ADD COLUMN before_json TEXT;
ALTER TABLE audit_log ADD COLUMN after_json TEXT;
ALTER TABLE audit_log ADD COLUMN source TEXT;
ALTER TABLE audit_log ADD COLUMN ip TEXT;
CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_log(created_at);
CREATE INDEX IF NOT EXISTS idx_audit_actor ON audit_log(actor_id);
CREATE INDEX IF NOT EXISTS idx_audit_action ON audit_log(action);
