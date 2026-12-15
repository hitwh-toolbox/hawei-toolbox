CREATE TABLE IF NOT EXISTS courses (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  name        TEXT NOT NULL,
  hours       INTEGER,
  score_parts TEXT,
  majors      TEXT,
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
  UNIQUE (course_id, user_id)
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