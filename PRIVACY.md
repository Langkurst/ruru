# Privacy

Ruru talks to your headphones, over Bluetooth or USB, on your own device. It uses the internet only
when you press one of three buttons: Check for updates in the Windows, macOS or Linux app, on 64-bit
Windows, Download and install Equalizer APO on the Equaliser page, and Browse profiles (with its Upvote
buttons) on the Equaliser page of the Windows, macOS and Linux apps.

- No account, no sign-in.
- No analytics, crash reporting or advertising. No update checks in the background: Ruru never
  connects to anything until you press one of those three buttons.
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
- Browse profiles asks the Ruru website (`ruru-app.pages.dev`) for the shared equaliser profiles, narrowed
  to your headphones' maker and model if you leave that on, and your search words. Upvote sends the
  profile's id and a random number made once on this computer, only so one install cannot vote twice. The
  number is not tied to you and is not sent anywhere else. Share opens the website in your browser with the
  profile after a `#` in the address, which your browser does not send until you press Submit there. Adding
  a profile (from a file, a code, a link or a drop) never connects to anything.
- The Android and iPhone apps never connect to anything. Browse profiles opens the library page on the
  website in your browser instead. Their Check for updates button opens the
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
