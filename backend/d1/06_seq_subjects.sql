-- 【增量迁移】编号 seq + 老师科目
-- 在 D1 控制台 Console 里整段执行

-- 1. 加编号列
ALTER TABLE users ADD COLUMN seq INTEGER;

-- 2. 管理员固定为 00001
UPDATE users SET seq = 1 WHERE is_admin = 1;

-- 3. 其余账号按注册时间从 2 开始依次编号
UPDATE users SET seq = (
  SELECT t.rn FROM (
    SELECT id, ROW_NUMBER() OVER (ORDER BY created_at, id) + 1 AS rn
    FROM users
    WHERE is_admin = 0
  ) t
  WHERE t.id = users.id
)
WHERE is_admin = 0;

-- 4. 九位老师都标上科目
UPDATE teachers SET subject = '大物实验' WHERE subject IS NULL OR TRIM(subject) = '';

-- 5. 唯一性（允许 NULL，不影响老数据）
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_seq ON users(seq);