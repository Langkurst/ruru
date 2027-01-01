#!/usr/bin/env python3
"""Changes the app's name wherever a person reads it. Safe to run again, for example after merging a branch written before the rename.

What keeps the name Ruru on purpose, because installed copies look for it: Ruru.exe, Ruru.app, the install folder and data folders, the download
file names (Ruru-x.y.z-setup.exe), the .ruru-eq file type, ruru:// links, the package id, the "Start with Windows" entry and the upgrade ids.

Usage:  python tools/rename/rename.py <old> <new> [--check]     --check changes nothing and fails if something is left to rename
The app is called Ruru now, and the lines below are written with that name. On 31 December 2026 it went back to Ruru from a name
that lasted a day. That was done by swapping the word everywhere, because nothing else had ever used the other name.
"""
import re, sys
from pathlib import Path

OLD, NEW = [a for a in sys.argv[1:] if not a.startswith("--")][:2] if len([a for a in sys.argv[1:] if not a.startswith("--")]) == 2 else sys.exit(__doc__)
ROOT = Path(__file__).resolve().parents[2]
# Korean particles follow the last sound. Written for a name ending in a vowel (Ruru) changing to one ending in a consonant;
# set VOWEL_TO_CONSONANT to suit the two names.
VOWEL_TO_CONSONANT = True
KOREAN = {"로는": "으로는", "로": "으로", "가": "이", "는": "은", "를": "을", "와": "과"} if VOWEL_TO_CONSONANT else {}


def words(text, korean=False):
    """The name in running text. File names, code names and paths are left alone."""
    if korean and KOREAN:
        text = re.sub(OLD + "(" + "|".join(KOREAN) + ")(?![가-힣])", lambda m: NEW + KOREAN[m[1]], text)
    return re.sub(r"(?<![\w./\\-])" + OLD + r"(?=s?(?![\w/\\]))(?!-(?:<|\$|\d|x\.y))(?!\.(?:exe|app|icns|ipa|msi|EqProfile|xcodeproj|lnk)\b)", NEW, text, flags=re.A)


def spoken(text):
    """Kotlin: the name inside a quoted sentence ("Ruru can't...", "let Ruru open", "Ruru 0.4.0 on"). Names of files, folders, tags and sounds don't match."""
    # Skipped: the note Ruru leaves in Equalizer APO's own file, which later versions must still find.
    name = re.compile(r"(?<![\w./\\-])" + OLD + r"(?='s\b| [a-z0-9$]|\. |\.\")", re.A)
    return re.sub(r'"(?:[^"\\\n]|\\.)*"', lambda m: name.sub(NEW, m[0]), text)


def lines(text, *starts):
    """Only the lines that hold one of these, each given as (part of the line, its replacement)."""
    for old, new in starts:
        text = text.replace(old, new)
    return text


def fixed(*names):
    return lambda t: spoken(lines(t, *((n.replace("Ruru", OLD), n.replace("Ruru", NEW)) for n in names)))  # the names below are written with Ruru


APP = "app/shared/src/commonMain/kotlin/io/github/langkurst/ruru/"
DESK = "app/desktop/src/main/kotlin/io/github/langkurst/ruru/desktop/"
JOBS = {
    **{p: spoken for d in ("core", "platform", "app") for p in (ROOT / d).rglob("*.kt") if "build" not in p.relative_to(ROOT).parts and p.name != "QcUltra1CaptureTest.kt"},  # that test holds bytes recorded from real headphones
    **{p: (lambda t, k="-ko" in str(p): words(t, k)) for g in ("app/shared/src/commonMain/composeResources/values*/strings*.xml", "app/android/src/main/res/values*/strings.xml") for p in ROOT.glob(g)},
    **{p: words for g in (".github/ISSUE_TEMPLATE/*.yml",) for p in ROOT.glob(g)},
    **{ROOT / p: words for p in ("README.md", "PRIVACY.md", "SECURITY.md", "CREDITS.md", "LICENSE-GOOSE.md", ".github/release-notes.mjs", "iosApp/Ruru/Info.plist")},
    ROOT / DESK / "TrayMenu.kt": fixed('TrayIcon(markImage(64), "Ruru"', 'notify("Ruru"', 'TrayView("Ruru"'),
    ROOT / DESK / "MiniPlayerWindow.kt": fixed('title = "Ruru"'),
    ROOT / DESK / "TrayPopupHost.kt": fixed('title = "Ruru"'),
    ROOT / DESK / "Main.kt": fixed('title = "Ruru"'),
    ROOT / DESK / "Snapshot.kt": fixed('"Ruru Demo"'),
    ROOT / DESK / "chrome/RuruWindowFrame.kt": fixed('BasicText("Ruru"'),
    ROOT / "app/shared/src/desktopMain/kotlin/io/github/langkurst/ruru/app/update/Installer.kt": fixed("This copy of Ruru can't"),
    ROOT / APP / "ui/NowPlayingCard.kt": fixed('"Ruru Demo"'),
    ROOT / APP / "ui/CompatPanel.kt": fixed('else "Ruru"', 'or "Ruru" while'),
    ROOT / APP / "ui/RuruScreen.kt": fixed('?: "Ruru"'),
    ROOT / APP / "app/SupportSummary.kt": fixed('"Ruru only reads'),
    ROOT / APP / "app/BugReportLink.kt": fixed("Ruru's full report"),
    ROOT / APP / "app/ConnectionReport.kt": fixed('"Ruru $appVersion'),
    ROOT / APP / "app/HeadsetController.kt": fixed("Ruru could not use", "Ruru will keep trying."),
    ROOT / APP / "app/settings/Backup.kt": fixed("a Ruru backup", "version of Ruru"),
    ROOT / APP / "app/tools/LabModel.kt": fixed('"Ruru $appVersion'),
    ROOT / APP / "app/eq/LibraryTransport.kt": fixed("something Ruru could"),
    ROOT / "core/vendors/src/commonMain/kotlin/io/github/langkurst/ruru/vendors/logitech/LogitechSession.kt": fixed("not in Ruru's table", '"read by Ruru"'),
    ROOT / "app/desktop/build.gradle.kts": fixed('"Ruru equaliser profile"', '"Ruru equaliser profile link"', "<string>Ruru equaliser", "<string>Ruru talks", 'menuGroup = "Ruru"'),
    ROOT / "packaging/windows/ruru.iss": fixed("AppName=Ruru", "AppVerName=Ruru", "ProductName=Ruru", "VersionInfoDescription=Ruru", "UninstallDisplayName=Ruru\n", '"Ruru equaliser profile"',
                                               "URL:Ruru equaliser", "Open Ruru", "'Ruru is installed'", "'Installing Ruru'", ),
}


def main():
    left = []
    for path, job in JOBS.items():
        raw = path.read_bytes().decode("utf-8"); eol = "\r\n" if "\r\n" in raw else "\n"
        old = raw.replace("\r\n", "\n"); new = job(old)
        if path.name == "ruru.iss":        # the shortcuts, and the old ones an update would leave behind
            new = new.replace('{autoprograms}\\' + OLD + '"; F', '{autoprograms}\\' + NEW + '"; F').replace('{autodesktop}\\' + OLD + '"; F', '{autodesktop}\\' + NEW + '"; F')
        if new == old: continue
        left.append(str(path.relative_to(ROOT)))
        if "--check" not in sys.argv: path.write_bytes(new.replace("\n", eol).encode("utf-8"))
    print(("still to rename:\n  " if "--check" in sys.argv else "renamed in:\n  ") + "\n  ".join(left) if left else "nothing left to rename")
    return 1 if left and "--check" in sys.argv else 0


sys.exit(main())
