# Security

## Reporting a problem

If you find a security problem in Ruru, please report it privately instead of opening a public issue:
use **Report a vulnerability** on the [Security tab](https://github.com/Langkurst/ruru/security/advisories/new)
of this repository. Ruru is looked after by one person, so a reply can take a few days.

Please don't paste Bluetooth addresses, serial numbers or your user name into a report.

## What Ruru does and doesn't do

- It has no account, no tracking and no sign-in. See [PRIVACY.md](PRIVACY.md).
- It sends only the headphone commands the code already knows, and never updates firmware.
- Updates are downloaded over HTTPS and checked against the SHA-256 in the release's `SHA256SUMS.txt` before the installer starts.
- On Windows and macOS, versions after 0.3.9 also refuse an update unless that list is signed with one of Ruru's own keys. The
  private keys are kept off GitHub. This covers the Check for updates button, not a file you download yourself.
