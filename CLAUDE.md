# Ruru: notes for coding sessions

Ruru is a free, open-source app for headphones (Windows, macOS, Linux, Android, iPhone): Bose is tested, other makers are Experimental,
built with Kotlin Multiplatform and Compose Multiplatform. Earshot (MIT) is the source of the
Bose protocol code; see CREDITS.md.

## Layout

- `core/protocol` Bose BMAP frames and tables · `core/dsp` EQ maths · `core/sleep` Sleep sounds, plan, alarms and the night schedule · `core/session` session
  logic, simulated headset, `HeadsetPlatform` interface and `LinkRoute`
- `core/vendors` one `Vendor` per maker (`DeviceFamily`, `HeadsetSession`); Bose wraps the session
  code, the other makers are stubs that never open a link until 0.3 C1-C6
- `platform/windows|linux|macos` one Bluetooth connection each (`macos/helper` is a Swift tool)
- `app/shared` screens + `HeadsetController` (also the iOS framework) · `app/desktop` ·
  `app/android` · `iosApp` (XcodeGen project) · `tools/probe` headset checks from a Windows PC

## Commands (Windows: `gradlew.bat`, JDK 21; Android needs ANDROID_HOME)

- Tests: `gradlew :core:protocol:jvmTest :core:dsp:jvmTest :core:session:jvmTest :core:vendors:jvmTest :core:sleep:jvmTest :app:shared:desktopTest`
- Desktop app: `gradlew :app:desktop:run` (`--args=--demo` for demo mode)
- Screenshot of the real app: `gradlew :app:desktop:snapshot -Pout=<png> [-Pdemo] [-Plight] [-Pheight=1600]` (the Browse sheet: `-Ppage=equaliser -Pwidth=1100 -Pframe -Plibrary=fake|all|offline`; the drop zone: `-Pdrop=profile|other`; the Add card: `-Pprompt=1`)
- Real headphones: `gradlew :app:desktop:hardwareCheck` changes the mode and bass through the
  app's controller, confirms each on a new connection, then puts both back. The headphones must
  be worn while it runs (they switch off when taken off); if a run is cut short, the next run
  starts by undoing what it changed. `gradlew :tools:probe:run` reads every setting and changes
  nothing. `gradlew :app:desktop:voiceCheck` says the battery level out loud once and changes nothing
- Windows setup (Inno Setup 6, `winget install JRSoftware.InnoSetup`): `gradlew :app:desktop:createReleaseDistributable`, then
  `iscc /DAppVersion=<v> packaging/windows/ruru.iss` from a short path (ISCC fails past 260 characters; `subst R: <repo>`).
  Never run the setup on a PC with the MSI install without `/DRYRUNMSI`: it removes the MSI copy
- Publishing a release: wait until `release-ios` has added the IPA, then run `packaging/signing/Sign a release.cmd` on the
  maker's PC. It checks the draft, signs `SHA256SUMS.txt` and offers to publish. Never publish an unsigned release: Ruru
  refuses the update, and a locked release can't be signed later. Claude never makes, sees or asks for the private keys
- Android: `gradlew :app:android:assembleRelease` (signed only when `keystore.properties` exists)
- iOS Kotlin compiles on Windows: `gradlew :app:shared:compileKotlinIosArm64`
- Website (`site/`, plain HTML, live at https://ruru-app.pages.dev): merging a change to it into main publishes it
  (`.github/workflows/publish-site.yml`), once the environment `website` holds the two Cloudflare secrets. It stops if the live
  site has something main doesn't, or if `library/migrations` changed: run the migration, then start the workflow by hand.
  By hand: `npx wrangler pages deploy site --project-name ruru-app --branch main`. Its download links and version come from GitHub's latest
  release when the page loads, so a new release needs no redeploy

## Keeping the GitHub page current

- Pictures: publishing a release redraws `docs/screenshots/` from that release's own app (`.github/workflows/github-page.yml`).
  Don't replace them by hand. It uses `SnapshotKt` with `--demo --frame --width=1100 --height=720 --scale=2 [--light]`.
- Release notes: add each change under `## Unreleased` in `CHANGELOG.md` as it is made. Before tagging, rename that heading to
  `## <version> (<date>)`. The draft release takes its notes from there, and a tag without them fails.
- README: no version numbers in the text or picture descriptions, so a release needs no edit. Its support table comes from the code: see the note under it.
- If a change alters what the app does, what it costs or what it sends online, change `README.md`, `PRIVACY.md` and the website together.
- A pull request that touches only the website, wording or pictures skips the app builds (`.github/needs-app-build.sh`).

## Rules

- Commits and public text are signed Langkurst. No personal names, email addresses, Windows user names,
  Bluetooth addresses or serial numbers in code, docs, commits, screenshots or releases.
  Commit as `Langkurst <145878628+Langkurst@users.noreply.github.com>`.
- Never commit `_private/`, `PLAN.md`, `keystore.properties` or any `.jks`.
- Headphone safety: send only BMAP commands the code already knows. A write test changes one
  setting and puts it back. Never send anything on the Apple accessory (iAP2) channel. No firmware
  updates, ever.
- Design follows `docs/DESIGN.md`. Wording is plain NZ English. Text users see (app, site, release notes) follows the `plain-business-writing` skill first. Replies, docs, notes, commit messages and pull requests follow the `own-voice-writing` skill: run its `scan_tells.py` on anything saved to a file and fix every error.
- CI: every push runs tests, and any change that can affect an app builds every app: Windows, Linux, Android (with the emulator check),
  macOS and iPhone. A `v*` tag also makes the draft release; a hand-started run rehearses it. The
  repo is public, so GitHub doesn't charge for these minutes.
- Line endings come from `.gitattributes` (`gradlew` and shell scripts stay LF).
