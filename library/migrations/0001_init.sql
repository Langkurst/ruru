-- Ruru equaliser library. What is stored: the profile fields below, a hash of each voter's install id, and
-- short-lived hashed rate-limit counters. Never stored: IP addresses, accounts, emails, user agents.

CREATE TABLE profiles (
  id          TEXT PRIMARY KEY,                       -- 12 hex characters
  title       TEXT NOT NULL,                          -- at most 80 characters
  maker       TEXT NOT NULL,                          -- at most 60
  model       TEXT NOT NULL,                          -- at most 60
  generation  TEXT NOT NULL DEFAULT '',               -- at most 60, '' when it does not apply
  note        TEXT NOT NULL DEFAULT '',               -- at most 300
  code        TEXT NOT NULL,                          -- RURU-EQ1:..., always re-written by the server from the checked profile
  code_hash   TEXT NOT NULL,                          -- SHA-256 of the code: the same curve is not listed twice
  source      TEXT NOT NULL CHECK (source IN ('autoeq', 'community')),
  credit      TEXT NOT NULL DEFAULT '',               -- who made it, shown on the card
  status      TEXT NOT NULL CHECK (status IN ('pending', 'approved', 'rejected')),
  votes       INTEGER NOT NULL DEFAULT 0,
  created_at  INTEGER NOT NULL,                       -- seconds since 1970
  decided_at  INTEGER
);

CREATE UNIQUE INDEX profiles_code_hash ON profiles (code_hash) WHERE status <> 'rejected';
CREATE INDEX profiles_by_votes ON profiles (status, votes DESC, created_at DESC, id DESC);
CREATE INDEX profiles_by_new   ON profiles (status, created_at DESC, id DESC);
CREATE INDEX profiles_by_model ON profiles (status, maker, model, generation);

-- One row per hashed install and profile. voter_hash = HMAC-SHA256(install id, server secret): the id itself is never kept.
CREATE TABLE votes (
  profile_id  TEXT NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
  voter_hash  TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (profile_id, voter_hash)
) WITHOUT ROWID;

-- Rate limits. key = HMAC(secret, day | bucket | IP): the day is part of the key, so the same visitor
-- has a different key every day, and the address itself is never written. Expired rows are deleted.
CREATE TABLE rate_hits (
  key     TEXT PRIMARY KEY,
  expires_at  INTEGER NOT NULL,                       -- seconds since 1970; the row is deleted after this
  count   INTEGER NOT NULL
) WITHOUT ROWID;
CREATE INDEX rate_hits_expiry ON rate_hits (expires_at);
