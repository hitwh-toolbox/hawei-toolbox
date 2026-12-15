-- 生活点评（需求卡 3）
-- 老库增量迁移；新库直接跑 schema.sql 即可。可重复执行。
-- 注意：life_images 把图片字节放在 D1 BLOB 里，单图上限 500 KB；
-- worker.js 的 ensureLifeTables() 也有一份同样的 DDL，用来兜底未先跑迁移的情况。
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
