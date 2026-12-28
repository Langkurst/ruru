# Privacy

Ruru talks to your headphones, over Bluetooth or USB, on your own device. It uses the internet only
when you press one of these buttons: Check for updates in the Windows, macOS or Linux app, on 64-bit
Windows, Download and install Equalizer APO on the Equaliser page, and, in every app including Android and
iPhone, Browse profiles and Upvote (and Share, which opens the website in your browser).

- No account is needed for anything in Ruru. An account is optional, and only for the Library's community side (see Comments and sign-in below).
- No analytics, crash reporting or advertising. No update checks in the background: Ruru never
  connects to anything until you press one of those buttons.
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
  profile's id and a random number made once on this device, only so one install cannot vote twice. The
  number is not tied to you and is not sent anywhere else. Share opens the website in your browser with the
  profile after a `#` in the address, which your browser does not send until you press Submit there. The
  page's bot check (Cloudflare Turnstile) also loads only when you press Submit. Adding
  a profile (from a file, a code, a link or a drop) never connects to anything.
- On Android and iPhone the only things that connect are Browse profiles, Upvote and Comments. Check for updates
  still just opens the Ruru website in your browser. The Android app asks for the internet permission and
  nothing else network related (no network or Wi-Fi state), and only one file of code makes the connection.
  It asks for `ruru-app.pages.dev/api/library` and sends upvotes to `ruru-app.pages.dev/api/vote`, over https
  only, with short time limits. The iPhone app does the same through the system's own network library.
- Comments and sign-in are off until you choose Comments on a profile, and only work when the Ruru website has them switched
  on. Signing in sends your email address once, over https, to the Ruru website, which emails you an eight-character code through
  an email service. The website keeps only a one-way hash of your address, never the address itself, plus the nickname you pick, a
  random sign-in key (stored hashed, kept on this device and valid for 90 days), your votes and your comments. Your nickname and
  comments are public. Not for me and comment votes are tied to your account instead of the install number. Sign out removes the key
  from this device, and Delete account removes the account, its comments and its votes from the website. Nothing here is sent until you
  press a button on that sheet.
- The owl's fur and accessory are saved on this device only. They need no account and are not sent anywhere.
- Bluetooth permission is used to see your paired headphones and talk to them. Ruru does not
  scan for other devices and does not ask for location.
- Settings live on the headphones themselves. Ruru stores nothing about you.
- The Support Ruru button opens the Ko-fi page in your web browser. Ruru itself never connects
  to it.
- The connection report is text you copy yourself. It holds the headphone model, firmware and
  recent connection log lines, with Bluetooth addresses masked and the names of your other
  devices left out. It goes nowhere unless you paste it somewhere.
