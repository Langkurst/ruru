# Privacy

Ruru talks to your headphones, over Bluetooth or USB, on your own device. It uses the internet only
when you press one of two buttons: Check for updates in the Windows, macOS or Linux app, and, on 64-bit
Windows, Download and install Equalizer APO on the Equaliser page.

- No account, no sign-in.
- No analytics, crash reporting or advertising. No update checks in the background: Ruru never
  connects to anything until you press one of those two buttons.
- Check for updates asks GitHub (`api.github.com`, then the release file from `github.com`) for the
  newest Ruru version, and downloads the installer if there is one. It sends a plain request with
  the user agent `Ruru/<version>`, no account and no identifier. GitHub sees your IP address, as
  any website does. Ruru checks the download against the release's published SHA-256 checksum
  before it offers to install it, and installs only when you choose Install and restart.
- Download and install Equalizer APO fetches one pinned file, the 64-bit installer of Equalizer APO
  1.4.2, from `sourceforge.net` and the SourceForge mirror it redirects to. Every address is https. It
  sends the same plain request with the user agent `Ruru/<version>`, no account and no identifier.
  SourceForge sees your IP address, as any website does. Ruru compares the file with the SHA-256 it
  expects (`7403be74...055afa`) before it asks Windows to run it, and a file that does not match is
  deleted and never run. Windows shows its own administrator prompt, and Ruru does not install
  anything itself. Equalizer APO is not part of Ruru and is not bundled with it.
- The Android and iPhone apps never connect to anything. Their Check for updates button opens the
  Ruru website in your browser. The Android app does not request the internet permission, so it
  cannot send anything.
- Bluetooth permission is used to see your paired headphones and talk to them. Ruru does not
  scan for other devices and does not ask for location.
- Settings live on the headphones themselves. Ruru stores nothing about you.
- The Support Ruru button opens the Ko-fi page in your web browser. Ruru itself never connects
  to it.
- The connection report is text you copy yourself. It holds the headphone model, firmware and
  recent connection log lines, with Bluetooth addresses masked and the names of your other
  devices left out. It goes nowhere unless you paste it somewhere.
