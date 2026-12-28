-- Library community: optional accounts (sign in with an emailed code), votes up and down by account, comments with votes and
-- reports. Nothing here changes an existing table, so every earlier row, id and vote is untouched. The API only reads or writes
-- these tables when the LIBRARY_COMMUNITY switch is on, so this file can be applied before or after the code that uses it.
--
-- What is stored about a person: a random account id, a name they chose, an optional owl look, when they joined, and a hash of
-- their email address (an HMAC with the library's secret). The address itself is never stored, and neither is the code that was
-- emailed (only its hash, for 15 minutes). Sessions hold only the hash of a random token.

CREATE TABLE accounts (
  id          TEXT PRIMARY KEY,                       -- 12 random hex characters
  email_hash  TEXT NOT NULL UNIQUE,
  name        TEXT UNIQUE COLLATE NOCASE,             -- null until the person picks one
  avatar      TEXT NOT NULL DEFAULT '',               -- the owl look, a short code the API checks
  created_at  INTEGER NOT NULL,
  banned      INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE login_codes (
  email_hash  TEXT PRIMARY KEY,                       -- one live code per address
  code_hash   TEXT NOT NULL,
  expires_at  INTEGER NOT NULL,
  tries       INTEGER NOT NULL DEFAULT 0
) WITHOUT ROWID;

CREATE TABLE sessions (
  token_hash  TEXT PRIMARY KEY,
  account_id  TEXT NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
  created_at  INTEGER NOT NULL,
  expires_at  INTEGER NOT NULL
) WITHOUT ROWID;
CREATE INDEX sessions_by_account ON sessions (account_id);

-- One up or down vote per account per profile (value 1 or -1). The profile's votes column holds the net score.
CREATE TABLE account_votes (
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  account_id  TEXT NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
  value       INTEGER NOT NULL CHECK (value IN (-1, 1)),
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (profile_id, account_id)
) WITHOUT ROWID;

CREATE TABLE comments (
  id          TEXT PRIMARY KEY,
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  account_id  TEXT NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
  parent_id   TEXT,                                   -- a top-level comment's id; replies go one level deep
  body        TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  score       INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'visible' CHECK (status IN ('visible', 'hidden', 'removed'))
);
CREATE INDEX comments_by_profile_best ON comments (profile_id, parent_id, score DESC, created_at DESC, id DESC);
CREATE INDEX comments_by_profile_new  ON comments (profile_id, parent_id, created_at DESC, id DESC);
CREATE INDEX comments_by_parent       ON comments (parent_id, created_at, id);
CREATE INDEX comments_by_account      ON comments (account_id);
CREATE INDEX comments_by_status       ON comments (status, created_at DESC);

CREATE TABLE comment_votes (
  comment_id  TEXT NOT NULL REFERENCES comments (id) ON DELETE CASCADE,
  account_id  TEXT NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
  value       INTEGER NOT NULL CHECK (value IN (-1, 1)),
  PRIMARY KEY (comment_id, account_id)
) WITHOUT ROWID;

CREATE TABLE comment_reports (
  comment_id  TEXT NOT NULL REFERENCES comments (id) ON DELETE CASCADE,
  account_id  TEXT NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
  reason      TEXT NOT NULL CHECK (reason IN ('abuse', 'spam', 'off_topic')),
  created_at  INTEGER NOT NULL,
  reviewed    INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (comment_id, account_id)
) WITHOUT ROWID;
