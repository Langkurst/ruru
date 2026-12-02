# Threat model: the shared EQ library and every way a profile reaches Ruru

Reviewed 2 December 2026 against main at 5928916 (library-web, library-seed and library-app merged). STRIDE for each way in, what
already stops it, and what is left. Findings carry an id (A1, V1, ...) used by the tests:

- `library/tests/security.test.mjs`: the API on a fake D1. Tests named `FINDING ...` are `todo`: they state what should hold and fail today.
- `library/tests/fuzz.test.mjs`: 12,000 inputs through the website and server reader and the library safety rule.
- `core/dsp/src/jvmTest/.../EqProfileFuzzTest.kt`: 14,000 inputs through the app reader, EqLinks, the AutoEq reader and EqSafety;
  `FINDING A1` is `@Ignore`d until fixed. With `RURU_FUZZ_CORPUS=<file>` set for both, the JS run writes its inputs and the Kotlin run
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

## 4. The API (`functions/api/[[path]].js` -> `library/src/api.mjs`)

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
