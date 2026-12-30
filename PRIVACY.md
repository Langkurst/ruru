# Privacy

Wubwob talks to your headphones, over Bluetooth or USB, on your own device. It uses the internet only
when you press one of these buttons: Check for updates in the Windows, macOS or Linux app, on 64-bit
Windows, Download and install Equalizer APO on the Equaliser page, and, in every app including Android and
iPhone, Browse profiles and Upvote (and Share, which opens the website in your browser).

- No account, no sign-in.
- No analytics, crash reporting or advertising. No update checks in the background: Wubwob never
  connects to anything until you press one of those buttons.
- Check for updates asks GitHub (`api.github.com`, then the release file from `github.com`) for the
  newest Wubwob version, and downloads the installer if there is one. It sends a plain request with
  the user agent `Ruru/<version>`, no account and no identifier. GitHub sees your IP address, as
  any website does. Wubwob checks the download against the release's published SHA-256 checksum
  before it offers to install it, and installs only when you choose Install and restart.
- Download and install Equalizer APO fetches one pinned file, the 64-bit installer of Equalizer APO
  1.4.2, from `sourceforge.net` and the SourceForge mirror it redirects to. Every address is https. It
  sends the same plain request with the user agent `Ruru/<version>`, no account and no identifier.
  SourceForge sees your IP address, as any website does. Wubwob compares the file with the SHA-256 it
  expects (`7403be74...055afa`) before it asks Windows to run it, and a file that does not match is
  deleted and never run. Windows shows its own administrator prompt, and Wubwob does not install
  anything itself. Equalizer APO is not part of Wubwob and is not bundled with it.
- Browse profiles asks the Wubwob website (`ruru-app.pages.dev`) for the shared equaliser profiles, narrowed
  to your headphones' maker and model if you leave that on, and your search words. Upvote sends the
  profile's id and a random number made once on this device, only so one install cannot vote twice. The
  number is not tied to you and is not sent anywhere else. Share opens the website in your browser with the
  profile after a `#` in the address, which your browser does not send until you press Submit there. The
  page's bot check (Cloudflare Turnstile) also loads only when you press Submit. Adding
  a profile (from a file, a code, a link or a drop) never connects to anything.
- On Android and iPhone the only things that connect are Browse profiles and Upvote. Check for updates
  still just opens the Wubwob website in your browser. The Android app asks for the internet permission and
  nothing else network related (no network or Wi-Fi state), and only one file of code makes the connection.
  It asks for `ruru-app.pages.dev/api/library` and sends upvotes to `ruru-app.pages.dev/api/vote`, over https
  only, with short time limits. The iPhone app does the same through the system's own network library.
- Bluetooth permission is used to find your headphones and talk to them. On Android, Wubwob also listens for a
  few seconds for nearby AirPods and Beats, to read their battery level, and for headphones with a separate
  Bluetooth LE address, such as some JBL models. On iPhone it looks for nearby headphones when none is saved or
  connected. What it hears stays on your phone.
- Wubwob never works out where you are. Android 11 and older only allow that listening with the location
  permission, so on those phones Wubwob asks for it, and only when it needs to listen.
- Mic check, in Tools, records five seconds from the microphone after you press it and plays them back. The
  recording is not saved or sent.
- Headphone settings live on the headphones themselves. Wubwob keeps its own settings, your equaliser profiles
  and the random upvote number on your device.
- The Support Wubwob button opens the Ko-fi page in your web browser. Wubwob itself never connects
  to it.
- The connection report is text you copy yourself. It holds the headphone model, firmware and
  recent connection log lines, with Bluetooth addresses masked and the names of your other
  devices left out. It goes nowhere unless you paste it somewhere.

## The waiting list on the website

The waiting list is a form on [the website](https://ruru-app.pages.dev/waitlist/), and the app has no part in it.

- If you join, the website keeps your email address, your headphones, your answers and the time you joined, in a
  Cloudflare database, until you ask for them to be deleted.
- The email address is used only to send you information about Wubwob. Reply to any of those emails to be taken off the list.
- A scrambled code made from your IP address is also kept for a short time, to stop repeated tries.
