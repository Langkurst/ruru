# Threat model: the shared EQ library and every way a profile reaches Ruru

Reviewed 2 December 2026 against main at 5928916 (library-web, library-seed and library-app merged). STRIDE for each way in, what
already stops it, and what is left. Findings carry an id (A1, V1, ...) used by the tests:

- `library/tests/security.test.mjs`: the API on a fake D1. Tests named `FINDING ...` were `todo` until fixed; all are regular tests now (see Status below).
- `library/tests/fuzz.test.mjs`: 12,000 inputs through the website and server reader and the library safety rule.
- `core/dsp/src/jvmTest/.../EqProfileFuzzTest.kt`: 14,000 inputs through the app reader, EqLinks, the AutoEq reader and EqSafety;
  `FINDING A1` is a regular test since the fix. With `RURU_FUZZ_CORPUS=<file>` set for both, the JS run writes its inputs and the Kotlin run
  compares the two readers.

Assets: the listener's hearing and speakers (a curve must never play above 0 dB), the honesty of the vote counts and the queue, the
owner's admin token, visitors' privacy (no IPs, user agents or install ids kept), and the free-tier quotas (100,000 Functions requests and
100,000 D1 row writes a day).

## 1. A `.ruru-eq` or AutoEq `.txt` file (opened with Ruru, shared to it, picked, or forwarded by a second desktop copy)

| | Threat | Control today | Left |
|---|---|---|---|
| S | A file claims to be from another maker or app version | Only shown as text; never trusted | none |
| T | A file in range on every number still plays loud | EqSafety lowers the preamp, eases boosts | **A1 blocker**: resonant shelves (Q above 0.707) with negative gain overshoot (one -12 dB, Q 10 shelf peaks near +17.5 dB; twenty of them +350 dB). EqSafety only eases positive gains and stops at the -30 dB preamp, so it hands on a curve at **+320.7 dB**. By code reading (not run on a device): Android plans DynamicsProcessing bands from that curve with a -30 dB input gain, so with the default limiter on, the 1 kHz region is driven into the -2 dB limiter (loud); Equalizer APO and PipeWire fall back to the headroom preamp (`desktopPreampDb`, about -321 dB), which keeps them at 0 dB |
| T | Readers disagree, so the app plays something the website refused | Both range-check every value | **D1 nit**: the app also reads `0x10`, `.5`, `5.`, `1_0`, `5f` as numbers (kotlinx keeps unquoted tokens; `toDoubleOrNull` takes Java float syntax); the website reads wrong `=` padding, two BOMs and nesting over 200 that the app refuses. Values stay in range either way |
| I | A content address from another app makes Ruru read its own files | Android reads only `content:` it was granted, has no provider of its own; desktop only `.ruru-eq`/`.txt`, 256 KB | none found |
| D | Huge, deeply nested or slow files | 16 KiB text cap, 256 KB file cap, kotlinx depth limit (clean exception at 201+), at most 20 bands kept | **P1 nit**: EqSafety runs on the UI thread and took up to 178 ms in the fuzz (30 ms warm worst case). iPhone reads the whole file before the 256 KB check (`RuruApp.swift:47`) |
| E | A file runs code or changes settings | Nothing is applied until Add; only Pro EQ state or the headphones' own three values (existing BMAP command) | none |

## 2. A `ruru://eq/import?code=...` link (any web page, message or app can open one)

| | Threat | Control today | Left |
|---|---|---|---|
| S/T | A hostile page links a loud curve; the person presses Add | "Add this profile?" card, EqSafety | **A1** (the link carries any code, not just library ones) |
| T | Other paths, encodings, `javascript:`, `file:`, extra values, very long links | `EqLinks.parseImportLink`: exact prefix, code characters only, 22,064-character cap; `%3A` the only escape | none (existing EqLinksTest plus fuzz) |
| E | Argument injection on Windows (`"%1"`) turning a link into `--switches` or a UNC path | Browsers escape quotes and spaces; an argument starting `ruru:` is only ever parsed as a link | low; not reproducible here |
| D | Many links at once | One card, replaced by the next | none |

## 3. Drag and drop (desktop window)

Same as 1 and 2: a dropped file goes through `DropRules` and `OpenedProfiles.readFile`; dropped text through `proposeLink`/`proposeShared`.
No extra threat found. Relative paths forwarded by a second copy are resolved in the first copy's folder (a usability bug, not a risk).

## 4. The API (`functions/api/[[path]].js`, which calls `library/src/api.mjs`)

| Endpoint | S | T | R | I | D | E |
|---|---|---|---|---|---|---|
| `GET /api/library`, `/makers`, `/config` | n/a | SQL: all values bound, LIKE escaped, LIMIT an integer; cursor shape checked (tests: hostile filters give 200/400) | n/a | approved rows only; no Vary-dependent data; no CORS | 100,000 Functions requests a day is the ceiling for everyone; 60 s / 300 s caching | none |
| `POST /api/vote` | install id is made up by the client: **V1 should-fix**, one IPv4 address gives 60 votes a day to one profile, and the key is the full IPv6 address, so one /64 gives unlimited votes (tests reproduce 60 and 300) | id and install shape checked | votes hashed with day-free HMAC, so an install's votes are linkable (pseudonymous) | IP never written (HMAC with daily key); install HMAC'd | **R1 should-fix**: the counter is written on every request, refused ones too (560 writes for 560 requests), so one address can spend D1's 100,000 daily writes | CSRF: JSON only, Origin checked, no CORS (tests) |
| `POST /api/submit` | Turnstile; **T1 should-fix**: siteverify `hostname` is not checked, so a test secret or another site's widget passes | every field cleaned (control, bidi, zero-width), length-capped; code re-written by the server; stored as text, written to pages with textContent (tests) | none kept, by design | as vote | 5 a day per address (same IPv6 gap as V1) and 200 pending: with IPv6 and paid Turnstile solving, the queue can be filled; **DUP nit**: the dedupe hash includes title, maker and model, so a curve can be queued again under a new title | n/a |
| `GET/POST /api/admin/*` | 32+ character token, constant-time compare, 10 wrong tries an hour per address; a weak token switches admin off | Origin checked on decide | none kept | no-store | wrong tries lock the owner out only from the same address | token never in URLs or logs |

Logging: only `e.message` (first 200 characters) of unexpected errors; no request data (test: nothing of IP, install id, user agent or
token appears in tables or logs). Cloudflare's own edge logs are outside the code.

## 5. The admin page (`site/admin/`)

S: token typed once, kept in `localStorage` with no expiry (`admin.js:12`). Anyone with script on `ruru-app.pages.dev` could read it, but
the whole origin has `script-src 'self'`, no inline script, and no HTML sinks (`innerHTML` and friends appear nowhere in `site/`). T/CSRF:
the token travels in a header, so another site cannot use it. Clickjacking: `frame-ancestors 'none'`. Nit: prefer `sessionStorage`, or
Cloudflare Access once there is a custom domain.

## 6. The share page (`site/eq/share/`)

The code comes from the `#` (never sent), is decoded with `decodeURIComponent` in a try, put into a textarea's value and checked with the
server's own rules; titles, notes and makers are only ever set as `textContent` or `value`. CSP adds only `challenges.cloudflare.com`.
Turnstile's script loads once a valid code is shown (before Submit): Cloudflare sees the visit, not the code. Nit: PRIVACY.md says
nothing leaves the browser until Submit.

## 7. The app's network (Browse and Upvote)

Only after a press (NetworkGuardTest, LibraryModel). Android refuses redirects. **N1 nit**: the desktop transport follows up to six
https redirects to any host for GET (`UpdateHttp.kt:194`), and iPhone's NSURLSession follows redirects, re-sending the vote body on a
307/308, before the `finalHost` check (`LibraryTransport.ios.kt:80`); the interface says a redirect is a failure. The install id comes
from `kotlin.random.Random` (`Library.kt:363`), not a secure generator.

## Status: every finding fixed (2 December 2026)

Each `FINDING` test is now a regular test that fails on the code reviewed above and passes on the fix.

| Id | Fix | Guarded by |
|---|---|---|
| A1 | `EqSafety` (Kotlin) and `safeCurve` (eqcore.mjs) are one rule: the true peak of the combined response on a fixed 1,024-point grid, at every band's centre, with the four highest bumps refined; the preamp is lowered, and past -30 dB every gain (cuts too) is scaled towards 0; a curve that still cannot be held is refused (the app shows "outside what the equaliser allows" and changes nothing). Android's planner runs the same rule before DynamicsProcessing: at most +12 dB with the limiter on (what it is tuned for), 0 dB with it off | `FINDING A1` in EqProfileFuzzTest, EqSafetyTest, EqRunPolicyTest, `library/tests/safety.test.mjs` and EqSafetyFixturesTest on the shared `library/tests/fixtures/eq-safety.json` (57 curves, both languages, same preamp and gains to the bit) |
| P1 | No easing loop: at most 18 sweeps of 1,024 points. Worst legal curves 1.3 to 1.6 ms warm (was 27 ms warm, 188 ms cold); slowest in the fuzz 3.7 ms. Stays on the calling thread | the worst-case test asserts under 30 ms |
| V1 | Rate limits keyed on the address prefix (IPv4 whole, IPv6 /64, IPv4-in-IPv6 as IPv4); one vote per prefix per profile per day as well as one per hashed install | `FINDING V1` (both), `address prefixes`, `submit allowance is per /64 too` |
| R1 | The counter is read first and only written under the limit; a vote that does not count writes only its counter | `FINDING R1` counts writes |
| T1 | `success` and `hostname` equal to the request's host; a Cloudflare test secret answers 503 except on a local test server | `FINDING T1` |
| D1 | The app reads only plain JSON (number grammar, bare words, raw control characters, 32 levels, ASCII version digits); the website reads padding, byte order marks, whitespace and nesting the way the app does | differential: 12,030 of 12,030 inputs agree, 0 read to different values (was 360 disagreements); parity tests in EqProfileTest and eqcore.test.mjs |
| DUP | `code_hash` is SHA-256 of the curve alone (`curveJson`), also in the seed import. The live database is still empty, so nothing needs re-hashing | `FINDING DUP` |
| N1 | Desktop: `JdkUpdateHttp(followRedirects = false)` for the library (the updater still follows https redirects). iPhone: a session delegate answers every redirect with "do not follow" | RedirectTest |
| Nits | Install id from `SecureRandom` / `SecRandomCopyBytes`; iPhone checks the file size and reads at most 256 KB + 1 byte; admin token in `sessionStorage` (an old `localStorage` copy is removed); Turnstile loads only when Submit is pressed (PRIVACY.md says so); `site-src/test.mjs` reads `_headers` with either line ending | RedirectTest (source checks), `node site-src/test.mjs` |

Not checked here: the Swift change compiles only on the Mac CI; nothing was deployed or run against the live database.

## 8. Community version 2: uploads go live at once (branch `library-v2-server`, written 3 December 2026)

What changed: a profile that passes the automatic checks is public immediately (no hand approval), people can add a nickname and tags, edit or add versions
of what they shared (proved by an owner key), take votes back, and report profiles. The checks that stand in for the old hand approval are the safety rule, the
word filter, the link filter, Turnstile, the per-address and per-owner limits, and reports. Throw the switch `LIBRARY_HOLD=1` to go back to hand approval.

| | Threat | Control today | Left |
|---|---|---|---|
| S | Someone claims another person's profile (edit, new version, delete) | `mine/*` needs the 43-character owner key; the server holds only `SHA-256("ruru-owner-v1:" + key)` cut to 32 hex and compares in constant time; wrong key, no key and no such profile are the same 404; 60 tries a day per address | The tag is public on every profile; it cannot be turned back into the key, but a leaked key (a shared screenshot of the share link `#...&k=`) hands over every upload of that owner. The share page clears the `#` as soon as it has read the key. No key recovery: a lost key means the uploads cannot be changed (the site owner can still delete) |
| T | A hateful, rude or spammy title, nickname or note is public at once | Word filter on title, maker, model, generation, note and name (leet, spacing, look-alikes, hidden in one word, phrases, threats, number codes), no links, caps on lengths; reports hide a profile after 3 distinct reporters; site owner can remove or delete from `/admin/` | The filter is a list: other languages, sound-alike spellings and most other languages get through (documented in NOTES). A profile can be public until three people report it or the owner looks. **Fix if abused:** `LIBRARY_HOLD=1` |
| T | Bad sound (very loud or odd curve) goes public | Same safety rule as before at submit and at every new version (peak at most 0 dB after the preamp, bands in range); the app applies its own EqSafety on top | A curve can be safe yet sound bad: that is what the "sound" report and the vote are for |
| T | A new version changes a well-voted profile into something else | A version must pass every submit check; old versions stay listed; the profile keeps its id and votes; the owner can be rate limited (10 versions a day, 50 per profile); site owner can remove | Votes stay with the profile when the sound changes. Under `LIBRARY_HOLD` a new version or an edit sets the profile back to pending |
| R | Brigading: many reports to hide a rival's profile | One report per install and per address prefix per day, 30 reports a day per address, 3 distinct reporters needed; the answer is always `{ok:true}`, so it cannot be probed; AutoEq rows cannot be hidden; after the owner restores a profile it takes 5 further reports | A group on many addresses with many installs can still hide a profile for a while; the owner sees the reasons and counts in `/admin/` and restores it |
| R | Sock puppets: vote or report with made-up install ids | Install id is hashed, one vote per install and per address prefix per profile per day, 60 votes a day per address; `unvote` is limited the same way and frees only that address's mark | Same as V1 above: not one vote per person |
| I | The owner key, the install id or an address ends up in the database or logs | Only hashes are stored (owner tag, reporter hash, voter hash, counter keys); the privacy test dumps every table after a full run and searches for the raw key, install id, address and user agent; errors log a short message only | The owner tag and the voter hash are linkable inside the library by design (all uploads of one owner, all votes of one install) |
| I | The owner key travels in the share link `#...&k=` (app to browser) | It is in the fragment, so it is not sent to any server; the page reads it once and replaces the address at once; the website then keeps it in `localStorage` | The key sits in the browser history for the moment before the replace, and anything with script access to `ruru-app.pages.dev` could read `localStorage` (no inline script and no HTML sinks; CSP `script-src 'self'` plus Turnstile on the share page only) |
| D | Filling the library with junk to use up quotas | 5 uploads a day per address and per owner key, 10 versions a day per owner, Turnstile on submit, cursor paging; trending reads a stored per-profile column (rolled once a day; never the votes table), and parallel votes or reports are claimed in one atomic batch; with `LIBRARY_HOLD=1` the 200-pending cap applies | Writes per counted vote are about 18 rows with three tags (vote, counters, tag rows and their indexes; measured), so about 5,500 counted votes a day reach the 100,000 write limit; a determined group with many addresses could spend the daily quota (as before) |
| D | Expensive list or filter requests | All values bound, LIMIT capped (50, ids 50), keyset cursors (also for trending), edge cache in front of GET list, makers and versions when the platform keeps it | `caches.default` on `pages.dev` was not seen to hold entries; the ETag and 60 s browser cache stay |
| E | An admin action by a non-admin | `restore` and `delete` sit behind the same constant-time token check and 10-wrong-tries-an-hour lock as approve and reject | Unchanged: `/admin` is guarded by the token only (Access cannot cover a path on `pages.dev`) |

Migration risk: `0002_community_v2.sql` rebuilds the `profiles` table. It sets the votes aside first (dropping `profiles` would otherwise delete them through the cascade) and restores them; tested on a fake D1 and a local Miniflare D1.
Take `wrangler d1 export` before applying it to the live database.

## 9. Test results (`POST /api/test`, `/api/test/remove`, `GET /api/tests`)

| | Threat | Control today | Left |
|---|---|---|---|
| T | Made-up results push a model to "Works" | The list says no more than a number until the owner agrees to the step; the owner can open every result for a model, remove single ones, and block and unblock a model; one new person a day per address prefix and model; 5 matching people needed; 20 results a day per address | One connection can still reach five in five days, or faster on a phone that changes address. The owner has to spot it from the days, systems and versions. Nothing in anyone's app changes either way, because the app never reads results |
| T | Made-up "it didn't work" results drag a good model down | Same limits; a result against the majority is flagged to the owner, who can remove it | As above |
| T | Text smuggled onto the public page through a model name | Fixed characters, 60 at most; word and link filters; a model that isn't already known stays off the page until the owner adds it; the page writes text only, never HTML | none found |
| I | A result gives away who sent it | The app sends no name, address, serial number or raw reply; the server keeps an HMAC of the model and an id used only here, a day and no time; systems stay out of the public list until five testers; a firmware text shaped like an address or serial number is dropped; names with an apostrophe, a run of 12 hex digits or 7 digits are refused | A rare model with one tester shows that somebody owns it. Rows from the same day, system and version can still hint at one person to someone who has the database |
| I | Finding out whether a person sent a result | Remove always answers the same; it needs the random id | none found |
| D | Filling the database | Limits above, 3 new model names a day per address, a daily cap for the site, 200 new models waiting, body limit 24 KB, one row per person and model | A flood from many addresses can use up the day's 1,000 and block others until midnight UTC |
| E | A result reaching the app as a command | There is no path from the server to the app: it reads only `ok`, `counted`, `testers`, `needed` and `waiting` from the answer | none |
