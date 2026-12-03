-- Library v2: uploader name, tags, owner tag, versions, reports, the "hidden" status, and what the Trending, This week and tag lists
-- need to be cheap (a per-profile trend count, a day column, and the tag rows carrying the sort keys).
--
-- SQLite cannot change a CHECK constraint, so the profiles table is rebuilt (every row, id and index kept; the votes
-- table is set aside and put back so the ON DELETE CASCADE of the old table cannot delete any votes while profiles is
-- dropped). Nothing in this file reads or writes anything outside the library tables. Safe to run on a database that
-- already has rows: tests/migration.test.mjs does exactly that.

-- 1. Set the votes aside (a copy, not a move: they go back below) and drop the table that points at profiles.
CREATE TABLE votes_keep AS SELECT profile_id, voter_hash, created_at FROM votes;
DROP TABLE votes;

-- 2. The new profiles table. New columns: name (uploader's nickname, '' when none), tags (comma list of slugs, '' when none),
--    owner (public owner tag, '' for AutoEq rows and for uploads made without an owner key), version and versions (latest and
--    how many), updated_at (when the latest version was added), restored (1 after the site owner restored it from hidden),
--    trend (votes in the last seven days as of trend_day, see vote_days below) and cday (the day the profile was shared, for This week).
CREATE TABLE profiles_v2 (
  id          TEXT PRIMARY KEY,
  title       TEXT NOT NULL,
  maker       TEXT NOT NULL,
  model       TEXT NOT NULL,
  generation  TEXT NOT NULL DEFAULT '',
  note        TEXT NOT NULL DEFAULT '',
  code        TEXT NOT NULL,
  code_hash   TEXT NOT NULL,
  source      TEXT NOT NULL CHECK (source IN ('autoeq', 'community')),
  credit      TEXT NOT NULL DEFAULT '',
  status      TEXT NOT NULL CHECK (status IN ('pending', 'approved', 'hidden', 'rejected')),
  votes       INTEGER NOT NULL DEFAULT 0,
  created_at  INTEGER NOT NULL,
  decided_at  INTEGER,
  name        TEXT NOT NULL DEFAULT '',
  tags        TEXT NOT NULL DEFAULT '',
  owner       TEXT NOT NULL DEFAULT '',
  version     INTEGER NOT NULL DEFAULT 1,
  versions    INTEGER NOT NULL DEFAULT 1,
  updated_at  INTEGER NOT NULL DEFAULT 0,
  restored    INTEGER NOT NULL DEFAULT 0,
  trend       INTEGER NOT NULL DEFAULT 0,
  trend_day   INTEGER NOT NULL DEFAULT 0,
  cday        INTEGER GENERATED ALWAYS AS (created_at / 86400) VIRTUAL
);

INSERT INTO profiles_v2 (id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at,
                         name, tags, owner, version, versions, updated_at, restored)
SELECT id, title, maker, model, generation, note, code, code_hash, source, credit, status, votes, created_at, decided_at,
       '', '', '', 1, 1, created_at, 0
FROM profiles;

DROP TABLE profiles;
ALTER TABLE profiles_v2 RENAME TO profiles;

CREATE UNIQUE INDEX profiles_code_hash ON profiles (code_hash) WHERE status <> 'rejected';
CREATE INDEX profiles_by_votes ON profiles (status, votes DESC, created_at DESC, id DESC);
CREATE INDEX profiles_by_new   ON profiles (status, created_at DESC, id DESC);
CREATE INDEX profiles_by_model ON profiles (status, maker, model, generation);
CREATE INDEX profiles_by_owner ON profiles (owner, created_at DESC);
CREATE INDEX profiles_by_trend ON profiles (status, trend DESC, votes DESC, created_at DESC, id DESC);
CREATE INDEX profiles_by_cday  ON profiles (status, cday, votes DESC, created_at DESC, id DESC);

-- 3. The votes go back.
CREATE TABLE votes (
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  voter_hash  TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (profile_id, voter_hash)
) WITHOUT ROWID;
INSERT INTO votes (profile_id, voter_hash, created_at) SELECT profile_id, voter_hash, created_at FROM votes_keep;
DROP TABLE votes_keep;

-- 4. Versions: profiles.code is always the latest; every version, the first included, is kept here.
CREATE TABLE profile_versions (
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  version     INTEGER NOT NULL,
  code        TEXT NOT NULL,
  code_hash   TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (profile_id, version)
) WITHOUT ROWID;
INSERT INTO profile_versions (profile_id, version, code, code_hash, created_at) SELECT id, 1, code, code_hash, created_at FROM profiles;

-- 5. Tags, one row per profile and tag, for the tag filter (profiles.tags is the same list for showing). Each row carries a copy of
--    the profile's sort keys (votes, trend, created_at), so a tag list reads its page straight from an index and never the whole tag.
CREATE TABLE profile_tags (
  tag         TEXT NOT NULL,
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  votes       INTEGER NOT NULL DEFAULT 0,
  trend       INTEGER NOT NULL DEFAULT 0,
  created_at  INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (tag, profile_id)
) WITHOUT ROWID;
CREATE INDEX profile_tags_top   ON profile_tags (tag, votes DESC, created_at DESC, profile_id DESC);
CREATE INDEX profile_tags_trend ON profile_tags (tag, trend DESC, votes DESC, created_at DESC, profile_id DESC);
CREATE INDEX profile_tags_new   ON profile_tags (tag, created_at DESC, profile_id DESC);
CREATE INDEX profile_tags_by_profile ON profile_tags (profile_id);

-- 6. Reports: one per hashed install and profile. reviewed = 1 once the site owner has looked (restore); only unreviewed reports count.
CREATE TABLE reports (
  profile_id    TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  reporter_hash TEXT NOT NULL,
  reason        TEXT NOT NULL CHECK (reason IN ('name', 'sound', 'spam')),
  created_at    INTEGER NOT NULL,
  reviewed      INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (profile_id, reporter_hash)
) WITHOUT ROWID;

-- 7. Votes per profile per day, kept for about a week: profiles.trend is the sum of the last seven days of these rows.
CREATE TABLE vote_days (
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  day         INTEGER NOT NULL,                      -- seconds since 1970 divided by 86400
  n           INTEGER NOT NULL,
  PRIMARY KEY (profile_id, day)
) WITHOUT ROWID;
CREATE INDEX vote_days_by_day ON vote_days (day);
INSERT INTO vote_days (profile_id, day, n)
SELECT profile_id, created_at / 86400, COUNT(*) FROM votes
WHERE created_at >= CAST(strftime('%s', 'now') AS INTEGER) - 8 * 86400
GROUP BY profile_id, created_at / 86400;

-- 8. The trend of every profile as of today (a vote or unvote recomputes it; the first Trending read of each day rolls the rest).
UPDATE profiles SET trend_day = CAST(strftime('%s', 'now') AS INTEGER) / 86400,
  trend = COALESCE((SELECT SUM(n) FROM vote_days d WHERE d.profile_id = profiles.id AND d.day >= CAST(strftime('%s', 'now') AS INTEGER) / 86400 - 6), 0);
