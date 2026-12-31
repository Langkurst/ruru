-- A waiting list the site can't read. No email address, name, answer, IP address or exact time is stored in the open.
CREATE TABLE IF NOT EXISTS sealed_list (
  id   TEXT PRIMARY KEY,      -- random; used to delete one person
  list TEXT NOT NULL,         -- which project
  tag  TEXT NOT NULL,         -- scrambled with the site's secret; only spots the same address joining twice
  box  TEXT NOT NULL,         -- the locked sign-up (age, base64)
  day  INTEGER NOT NULL,      -- days since 1970, never the time
  UNIQUE (list, tag)
);
CREATE INDEX IF NOT EXISTS sealed_list_day ON sealed_list (list, day);
-- Counts tries from one connection for one day. The address is scrambled and the row goes when the next day's first sign-up arrives.
CREATE TABLE IF NOT EXISTS sealed_hits (who TEXT PRIMARY KEY, day INTEGER NOT NULL, count INTEGER NOT NULL);
