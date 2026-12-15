-- ============================================================
-- 老师评价系统 · 完整建库脚本
--
-- 适用：全新的 D1 数据库，执行一次即可。
-- 老库请改用 d1/01~12 的增量迁移，不要执行本文件。
-- 全部语句可重复执行（IF NOT EXISTS / INSERT ... WHERE NOT EXISTS）。
-- ============================================================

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
  created_at   INTEGER NOT NULL,
  -- 下面两列是后期追加的。线上是加在表末尾的，
  -- 这里保持相同顺序，方便和已有数据库逐列对照。
  is_admin     INTEGER NOT NULL DEFAULT 0,
  seq          INTEGER,
  -- 运营管理员：只开放投票/档案/评价删除/反馈等限定权限，不是 is_admin
  is_ops       INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_users_status ON users(status);
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_seq ON users(seq);

CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  expires_at INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);

CREATE TABLE IF NOT EXISTS teachers (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  name        TEXT NOT NULL,
  subject     TEXT,
  status      TEXT NOT NULL DEFAULT 'pending'
              CHECK (status IN ('pending','approved','rejected','merged')),
  merged_into INTEGER,
  created_by  INTEGER,
  created_at  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_teachers_status ON teachers(status);

CREATE TABLE IF NOT EXISTS reviews (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  teacher_id INTEGER NOT NULL REFERENCES teachers(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  rating     INTEGER CHECK (rating IS NULL OR (rating BETWEEN 1 AND 5)),
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'pending'
             CHECK (status IN ('pending','approved','rejected')),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  UNIQUE (teacher_id, user_id)          -- 一人一师一条
);
CREATE INDEX IF NOT EXISTS idx_reviews_teacher ON reviews(teacher_id, status);

-- 预留：邮箱验证码。当前注册已关闭邮箱验证，此表未被使用。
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

CREATE TABLE IF NOT EXISTS replies (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  review_id  INTEGER NOT NULL REFERENCES reviews(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'approved',
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_replies_review ON replies(review_id, id);

CREATE TABLE IF NOT EXISTS feedback (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id    INTEGER REFERENCES users(id) ON DELETE SET NULL,
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'open',
  created_at INTEGER NOT NULL,
  source     TEXT NOT NULL DEFAULT 'unknown'
);
CREATE INDEX IF NOT EXISTS idx_feedback_created ON feedback(id DESC);

CREATE TABLE IF NOT EXISTS courses (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  name        TEXT NOT NULL,
  hours       INTEGER,                       -- 课时，选填
  score_parts TEXT,                          -- 分数构成，选填，如「平时30%+期末70%」
  majors      TEXT,                          -- 适用专业，选填，「、」分隔
  status      TEXT NOT NULL DEFAULT 'approved'
              CHECK (status IN ('pending','approved','rejected')),
  created_by  INTEGER,
  created_at  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_courses_status ON courses(status);
CREATE UNIQUE INDEX IF NOT EXISTS idx_courses_name ON courses(name);

CREATE TABLE IF NOT EXISTS course_reviews (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  course_id  INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  rating     INTEGER CHECK (rating IS NULL OR (rating BETWEEN 1 AND 5)),
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'approved'
             CHECK (status IN ('pending','approved','rejected')),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  UNIQUE (course_id, user_id)                -- 一人一课一条
);
CREATE INDEX IF NOT EXISTS idx_course_reviews ON course_reviews(course_id, status);

CREATE TABLE IF NOT EXISTS course_replies (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  review_id  INTEGER NOT NULL REFERENCES course_reviews(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'approved',
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_course_replies ON course_replies(review_id, id);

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
  created_at INTEGER NOT NULL,
  actor_id   INTEGER,
  actor_role TEXT,
  target_type TEXT,
  target_id  TEXT,
  before_json TEXT,
  after_json TEXT,
  source     TEXT,
  ip         TEXT
);

-- ---- 用户数据同步（网页↔安卓，交接文档 6.3）----
-- key = "exp.<实验id>"，value = JSON 字符串；deleted 为墓碑（删除留痕防复活）
CREATE TABLE IF NOT EXISTS user_data (
  user_id    INTEGER NOT NULL,
  kind       TEXT    NOT NULL,
  key        TEXT    NOT NULL,
  value      TEXT    NOT NULL,
  rev        INTEGER NOT NULL DEFAULT 1,
  updated_at INTEGER NOT NULL,
  deleted    INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, kind, key)
);

CREATE INDEX IF NOT EXISTS idx_user_data_sync ON user_data(user_id, updated_at);

-- ---- 活跃统计（管理员看板 / 网页与 App 的每日打卡）----
-- 2.5.0 补：这张表以前只在线上的库里手工建过，schema.sql 与 d1/ 都没有，
-- 结果新环境一建库，/api/stats/ping 与 /api/stats/overview 全 500（看板直接打不开）。
-- 现在是建库自带；后端另有 ensureUsageTable() 兜底，老库/漏建也不会炸。
CREATE TABLE IF NOT EXISTS usage_days (
  user_id   INTEGER NOT NULL,
  day       TEXT    NOT NULL,
  platform  TEXT    NOT NULL,
  first_at  INTEGER NOT NULL,
  last_at   INTEGER NOT NULL,
  hits      INTEGER NOT NULL DEFAULT 1,
  PRIMARY KEY (user_id, day, platform)
);

CREATE INDEX IF NOT EXISTS idx_usage_days_day ON usage_days(day);

-- ---- 读放大补丁（2.6.7，2026-12-07）----
-- D1 免费额度按「扫描的行数」计费，不是按返回行数。reviews / course_reviews
-- 原来只有 (teacher_id, status)，于是所有 WHERE user_id=? 的查询（/api/me、
-- 我的贡献、排行榜的五个子查询）都是全表扫描：414 条评价的库，一次 /api/me
-- 就读约 600 行，5,000,000 行/天的免费额度约等于每天 2000 次页面浏览。
-- 2026-12-07 晚收到 D1 额度 78% 告警，由此补上。
-- 这里只放 schema.sql 自己建的表；teacher_subjects / review_likes / bonus_log
-- 等懒建表的索引在 worker.js 的 ensureIndexes() 里，跟表一起建。
CREATE INDEX IF NOT EXISTS idx_reviews_user    ON reviews(user_id, status, updated_at);
CREATE INDEX IF NOT EXISTS idx_cr_user         ON course_reviews(user_id, status, updated_at);
CREATE INDEX IF NOT EXISTS idx_teachers_creator ON teachers(created_by, status);
CREATE INDEX IF NOT EXISTS idx_courses_creator  ON courses(created_by, status);
CREATE INDEX IF NOT EXISTS idx_replies_user     ON replies(user_id);

-- ---- 种子数据：9 位大物实验老师 ----
-- 注意：D1 的 SQLite 最多只接受 5 段复合 SELECT（第 6 段报 too many terms in compound SELECT），
-- 所以这里拆成两批插入，别把 9 个名字塞进同一个 UNION ALL 链。
INSERT INTO teachers (name, subject, status, created_at)
SELECT v.name, '大物实验', 'approved', 0
FROM (
  SELECT '李岩老师'   AS name
  UNION ALL SELECT '贾慧老师'
  UNION ALL SELECT '郭帅老师'
  UNION ALL SELECT '王本阳老师'
) AS v
WHERE NOT EXISTS (SELECT 1 FROM teachers t WHERE t.name = v.name);

INSERT INTO teachers (name, subject, status, created_at)
SELECT v.name, '大物实验', 'approved', 0
FROM (
  SELECT '李丽老师'   AS name
  UNION ALL SELECT '田文杰老师'
  UNION ALL SELECT '范光华老师'
  UNION ALL SELECT '刘一老师'
  UNION ALL SELECT '焦威严老师'
) AS v
WHERE NOT EXISTS (SELECT 1 FROM teachers t WHERE t.name = v.name);

-- ---- 生活点评（需求卡 3，2026-12-15）----
-- 独立 life_* 前缀；worker.js 也有 ensureLifeTables() 懒建兜底。
CREATE TABLE IF NOT EXISTS life_places (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  name       TEXT    NOT NULL,
  category   TEXT    NOT NULL,
  zone       TEXT    NOT NULL,
  location   TEXT    NOT NULL,
  created_by INTEGER NOT NULL,
  status     TEXT    NOT NULL DEFAULT 'approved',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_life_places_active_uq
  ON life_places(category, name, location) WHERE status = 'approved';
CREATE INDEX IF NOT EXISTS idx_life_places_status ON life_places(status);
CREATE INDEX IF NOT EXISTS idx_life_places_cat_zone ON life_places(category, zone);
CREATE INDEX IF NOT EXISTS idx_life_places_creator ON life_places(created_by);

CREATE TABLE IF NOT EXISTS life_reviews (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  place_id   INTEGER NOT NULL,
  user_id    INTEGER NOT NULL,
  rating     INTEGER NOT NULL,
  body       TEXT    NOT NULL DEFAULT '',
  status     TEXT    NOT NULL DEFAULT 'approved',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  UNIQUE(place_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_life_reviews_place_status
  ON life_reviews(place_id, status, updated_at);
CREATE INDEX IF NOT EXISTS idx_life_reviews_user ON life_reviews(user_id);

CREATE TABLE IF NOT EXISTS life_images (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_id   INTEGER NOT NULL,
  purpose    TEXT    NOT NULL,
  img_key    TEXT    NOT NULL UNIQUE,
  mime       TEXT    NOT NULL,
  bytes      BLOB    NOT NULL,
  size       INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_life_images_created ON life_images(created_at);

CREATE TABLE IF NOT EXISTS life_place_images (
  place_id INTEGER NOT NULL,
  image_id INTEGER NOT NULL,
  sort     INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(place_id, image_id),
  UNIQUE(image_id)
);

CREATE TABLE IF NOT EXISTS life_review_images (
  review_id INTEGER NOT NULL,
  image_id  INTEGER NOT NULL,
  sort      INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(review_id, image_id),
  UNIQUE(image_id)
);

CREATE TABLE IF NOT EXISTS life_review_likes (
  review_id  INTEGER NOT NULL,
  user_id    INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY(review_id, user_id)
);

CREATE TABLE IF NOT EXISTS life_favorites (
  user_id    INTEGER NOT NULL,
  place_id   INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY(user_id, place_id)
);
CREATE INDEX IF NOT EXISTS idx_life_favorites_place ON life_favorites(place_id);

CREATE TABLE IF NOT EXISTS life_reports (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  target_type TEXT    NOT NULL,
  target_id   INTEGER NOT NULL,
  user_id     INTEGER NOT NULL,
  reason      TEXT,
  status      TEXT    NOT NULL DEFAULT 'open',
  created_at  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_life_reports_status ON life_reports(status);
CREATE INDEX IF NOT EXISTS idx_life_reports_target ON life_reports(target_type, target_id);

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
