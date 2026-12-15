-- ============================================================
-- 10_indexes_20261207.sql  读放大补丁（2.6.7）
--
-- 起因：2026-12-07 23:17 收到 D1 告警，免费套餐 5,000,000 rows_read/天
-- 已用 78%，凌晨 3:30 左右会触顶，触顶后所有 D1 请求直接报错。
--
-- 原因不是 bug：D1 按「扫描行数」计费。reviews / course_reviews 只有
-- (teacher_id, status) 索引，所以每一条 WHERE user_id=? 都是全表扫描：
--   /api/me         SCAN reviews + SCAN course_reviews   约 600 行/次
--   我的贡献        再扫 teachers / courses / bonus_log
--   排行榜          265 人 × 两个全表扫描 ≈ 15 万行/次
-- 表才几百行，所以没人觉得慢，但每次页面浏览要花 2000-2500 行，
-- 5M/天只够 2000 次浏览。
--
-- 用法（两种都行，二选一）：
--   A. 部署新版后端：worker.js 的 ensureIndexes() 会自动建，无需手动执行。
--   B. 想立刻生效不动代码：把本文件全文粘到
--      Cloudflare → D1 → teacher-rating → Console 执行。
--      若某条报「no such table」（说明那张懒建表还没建过），跳过即可，
--      部署后端后 ensureIndexes() 会把表建出来再补索引。
--
-- 全部 IF NOT EXISTS，重复执行安全。建索引本身就是写操作，会短暂占用
-- 写额度（几百行的表，毫秒级），只做一次。
-- ============================================================

-- 核心表（schema.sql 建的）
CREATE INDEX IF NOT EXISTS idx_reviews_user     ON reviews(user_id, status, updated_at);
CREATE INDEX IF NOT EXISTS idx_cr_user          ON course_reviews(user_id, status, updated_at);
CREATE INDEX IF NOT EXISTS idx_teachers_creator ON teachers(created_by, status);
CREATE INDEX IF NOT EXISTS idx_courses_creator  ON courses(created_by, status);
CREATE INDEX IF NOT EXISTS idx_replies_user     ON replies(user_id);

-- 懒建表（worker.js 里 CREATE TABLE 的），表没建过就先跳过
CREATE INDEX IF NOT EXISTS idx_bonus_user      ON bonus_log(user_id);
CREATE INDEX IF NOT EXISTS idx_ts_teacher      ON teacher_subjects(teacher_id);
CREATE INDEX IF NOT EXISTS idx_rl_review       ON review_likes(review_id);
CREATE INDEX IF NOT EXISTS idx_crl_review      ON course_review_likes(review_id);
CREATE INDEX IF NOT EXISTS idx_fbrep_feedback  ON feedback_replies(feedback_id);
CREATE INDEX IF NOT EXISTS idx_rprep_report    ON report_replies(report_id);
