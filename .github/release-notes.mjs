// Prints a release's notes: its section of CHANGELOG.md, between a fixed opening and the table of files.
//   node .github/release-notes.mjs 0.3.9 [CHANGELOG.md]
import fs from 'node:fs';

const [version, file = 'CHANGELOG.md'] = process.argv.slice(2);
if (!/^\d+\.\d+\.\d+$/.test(version ?? '')) {
  console.error('Give a version, for example 0.3.9');
  process.exit(2);
}
const lines = fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n').split('\n');
const start = lines.findIndex((l) => l === `## ${version}` || l.startsWith(`## ${version} `));
const next = start < 0 ? -1 : lines.findIndex((l, i) => i > start && l.startsWith('## '));
const changes = start < 0 ? '' : lines.slice(start + 1, next < 0 ? undefined : next).join('\n').trim();
if (!changes) {
  console.error(`${file} has nothing under "## ${version}". Rename "## Unreleased" to "## ${version} (date)" first.`);
  process.exit(1);
}

process.stdout.write(`Wubwob is a free, open-source app for your headphones: Bose, Sony, Sennheiser, Soundcore, JBL, Skullcandy and Logitech, from your computer or your phone. There's no account, and it only goes online when you ask it to.

**What's new in ${version}**

${changes}

| System | File |
|---|---|
| Windows 10 or 11 | \`Ruru-${version}-setup.exe\` (or \`Ruru-${version}.msi\`) |
| Mac with an Apple chip, macOS 12 or newer | \`Ruru-${version}-macos-arm64.dmg\` |
| Linux | \`ruru_${version}_amd64.deb\` or \`ruru-${version}-1.x86_64.rpm\` |
| Android 9 or newer | \`ruru-${version}.apk\` |
| iPhone with iOS 16 or newer | \`Ruru-${version}.ipa\` (unsigned, for your sideloading tool) |

On Windows and Mac, Check for updates installs this version for you. Tested with QC Ultra Headphones (1st Gen) on Windows; every other maker is Experimental. Ideas and bugs: https://github.com/Langkurst/ruru/issues/new/choose. Each file's SHA-256 is in \`SHA256SUMS.txt\`. Wubwob isn't made by or affiliated with Bose, Sony, Sennheiser, Anker, Harman, Skullcandy, Logitech or Apple.
`);
