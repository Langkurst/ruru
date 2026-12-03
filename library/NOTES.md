# EQ library: notes

A free, account-free library of shared equaliser profiles on Cloudflare's free tier: Pages Functions (API), D1 (storage),
Turnstile (is a person), and the site's own pages. Uploads are published at once after the automatic checks (section 10); the owner removes or restores by hand.

## 1. What Cloudflare allows on the free tier (read 2 December 2026)

| Thing | Free limit | Source |
|---|---|---|
| Pages Functions requests | 100,000 a day, shared with Workers (resets 00:00 UTC) | https://developers.cloudflare.com/pages/functions/pricing/ |
| Worker CPU per request | 10 ms (waiting on `fetch` or D1 does not count); 50 subrequests; 64 MiB size | https://developers.cloudflare.com/workers/platform/limits/ |
| D1 databases | 10 per account; 500 MB each; 5 GB per account | https://developers.cloudflare.com/d1/platform/limits/ |
| D1 queries | 50 per invocation (a `batch()` counts as one); 100 bound parameters per query | same page |
| D1 rows | 5 million read and 100,000 written a day (resets 00:00 UTC); past that, queries fail until the reset | https://developers.cloudflare.com/d1/platform/pricing/ |
| Turnstile | 20 widgets, unlimited verifications, 10 hostnames per widget | https://developers.cloudflare.com/turnstile/plans/ |
| Turnstile test keys | site key `1x00000000000000000000AA` (always passes), secret `1x0000000000000000000000000000000AA` (always passes); `2x...` always fails | https://developers.cloudflare.com/turnstile/troubleshooting/testing/ |

Not confirmed this session: the number of free Access seats (the pricing page I tried returned 404). It was 50 users when I last knew it; check
the Zero Trust dashboard if it matters.

What this means for the design:

- The 10 ms CPU limit is the one to respect. The safety check (up to 20 bands, 2,048 frequencies) takes about 1.5 ms; the test
  "the safety check is quick enough for a 10 ms Worker" fails if it ever goes over 8 ms in Node. The trig for each frequency is done once, not once per band.
- Every `/api/*` request, including reads, is a Functions request, so 100,000 a day is the real ceiling. Reads send `Cache-Control: public, max-age=60`
  (5 minutes for the maker tree) and an ETag, so browsers send `If-None-Match` and get an empty 304.
- D1 writes: a vote is about 3 row writes (vote row, counter, rate row); a submit about 3. Even 20,000 votes a day is well under 100,000.
  The rate-limit table deletes expired rows only when a new counter starts, so it costs no extra writes in the normal case.
- Keyset paging (not OFFSET), so a deep page does not read thousands of rows.

## 2. Can Cloudflare Access protect `/admin` on `ruru-app.pages.dev`? No, not just that path

- https://developers.cloudflare.com/pages/configuration/preview-deployments/ says the Access policy button "will only protect your preview
  deployments" and not the `*.pages.dev` domain or a custom domain.
- https://developers.cloudflare.com/pages/platform/known-issues/ ("Enable Access on your `*.pages.dev` domain") shows how to widen the
  Pages-made Access application to the production hostname: delete the wildcard from its subdomain. That puts `ruru-app.pages.dev` as a
  whole behind a login. That would lock out every visitor of the public site and API, so it is no use here.
- https://developers.cloudflare.com/cloudflare-one/access-controls/applications/http-apps/self-hosted-public-app/ says a self-hosted
  application's domain "must belong to an active zone in your Cloudflare account". `pages.dev` is not in the owner's account, so a path-only
  application (`ruru-app.pages.dev/admin*`) cannot be made by hand. (Not tried in the dashboard: I have no Zero Trust access from the command line.)

So `/admin` is protected by a long random token (below). If the site later gets a custom domain on a zone in the owner's account, Access on
`that-domain/admin*` plus `/api/admin/*` is a 3-minute add-on: Zero Trust, Access, Applications, Add, Self-hosted, two paths, an Allow policy for the
owner's email. The token check stays on as a second lock (the Access JWT is not read by the code).

## 3. The one-off setup the owner does

Everything below is a copy-and-paste. The D1 database `ruru-library` already exists in the account (id in `wrangler.toml`; an id is not a secret).

```
# 1. The tables (once, and again after any new file in library/migrations)
npx wrangler@4 d1 migrations apply ruru-library --remote

# 2. Two long random secrets. Make each one, paste it when asked.
node -e "console.log(require('crypto').randomBytes(32).toString('base64url'))"
npx wrangler@4 pages secret put LIBRARY_SECRET --project-name ruru-app     # scrambles install ids and the rate-limit keys
npx wrangler@4 pages secret put ADMIN_TOKEN    --project-name ruru-app     # the password for /admin (keep it in a password manager)

# 3. Turnstile: dashboard > Turnstile > Add widget. Hostname ruru-app.pages.dev, mode Managed.
#    Put the secret key in as a secret, and the (public) site key into wrangler.toml, TURNSTILE_SITEKEY.
npx wrangler@4 pages secret put TURNSTILE_SECRET --project-name ruru-app

# 4. The AutoEq profiles, when library/seed/autoeq.json exists
node library/seed/import.mjs library/seed/autoeq.json --out library/seed/autoeq.sql
npx wrangler@4 d1 execute ruru-library --remote --file library/seed/autoeq.sql

# 5. Deploy as always
npx --yes wrangler@4 pages deploy site --project-name ruru-app --branch main
```

Notes: until `LIBRARY_SECRET` and `TURNSTILE_SECRET` are set, voting and sharing answer 503 "not set up" rather than running unprotected; until `ADMIN_TOKEN`
(32 or more characters) is set, `/admin` answers 503. The test site key in `wrangler.toml` accepts anything, so replace it before the first
real submissions. To rotate a secret, run its `put` again; changing `LIBRARY_SECRET` makes everyone's old votes count again (the hashes no longer match), so
only do it if it leaked. After the first deploy, sign in at `https://ruru-app.pages.dev/admin/` once on the phone: the token is kept in that browser.
Ten wrong tokens in an hour lock that visitor out for the rest of the hour.

## 4. The contract (the first version; section 10 lists what version 2 changed)

- `GET /api/library?maker=&model=&generation=&q=&sort=votes|new&limit=&cursor=` gives `{"profiles":[{id,title,maker,model,generation,note,votes,source,credit,code,createdAt}],"next":cursor|null}`.
  Approved only. `createdAt` is an ISO 8601 string. `limit` 1 to 50 (default 24). Filters are case-insensitive exact matches; `q` is words that must each
  appear in title, maker, model, generation or credit. `Cache-Control: public, max-age=60` and an ETag (304 on a match).
- `GET /api/library/makers` gives `{"makers":[{maker,count,models:[{model,count,generations:[...]}]}]}`, cached 5 minutes.
- `GET /api/config` gives `{"turnstileSiteKey"}`. (Added: the share page needs the public key without a rebuild.)
- `POST /api/vote {id, install}` gives `{votes, counted}` (`counted` is false for a repeat). `install` is 16 to 64 characters of `A-Za-z0-9_-`.
  Stored: `HMAC-SHA256(install, key derived from LIBRARY_SECRET)`; one row per (profile, hash).
- `POST /api/submit {title,maker,model,generation,note,code,turnstile}` gives 201 `{"status":"pending"}`. The server re-writes the stored code from the
  checked profile (so no extra keys ride along) and puts the title, maker and model into it. Errors are `{error, message}` with a stable `error` code.
- `GET /api/admin/list?status=pending|approved|rejected` and `POST /api/admin/decide {id, action:"approve"|"reject"}`, header `X-Admin-Token`.

Rules as built: titles at most 80 characters, notes 300, maker, model and generation 60; control, invisible and direction-changing characters are removed and
spaces collapsed; a small whole-word profanity list (look-alike digits folded); no links or web addresses (spam); a curve must be a Pro EQ curve with
at least one band on (the headphones' own bass, mid and treble values are refused: Ruru's Pro EQ is what the library is for). Not at the
same curve twice (409). At most 200 profiles pending at once (503 `busy`). JSON bodies only, 24 KB cap, and a browser page on another origin gets 403.

**Safety rule** (submit, seed import, and the page checks it again before it lets you press Submit): every band within -12..+12 dB (also what
the validator range-checks), and the highest point of the summed curve after the preamp at most 0 dB. "Highest point" is the maximum over 2,048 log-spaced
frequencies plus every band's own centre (4,096 in the seed import), with 0.05 dB of slack because a preamp is written to 0.1 dB. The Kotlin
`ProEq.autoPreampDb` uses 4,096 points and rounds up with 0.01 dB of margin, so everything the app writes passes.

The validator is `library/src/eqcore.mjs`, a port of `EqProfileCodec.parse` (version 1, at most 20 bands, ranges, 16 KB, strict base64url and UTF-8)
and of `Biquad`. `site-src/build.mjs` copies it to `site/eq/eqcore.js` (and `--check` fails if the copy is stale), so the server, the share page and the
tests run one file. The tests in `library/tests/eqcore.test.mjs` follow `EqProfileTest.kt` case by case, including its literal "Café" code.

## 5. Privacy as built

Stored: the profile fields; a vote count; per vote a hash of the install id; rate-limit counters keyed by `HMAC(secret, day | bucket | window | IP)`, deleted after
their window. Version 2 adds: the optional nickname and tags (public, typed by the person), `owner` (a one-way tag made from the owner key; the key is never stored), per report a hash of the install id and the reason, and the per-day vote counters. Not stored: IP addresses, user agents, accounts, emails. The error handler logs a short message with nothing from the request. The IP
header is read in memory only to make the counter key. Turnstile's `siteverify` is called without `remoteip`. The test "no raw IP address, install
id or user agent is stored anywhere" dumps every table after a submit, an approval and a vote and searches for them. The privacy section of the home page
(all 11 languages) lists this.

Known, accepted: the install hash is the same across profiles (so the site can tell one install voted for two profiles; it cannot tell who the install is), and the
install id lives in the visitor's localStorage, so clearing it lets them vote again. That is "one vote per hashed install", not one per person.

## 6. Files

```
functions/api/[[path]].js      the only Function: calls route() in library/src/api.mjs
library/src/api.mjs            all handlers, rate limit, admin check
library/src/eqcore.mjs         the validator, the safety rule, the curve maths, code writing
library/src/text.mjs, wordlist.mjs, crypto.mjs   free-text checks, the word-filter data, the owner tag and hashes
library/migrations/0001_init.sql, 0002_community_v2.sql
library/seed/import.mjs        AutoEq seed importer (format below)
library/tests/*.test.mjs       122 tests: node --test "library/tests/*.test.mjs"  (needs Node 24: it uses node:sqlite as a fake D1)
library/dev.vars.example       copy to .dev.vars for local runs (test Turnstile keys, dev-only secrets)
site-src/pages/*.html          eq.html, share.html and the shared header, footer, head
site/eq/{lib,eq,share}.js, eq.css, eqcore.js (built copy)   site/admin/ (English only, not indexed)
wrangler.toml                  D1 binding, TURNSTILE_SITEKEY
```

### Seed format: `library/seed/autoeq.json`

A JSON array of `{ "title": "Sony WH-1000XM5", "maker": "Sony", "model": "WH-1000XM5", "generation": "", "code": "RURU-EQ1:...", "credit": "AutoEq (oratory1990)" }`.
`title` at most 80 characters, `maker` and `model` 60, `generation` 60 or empty, `credit` 120 and required (it is what the card shows), `code` any valid code that passes the safety rule.
`node library/seed/import.mjs library/seed/autoeq.json --out library/seed/autoeq.sql` writes `INSERT OR IGNORE` statements (status approved, source `autoeq`, id
from the code's hash, so running it twice adds nothing) and lists every row it skipped and why; exit code 1 if any were skipped, but the SQL for the rest is still written.
`library/seed/*.sql` is git-ignored.

## 7. Local run, with what it printed (2 December 2026)

`.dev.vars` holds dev-only secrets and Turnstile's test secret. Then:

```
npx wrangler@4 d1 migrations apply ruru-library --local        # 0001_init.sql  ok
npx wrangler@4 pages dev site --port 8788                      # D1 binding local, secrets from .dev.vars, Turnstile test key
```

```
GET  /api/config                    200 {"turnstileSiteKey":"1x00000000000000000000AA"}   Cache-Control: public, max-age=300, ETag
POST /api/submit (good code)        201 {"status":"pending"}            (real call to Turnstile siteverify with the test secret)
POST /api/submit (peak +9 dB)       400 {"error":"bad_code","message":"That curve is louder than 0 dB after its preamp. ..."}
POST /api/submit (same code again)  409 {"error":"already_shared",...}
POST /api/submit (title "shit eq")  400 {"error":"not_allowed",...}
GET  /api/library (before approval) 200 {"profiles":[],"next":null}
GET  /api/admin/list (no token)     401
GET  /api/admin/list (token)        200 {"status":"pending","profiles":[{"id":"f2be4150c59c","title":"Warm bass",...}]}
POST /api/admin/decide approve      200 {"id":"f2be4150c59c","status":"approved"}
GET  /api/library                   200 Cache-Control: public, max-age=60, ETag, one profile;  If-None-Match gives 304
GET  /api/library/makers            200 {"makers":[{"maker":"Sony","count":1,"models":[{"model":"WH-1000XM5","count":1,"generations":[]}]}]}
POST /api/vote (install a)          200 {"votes":1,"counted":true}
POST /api/vote (install a again)    200 {"votes":1,"counted":false}
POST /api/vote (install b)          200 {"votes":2,"counted":true}
11 wrong admin tokens in a row      401 x9, then 429 x2; the right token is 429 as well until the hour is up
```

Headers on the pages: `/`, `/eq/` and `/admin/` carry the one strict CSP (`connect-src 'self' https://api.github.com`); `/eq/share/` and `/de/eq/share/` carry exactly one CSP, the one
that also allows `https://challenges.cloudflare.com` for scripts and frames (the `! Content-Security-Policy` line in `_headers` removes the general one first; checked with
`curl -I` on `wrangler pages dev`). `/admin/` adds `X-Robots-Tag: noindex, nofollow` and `Cache-Control: no-store`.

In the Browser pane: `/eq/` lists the card with its curve; `/eq/share#RURU-EQ1:...` kept the fragment through the redirect to `/eq/share/`, showed the curve and
"Loudest point after the preamp: -3.0 dB", loaded the Turnstile script under the CSP, and Submit gave "Thanks, it will appear once approved."; `/admin/` on a 375 px screen showed
the pending card with big Approve and Reject buttons; Approve moved it into the library. `/de/eq/` renders in German.

Seed import: `node library/seed/import.mjs sample.json --out seed.sql` accepted 1 and skipped 1 ("code refused: PEAK_ABOVE_ZERO (peak 9.00 dB)"); `wrangler d1 execute --local --file seed.sql`
twice left one row; `GET /api/library?q=quietcomfort` returned it with `source: "autoeq"` and its credit.

## 8. Checks that fail without the fix

`library/tests` were each broken on purpose once and failed as they should: `INSERT OR IGNORE INTO votes` to a plain insert (1 failed), the peak check removed (4 failed),
the rate-limit check removed (4 failed). `node site-src/test.mjs` runs the library tests too, and `node site-src/build.mjs --check` covers the built pages and `site/eq/eqcore.js`.

## 9. Not done, or not checked

- Not deployed, nothing pushed. No real Turnstile widget (the test keys only), so the real widget's look and the hostname check were not seen.
- Access on a path of `pages.dev` was read about, not tried in the dashboard.
- The real D1 (remote) was created and left empty; migrations were applied to the local copy only.
- The app does not call the library yet, and `ruru://eq/import?code=` is the link the cards use: the app side (the URL handler) is another builder's job. Until it exists,
  Copy code and Download work and Open in Ruru does nothing on a machine without the handler.
- Translations of the 76 new strings into ten languages were written by me without a native read. Worth a look before release.
- Reads are cached at the edge only if `caches.default` honours the response on `pages.dev` (section 10); that was not seen live.
- A strict reading of "peak at most 0 dB" allows 0.05 dB over (the slack above). Say if it should be exactly 0.

## 10. Community version 2 (auto-publish, names, tags, versions, reports, trending)

Built on branch `library-v2-server`; nothing deployed. Migration `0002_community_v2.sql` must be applied first (below).

**Publishing.** A submission that passes the checks (Turnstile, safety rule, word filter, no links, not a repeat curve) is `approved` at once with `decided_at` set and answers
201 `{"status":"approved","id":"..."}`. With the variable `LIBRARY_HOLD` set to `1` (or `true`) in the Pages settings, uploads wait as `pending` again (answer `{"status":"pending","id":"..."}`),
the 200-pending cap applies, and the admin approves by hand: that is the switch to throw if the library is abused. Statuses: approved, hidden (reports), rejected, pending (hold only).

**Endpoints added or changed** (all errors are `{error, message}`):

- `GET /api/library`: `sort=top|trending|new|week` (`votes` is still accepted and means top, so old apps keep working), `tag=`, `owner=` (the 32-hex tag), `ids=a,b,c` (up to 50, approved only, any order).
  Every profile now also carries `name, tags[], version, versions, updatedAt, owner`; the old fields are untouched.
- `GET /api/versions?id=`: every version of an approved profile. AutoEq rows answer with themselves as version 1.
- `POST /api/unvote {id, install}`: takes your vote back, and clears the once-a-day marks so the vote can be made again.
- `POST /api/report {id, install, reason: name|sound|spam}`: always `{ok:true}` (it never says whether it counted). Three distinct reporters hide a community profile; after the owner restores it,
  five further ones are needed. AutoEq rows cannot be hidden by reports. Reporters are hashed (HMAC of the install id), one report per install and per address a day, 30 reports a day per address.
- `POST /api/submit` also takes `name` (32 characters, the same word filter; refusal: "Please choose another name."), `tags` (up to 3 of bass, neutral, warm, bright, vocals, gaming, films, podcasts) and `ownerKey`
  (43 characters, base64url). 5 a day per address and 5 a day per owner.
- `POST /api/mine/edit | version | delete` with `{id, ownerKey, ...}`: a wrong key and no such profile give the same 404. A new version needs a passing curve (10 versions a day per owner, at most 50 per profile);
  the stored curve is the newest version and old versions stay readable. A rejected profile cannot be edited, but its owner can delete it. New versions are not held under `LIBRARY_HOLD`; the unique-curve rule covers only each profile's current version.
- Admin: `GET /api/admin/list?status=pending|approved|hidden|rejected` adds `reports: {open, total, reasons}` per profile; `decide` takes approve, reject, restore (hidden only, else 409) and delete.
  Approving or restoring marks the open reports as looked at. `/admin/` has a Hidden tab with Restore, Remove and Delete for good.

**The owner key.** The app or browser makes 32 random bytes once and keeps them (the website in `localStorage` as `ruru-owner-key`; the app hands it over as `&k=<key>` after the code in the share page's `#`, which the page
reads once and then clears with `history.replaceState`). The server stores only `owner = first 32 hex of SHA-256("ruru-owner-v1:" + key)` and compares with a constant-time check. The key itself is never stored or logged.
Test vector: the key `A` repeated 43 times gives the owner tag `6312a15e4c9a121713378c308e766213`. The tag is public on the profile (so "all by this uploader" works) but cannot be turned back into the key.

**Trending, kept cheap.** The free tier gives 10 ms of CPU a request and 5 million rows read and 100,000 written a day. Options: (a) count recent votes with a join on the `votes` table on every request: reads grow with every vote ever cast;
(b) a hot score written back on every vote: an extra write per vote and a score that goes stale; (c) a small table `vote_days (profile_id, day, n)`: one upsert per counted vote, and a week is a sum over at most 8 rows per profile.
Chosen: (c). Trending and This week order by the last seven days' votes, then total votes, then newest, then id, and then (in the same request) fill with profiles that had no vote that week in Top order, so a young library still lists everything. The cursor is
`[1,week,votes,created,id]` in the first part and `[2,votes,created,id]` in the second, so paging neither repeats nor skips. Days older than 8 are deleted in the vote's own batch. A test shows that a list request never reads the `votes` table.
Not measured: real CPU time on Cloudflare (only the shape of the queries was checked).

**Optional edge cache.** `front()` in api.mjs puts `caches.default` in front of the GET list, makers and versions answers (key: the URL; only 200s are stored). When a cached copy exists the request costs no D1 reads. It does not change what any answer says,
a cache failure falls back to the database, and the tests inject a fake cache. **Not verified live:** I could not tell whether Pages Functions on `*.pages.dev` keep `caches.default` entries between requests (they do on Workers with a custom domain).
If they do not, nothing is lost: the browser's ETag and `max-age=60` still apply. Remove `front()` if it ever misbehaves.

**Word filter.** The data is in `library/src/wordlist.mjs` (slurs, profanity, sexual and hate words, phrases, threat verbs and groups). `text.mjs` reads each text several ways: symbols and digits as separators; leet (1 as i, and as l);
a star as any vowel; accents, full-width and Cyrillic or Greek look-alikes folded; invisible characters removed. It then looks for whole words (repeated letters allowed), distinctive words hidden inside one run-together word, spread-out letters (`f.u.c.k`, `f u c k`),
phrases (`sieg heil`), threats (`kill all the ...`) and the codes 1488 and 14/88. Real words that hold a refused one (Scunthorpe, Essex, cocktail, Dickens, snigger) pass; `wordfilter.test.mjs` holds about 150 of them plus every title in the seed. Known limits: a word split in two across ordinary words ("sh it"),
spellings that only sound like a word, and other languages. A few words were left off the list because they would refuse honest titles (cracker, prick, slag, lynch, trans, and others).

**Rate limits** (per day unless noted, keyed on an HMAC of the address prefix or the owner tag, so nothing readable is stored): vote, unvote and mine/* 60; report 30; submit 5 per address and 5 per owner; versions 10 per owner; edit 30 per owner; delete 20 per owner; wrong admin token 10 an hour.

**Applying migration 0002 to the live database (not done; the owner does it).** SQLite cannot change a CHECK constraint, so the file rebuilds `profiles` inside the migration: it sets the votes aside, drops them, rebuilds the table with the new columns and
the same ids, restores the votes and recreates the indexes. Dropping `profiles` with votes still in place would delete them through ON DELETE CASCADE, which is why the votes are moved first. Back up first, then apply:

```
npx wrangler@4 d1 export ruru-library --remote --output backup.sql
npx wrangler@4 d1 migrations apply ruru-library --remote
```

Checked: on the fake D1 with 4 profiles in every status, 5 votes and a rate row (nothing lost; ids, counters, indexes and the unique curve rule intact; foreign keys on), and on a local Miniflare D1 with wrangler 4.170.0 (0001, rows added, then 0002: 2 profiles, 3 votes, 2 versions and the rate row intact).
Not checked: the remote database itself. An old app keeps working: the old fields are unchanged, `sort=votes` still works, and the seed import's statements still run on the new table.

## 11. What the v2 tests prove, and what they do not

`community.test.mjs` (the owner-tag vector, auto-publish, HOLD, validation, rate limits, old-app compatibility, week and trending ordering and paging, query cost, vote_days pruning, tag, owner and ids filters, the cache, versions, mine/*, unvote, reports, restore, admin, privacy),
`migration.test.mjs` (0002 on existing data), `wordfilter.test.mjs` (clean words must pass, evasions must be caught). The privacy test also searches every table for a raw owner key.
Not covered: the real Cloudflare runtime, the real Turnstile, `caches.default` on `pages.dev`, and the Kotlin app side of the contract (another builder's job).
