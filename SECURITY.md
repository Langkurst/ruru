# Security

## Reporting a problem

If you find a security problem in Wubwob, please report it privately instead of opening a public issue:
use **Report a vulnerability** on the [Security tab](https://github.com/Langkurst/ruru/security/advisories/new)
of this repository. Wubwob is looked after by one person, so a reply can take a few days.

Please don't paste Bluetooth addresses, serial numbers or your user name into a report.

## What Wubwob does and doesn't do

- It has no account, no tracking and no sign-in. See [PRIVACY.md](PRIVACY.md).
- It sends only the headphone commands the code already knows, and never updates firmware.
- Updates are downloaded over HTTPS and checked against the SHA-256 in the release's `SHA256SUMS.txt` before the installer starts.
