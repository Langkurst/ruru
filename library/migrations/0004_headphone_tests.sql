-- Results of "Test my headphones". One row per person and model; a newer result from the same person replaces the older one.
-- tester is HMAC(model | random id the app made up once): the id itself is never kept, and one person's rows for two models don't share a code.
-- day is a day number, never a time.
CREATE TABLE IF NOT EXISTS headphone_models (
  key        TEXT PRIMARY KEY,                       -- "sony:wh1000xm5"
  maker      TEXT NOT NULL,
  model      TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'new' CHECK (status IN ('live', 'new', 'blocked')),
  shown      TEXT NOT NULL DEFAULT '' CHECK (shown IN ('', 'reads', 'works', 'mixed')), -- what the owner has agreed the public list may say
  testers    INTEGER NOT NULL DEFAULT 0,             -- everything from here down is counted again from headphone_tests on each change
  answered   INTEGER NOT NULL DEFAULT 0,
  tried      INTEGER NOT NULL DEFAULT 0,
  worked     INTEGER NOT NULL DEFAULT 0,
  parts      TEXT NOT NULL DEFAULT '{}',
  systems    TEXT NOT NULL DEFAULT '{}',
  updated_day INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS headphone_models_live ON headphone_models (status, testers);

CREATE TABLE IF NOT EXISTS headphone_tests (
  id         TEXT PRIMARY KEY,
  model_key  TEXT NOT NULL,
  tester     TEXT NOT NULL,
  system     TEXT NOT NULL,
  app        TEXT NOT NULL,
  firmware   TEXT NOT NULL DEFAULT '',
  reads      INTEGER NOT NULL,
  answered   INTEGER NOT NULL,
  works      TEXT NOT NULL,                          -- JSON list of part names
  missing    TEXT NOT NULL,
  tries      TEXT NOT NULL,                          -- JSON list of {what, heard, back}
  look_ok    INTEGER NOT NULL,                       -- 1 when the headphones answered
  guided     TEXT NOT NULL DEFAULT '' CHECK (guided IN ('', 'yes', 'no')),
  flag       TEXT NOT NULL DEFAULT '',               -- why the owner should look: '', 'new', 'not_back', 'differs'
  day        INTEGER NOT NULL,
  UNIQUE (model_key, tester)
);
CREATE INDEX IF NOT EXISTS headphone_tests_day ON headphone_tests (day);
CREATE INDEX IF NOT EXISTS headphone_tests_flag ON headphone_tests (flag, day) WHERE flag <> '';
