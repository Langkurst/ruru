-- Ruru waiting list. One row per email address.
CREATE TABLE IF NOT EXISTS waitlist (
  email      TEXT PRIMARY KEY,
  headphones TEXT NOT NULL,
  q_now      TEXT NOT NULL,
  q_want     TEXT NOT NULL,
  q_held     TEXT NOT NULL,
  q_budget   TEXT NOT NULL,
  q_more     TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS waitlist_created ON waitlist (created_at);
