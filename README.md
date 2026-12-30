# Wubwob

Wubwob is a free, open-source app that changes your headphones' settings from a computer or a phone: listening
modes, noise cancelling, Wind Block, Immersive Audio, the equaliser, multipoint and more. It runs on Windows,
macOS, Linux, Android and iPhone.

It's tested with the Bose QC Ultra Headphones (1st Gen) on Windows. Other Bose models and headphones from Sony,
Sennheiser, Soundcore, JBL, Skullcandy and Logitech are Experimental, which means nobody has confirmed them on
real hardware yet. AirPods and Beats show their battery only. The [table below](#is-my-headphone-supported) has
the details.

**[Download Wubwob](https://ruru-app.pages.dev/download/)** · **[Website](https://ruru-app.pages.dev)** · **[Waiting list for the 2027 version](https://ruru-app.pages.dev/waitlist/)**

There is no account and no analytics. Wubwob goes online only when you press a button that needs it, such as
Check for updates. [Privacy](#privacy) lists each one.

<p align="center">
  <img src="docs/screenshots/ruru-dark.png" width="760" height="497" alt="Wubwob in demo mode, dark theme: the menu on the left, listening modes in the middle, and what is playing, volume, noise and the equaliser on the right">
</p>
<p align="center">
  <img src="docs/screenshots/ruru-light.png" width="760" height="497" alt="The same page of Wubwob in the light theme">
</p>

## Where it runs

| | Status |
|---|---|
| Windows 10 and 11 | Tested on Windows 11 with QC Ultra Headphones (1st Gen). Sits in the tray with the battery level and a quick mode switch. |
| Android 9 and newer | Built from the same code and opened in demo mode on an emulator; not yet tested on a phone. |
| macOS 12 and newer, Apple silicon | Built and started on GitHub's Macs; not yet tested with headphones. |
| Linux (BlueZ) | Built and opened in demo mode on GitHub's Linux machines; not yet tested with headphones. Talks to BlueZ over D-Bus. |
| iPhone, iOS 16 and newer | Control over Bluetooth LE is built; not yet tried on a real iPhone (explained below). Demo mode works. |

The pictures above show demo mode. Every app has it: it runs a simulated QC Ultra Headphones, so you can see Wubwob
without headphones.

## What Wubwob does

- Bose: listening modes and your own modes, noise cancelling level, Wind Block, Immersive Audio,
  bass, mid and treble, the shortcut button, self voice, multipoint, auto-off and auto play/pause.
- Other makers (Experimental): the settings each headset reports. Sony, Sennheiser, Soundcore,
  JBL and Skullcandy each have their own controls on the Sound and Settings pages. AirPods and Beats
  show their battery only.
- Logitech gaming headsets (Experimental, Windows, macOS and Linux): over the headset's LIGHTSPEED
  receiver or USB cable, the battery and sidetone, and only what the headset itself reports. A model
  Wubwob doesn't know yet is read and never changed. On Linux a normal user needs a udev rule for the
  receiver (see `packaging/linux/70-ruru-logitech.rules`).
- Equaliser: a full equaliser (graphic or parametric, up to 20 bands, presets, AutoEq files) on
  Windows through Equalizer APO, on Linux through PipeWire and on Android through Android's own
  sound effect. A Mac and an iPhone do not let an app change other apps' sound, so they keep the
  headphones' own three bands.
- Sleep: on Android and iPhone, a timer with up to three sounds, saved mixes and alarms. On a
  computer, a Night page that changes the listening mode at bedtime and in the morning. On an
  iPhone the night schedule runs only while Wubwob is open, and sends a reminder when it is closed.
- Everyday: favourite modes, the time left on the battery, a Mic muted chip, what is playing with a
  volume slider, a touch controls switch (on headphones that report it), a Devices page to move the
  sound between paired devices, Find my headphones, a mic check, and a read-only Lab.
- The Support chip shows Tested, Experimental or Battery only for the headphones you have connected.
  There is no account, no analytics and no firmware updating.

## Is my headphone supported?

Wubwob marks each maker on each system with one of four words:

- **Tested**: tried on the real headphones, with each change checked on a fresh connection. This is
  only the QC Ultra Headphones (1st Gen) on Windows.
- **Experimental**: built from published research and a simulated headset, not yet tried on real
  hardware. Something may be off.
- **Battery only**: Wubwob shows the battery and changes nothing.
- **Not possible**: the system does not allow it.

<!-- support-table:start -->
| Maker | Windows | macOS | Linux | Android | iPhone |
|---|---|---|---|---|---|
| Bose | Tested | Experimental | Experimental | Experimental | Experimental |
| Sony | Experimental | Experimental | Experimental | Experimental | Not possible |
| Sennheiser | Experimental | Experimental | Experimental | Experimental | Not possible |
| Soundcore | Experimental | Experimental | Experimental | Experimental | Not possible |
| JBL | Experimental | Experimental | Experimental | Experimental | Experimental |
| Skullcandy | Experimental | Experimental | Experimental | Experimental | Not possible |
| AirPods and Beats | Battery only | Not possible | Battery only | Battery only | Not possible |
| Logitech | Experimental | Experimental | Experimental | Not possible | Not possible |
<!-- support-table:end -->

Not possible on an iPhone for Sony, Sennheiser, Soundcore and Skullcandy: an iPhone cannot open the
Bluetooth service these headphones use. Not possible on a Mac and an iPhone for AirPods and Beats:
Apple does not let an app there read their battery. The same table is in the app, under About.

To regenerate this table after the support levels change, run
`RURU_UPDATE_README=1 ./gradlew :core:vendors:jvmTest --tests "*ReadmeSupportTableTest"`
(on Windows PowerShell: `$env:RURU_UPDATE_README=1; .\gradlew.bat :core:vendors:jvmTest --tests "*ReadmeSupportTableTest"`).
The test fails when the table does not match the support levels in the code.

## Headphones

Tested on real hardware, reading and changing settings: **QC Ultra Headphones (1st Gen)**,
firmware 1.6.7.

Expected to work, from Earshot's research and bosectl's captures: QC Ultra Headphones (2nd Gen),
QC Ultra Earbuds (1st and 2nd Gen), QC Headphones (1st and 2nd Gen), QC SC, QC45, QC SE,
QC Earbuds II, QC Earbuds (2020), Ultra Open Earbuds and Noise Cancelling Headphones 700.

If you have any of these, or headphones from another maker in the table, a test helps a lot: open Tools in
Wubwob (More on a phone) and press **Test my headphones**. It only looks, it changes nothing, and you see
everything it found before you decide to send it. When five people's results for a model match and I've looked
them over, the [headphones list](https://ruru-app.pages.dev/headphones/) says so.

## Install

Download the file for your system from the [download page](https://ruru-app.pages.dev/download/) or from [Releases](../../releases):

| System | File |
|---|---|
| Windows | `Ruru-<version>-setup.exe` (the installer; no admin password needed) or `Ruru-<version>.msi` |
| macOS (Apple silicon) | `Ruru-<version>-macos-arm64.dmg` (not notarised) |
| Linux | `ruru_<version>_amd64.deb` (Ubuntu 24.04, Debian 13 or newer) or `ruru-<version>-1.x86_64.rpm` |
| Android | `ruru-<version>.apk` |
| iPhone | `Ruru-<version>.ipa` (unsigned, for your sideloading tool) |

The desktop apps aren't code-signed, so Windows SmartScreen and macOS Gatekeeper warn the first
time you open them. On Windows choose **More info**, then **Run anyway**. On macOS open
**System Settings > Privacy & Security** (on macOS 12, **System Preferences > Security & Privacy**)
and choose **Open Anyway**. Each file's SHA-256 is
listed in `SHA256SUMS.txt` on the release.

If Windows says **Smart App Control** blocked Wubwob, it can't run on that PC: Smart App Control
only lets signed apps through and has no way to allow one app. Until Wubwob is signed, the
SmartScreen warning also comes back once for each new version.

Close the Bose app on the same device first: only one app can control the headphones at a time.
Wubwob doesn't install firmware updates; use the Bose app for those.

## Code signing policy

Releases are unsigned for now. I'm still working out how to sign them.
Read the [Code signing policy](https://ruru-app.pages.dev/code-signing.html).

## Stopping and removing Wubwob

Closing the window leaves Wubwob running in the tray (the menu bar on a Mac), with the battery level
and a mode switch. To stop it, choose **Quit** from its menu there. Windows 11 may tuck the goose
under the **^** arrow; drag it onto the taskbar to keep it in sight. On Linux desktops without a
tray, closing the window quits Wubwob.

To remove it, turn off **Start with Windows** first if you turned it on, then uninstall Wubwob from
**Settings > Apps > Installed apps** on Windows, move it to the Bin on a Mac, or remove the `ruru`
package on Linux. On Android and iPhone, delete the app as usual.

## The iPhone

iOS doesn't let apps open a Bluetooth serial channel, which is how Wubwob talks to the headphones
everywhere else. It does allow Bluetooth LE, and the QC Ultra Headphones (1st Gen) answer Bose's
protocol over LE when each message starts with a one-byte header (checked on a real pair from a
Windows PC). Wubwob's iPhone app uses this route from version 0.1.1, but it hasn't been tried on a
real iPhone yet. If you try it, a Headphones report helps a lot. Of the other makers, only JBL
(also over Bluetooth LE) can be tried on an iPhone.

## Privacy

Wubwob talks to your headphones. It uses the internet only when you press one of these buttons (the first two
on a computer only). Check for updates asks GitHub for the newest version, downloads it and checks it before
offering to install it. On 64-bit Windows, Download and install Equalizer APO on the Equaliser page
fetches one pinned version of that program from SourceForge and checks its SHA-256 before it runs.
Browse profiles asks this website for the shared equaliser profiles (and Upvote sends a vote with a
random number that is not tied to you). Send, under a result of Test my headphones, gives the website the
result you see on the screen and a different random number, and Take it back deletes it.
Nothing else is ever sent: no account, no analytics, no crash reporting, no background
update checks. On Android and iPhone only Browse profiles, Upvote, and Send and Take it back go online (the Android app asks for
the internet permission and nothing else network related), and Check for updates opens this website instead. The connection report is text you copy yourself; it masks Bluetooth addresses
and leaves out the names of your other devices. The waiting list is a form on the website, separate from the app. See [PRIVACY.md](PRIVACY.md).

## Price and what comes next

Everything in Wubwob today is free and will stay free. New extras may cost money later.

In 2027 I plan to launch a bigger version of Wubwob, tested on more makes of headphones. If you'd like to hear when
it's ready, join the [waiting list](https://ruru-app.pages.dev/waitlist/).

Bugs and suggestions go in [Issues](../../issues/new/choose).

## Build it

You need JDK 21.

| What | Command |
|---|---|
| All tests | `./gradlew :core:protocol:jvmTest :core:dsp:jvmTest :core:session:jvmTest :core:vendors:jvmTest :core:sleep:jvmTest :app:shared:desktopTest` |
| Desktop app | `./gradlew :app:desktop:run` (add `--args=--demo` for demo mode) |
| Desktop installer | `./gradlew :app:desktop:packageMsi` (or `packageDmg`, `packageDeb`, `packageRpm`) |
| Android | `./gradlew :app:android:assembleRelease` (Android SDK required) |
| iPhone (on a Mac) | `./gradlew :app:shared:linkReleaseFrameworkIosArm64`, then `xcodegen` in `iosApp/` |

The code is Kotlin Multiplatform with Compose Multiplatform. `core/` holds the Bluetooth protocols
for each maker, the session logic, the equaliser maths and the sleep sounds and schedule, shared by
every app; `platform/` has one small Bluetooth connection per system; `app/` has the screens and the apps. `tools/probe` checks a headset from a
Windows PC (read-only by default).

## Credits

Wubwob's Bose protocol code, session logic, simulated headset and many of its tests come from
[Earshot](https://github.com/HellzYeahh/earshot) (MIT), ported to Kotlin Multiplatform and
corrected for the QC Ultra Headphones (1st Gen). Earshot built on
[bosectl](https://github.com/aaronsb/bosectl) and
[Quiet Rebellion](https://github.com/MadEyez/quietrebellion). Full list: [CREDITS.md](CREDITS.md).

## Not affiliated

Wubwob is not affiliated with, endorsed by or supported by Bose Corporation, Sony, Sennheiser, Anker Soundcore, JBL or Harman, Skullcandy, Apple (including
Beats), or Logitech. Bose, QuietComfort, Sony, Sennheiser, Soundcore, JBL, Harman, Skullcandy, Apple, AirPods, Beats, Logitech and LIGHTSPEED are trademarks of
their owners. Wubwob uses the names only to say which headphones it works with.

## Licence

Wubwob's code is under the MIT licence: see [LICENSE](LICENSE). The 3D goose, its dances and its outfits are not. They have
their own licence: see [LICENSE-GOOSE.md](LICENSE-GOOSE.md).
