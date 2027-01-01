# Changelog

## Unreleased

### A new icon

- The app has a new icon: a noise dial, turned to 7. It replaces the owl on every system, in the window, the tray and the Windows setup.

### The dial

- The Sound page opens on a noise dial. Drag the white bead, press the ring or use the arrow keys, and the noise cancelling follows. The level stands in the
  middle in large figures, with the listening mode under it. The amber ring shows the volume.
- The small dial beside the headphones' name stands where the noise cancelling stands. A light goes round it while Ruru looks for your headphones, and it is
  dark when there are none.

### Safer updates

- Ruru checks the downloaded file once more right before it installs it.

### Library

- The app now says "sound setting" where it used to say "profile". Saved ones, .ruru-eq files and codes work as before.
- Every sound setting in the Library has a play button. One press plays it on what you're listening to for 30 seconds, then your own sound comes back. Keep it
  saves it with one press, and Put mine back ends it early. Leaving the page also puts your own sound back.
- In a wide window, a card beside the list draws the setting you're hearing against your own sound, over bass, mid and treble. In a narrow window and on a phone,
  a bar under the list has the seconds left and the same two buttons.
- Without the full equaliser, Ruru plays a setting through your headphones' own bass, mid and treble. It says when that is only a close match, and draws the exact
  setting next to it. If the headphones disconnect part way, they get their old values back the next time you open the Library with them connected.
- That close match is closer than before, for all nine sound settings in the Library today. Gentle bass boost and Big bass used to come out much too weak.
- With headphones connected, the list has groups: the sound settings made for your headphones, the ones made for any headphones, and a row that opens the rest. The
  general ones used to show only with All headphones on.
- When no owner has shared a sound setting for your headphones yet, the list says so, with a button to share yours.
- Share mine sends the sound you're hearing. With the full equaliser off it used to send that anyway, so a Bose owner who only used bass, mid and treble shared a
  flat line. On a Mac or a phone the website turned bass, mid and treble away. It takes them now, and you can add them as a new version too.
- The five sound settings the Library started with now say "Starter from the app's maker".
- "Try for 30 seconds" has gone from the menu at the end of each row, because the play button does the same thing.
- The upvote button has an up arrow instead of the owl, and the owl has gone from the Library page.
- On a phone the list starts much higher up the screen: Back is an arrow beside the title, and the tags are in two menus, Sound and Music.
- A menu only has the tags that settings in the list have, and it isn't there when none do. The list sorts by Top or New. Trending and This week have gone, because
  they were mostly empty.
- On Windows, when your headphones can't play a sound setting by themselves, the page now says that Equalizer APO, a free program, lets any headphones play them,
  wired ones too. A button opens the Equaliser page, where you set it up.
- On a row you can play, Add has moved into the menu at the end, as "Add without playing it". Keep it does the same job once you've heard the setting.
- The library gives the day a setting was shared, not the exact time. It no longer sends a tag that is the same on everything one person shared. "More from" a
  person follows their nickname, so a setting shared without one leads nowhere. Yours are still marked Yours.
- If nothing made for your headphones matches your search or tag, one button now looks through the settings made on every other pair.

### Equaliser

- The built-in preset "Tuned for QC Ultra" has been taken out. It was worked out from a measurement published by Rtings,
  whose terms of use allow personal, non-commercial use only.
- If it was playing, the sound stays as it is. The Equaliser now calls it Custom, and Save sound setting keeps it under a name.
  The other six built-in presets haven't changed.
- The shared library has a sound setting for the same headphones, "Neutral sound for Bose QuietComfort Ultra", made from a
  different measurement.
- On the Library page a setting made from a measurement now says who measured it, such as "AutoEq, measured by
  Kuulokenurkka". The line used to be cut off part way through a web address.
- A setting added from the Library keeps the name it has in the Library. It used to take a name from inside the file. If the name is too long to save, it
  loses the maker's name instead of the end of the model's.
- General settings that suit any headphones no longer say "Any All headphones", and adding one no longer warns that it
  was made on other headphones.
- The note at the top of the Equaliser page no longer has an empty gap above it.

### Taskbar buttons

- On Windows 10 and 11, resting the pointer on Ruru's taskbar button shows previous, play or pause, and next under its thumbnail. They use the same path as the player bar, and the middle one shows pause while a song plays. If Windows refuses them, Ruru carries on without them.

### Voices during calls

- Settings has a new switch on Windows, Let voices in during calls. It's a trial, off by default. On, your headphones change to Aware
  when a calling program (Teams, Zoom, Discord, Slack, a browser and others) uses a microphone, and back to the mode and noise level they
  had about six seconds after the call ends. If you pick another mode during the call, Ruru leaves it alone.
- Ruru asks Windows which programs are using a microphone. It doesn't open one itself, and it hears nothing of the call. A browser doesn't say
  which page is recording, so any page that uses the microphone counts as a call.
- Not tried in a real call yet. If you quit Ruru during a call, the headphones stay in Aware.

### Battery level out loud

- Settings has a new switch, Say the battery level out loud (Windows, macOS and Linux, off by default). On, a voice says how much
  battery is left and which devices your headphones are connected to each time they connect. The menu by the clock gets Say battery
  level, for when you want to hear it again.
- It's your computer's own voice, so it works with any headphones Ruru can read the battery of, while Ruru is running. Nothing goes
  online. On Linux it needs Speech Dispatcher (`spd-say`), and the switch isn't there without it.

### Mini player

- While the window is minimised, a small player (cover, song, previous, play or pause, next) sits in the bottom right corner of the screen Ruru was on. It never takes the keyboard focus. Settings has a switch, Mini player when minimised (Windows, macOS and Linux, on by default).

### Music visuals

- Settings has a new switch, Music visuals (Windows, macOS and Linux, off by default). On, slow lines drift behind the player bar while a song plays. They don't listen to the sound, stop when nothing is playing or when reduced motion is on, and cost nothing when the switch is off.

### Player bar

- The player is now on every page. A bar along the bottom of the window shows the song, its cover, previous, play or pause and next,
  the time track and the volume, so you can stop the music without going back to the Sound page.
- On a phone, a slim player sits above the tabs on every tab except Headphones, which already opens with the full player.
- With nothing playing the bar says "Nothing playing" and keeps the buttons your headphones have.
- The buttons work the same way as before: they go to the app that is playing, and to the headphones only when that app won't take them.

- When your computer refuses to save Ruru's settings, a line at the top says "Couldn't save your settings", in all 11 languages, until a save works again.
- On a Mac, an update keeps the old Ruru until the new one is in place, and puts it back if the swap fails.

### First-run help

- When Ruru can't find your headphones, it now says "Close the Bose app, then turn your headphones on" and lists
  the three usual causes: the Bose app is still open, the headphones aren't paired, or they're asleep. It ticks
  "Paired" when it can see them in your Bluetooth list. It can't tell whether the Bose app is open, so that one is
  advice. Translated into all 11 languages.


## 0.3.9 (9 December 2026)

### New owl

- Ruru has a new owl. It follows your listening mode: eyes shut and breathing in Quiet, looking left and right in
  Aware, and bobbing to a beat in Immersion. It sleeps when no headphones are found and looks around while it connects.
- The owl reacts to what you do: a hop when you upvote or add a profile, a happy squint when you save a favourite, and
  a nod when the headphones confirm a change. With reduced motion on, it stays still.
- New app icons on every system, drawn from the same owl.
- The website owl loops, starts awake and blinks, and follows the demo as you change the mode.

### Headphones report

- The Lab on the Tools page is now the Headphones report. Run scan reads what your headphones support and changes
  nothing. Review and send shows the whole report, with Bluetooth addresses, serial numbers and your names taken out.
  Press Send and Ruru copies it and opens the Headphones report form on GitHub, with the version and system filled in.
  Ruru sends nothing itself, and nothing is copied or opened until you press Send.
- The website no longer says the report is coming.

## 0.3.8 (9 December 2026)

### New look

- On a computer, Ruru has three columns: the menu, a list, and the settings for what you picked. On the Sound page
  the listening modes are on the left and their settings are on the right.
- On a phone, the Headphones, Sound and More tabs use the same flat style.
- The text uses Mona Sans. The yellow of the owl's eyes marks the active mode, the active device and links.
- Labels in German, Japanese and other languages wrap between words. When a long word doesn't fit next to its
  control, the label goes on its own line above it.
- Buttons and stars on a phone have a larger area to tap.
- Headphone names keep their generation when shortened, so "(2nd Gen)" stays.

### Controls

- While you drag Volume or Noise cancelling, the figure shows above the slider.
- Figures you change with a button or key roll to the new number. Changes that come from the headphones show at once.
- The Immersive Audio choice slides to the option you pick, and the star fills when you save a favourite.
- When the headphones confirm a new listening mode, a tick shows beside it.
- Remove a mode, Reset to flat and Delete a profile ask before they act. Hold the button for just over half a
  second to skip the question. Enter and screen readers ask the question too.
- Wind Block and Immersive Audio each have a line saying what they do.
- Now playing shows a track of ticks and the time left, such as "2 min left".
- A line at the top shows when Ruru is connecting, when the battery is under 15% and not charging, and when a mode change is waiting.
- With reduced motion on, nothing moves and changes fade in a tenth of a second.

### Website

- The top of the page shows a field of fine dots around a yellow light. Pick Quiet in the demo and the dots settle
  into rings. With reduced motion or Save-Data on, it shows a still picture.
- The demo looks like the new app.
- New sections show example equaliser curves and a night schedule you can drag.

## 0.3.7 (4 December 2026)

### Shared library

- Sort the library by Top, Trending, New or This week, and filter by tags such as Bass, Neutral or Gaming.
- Save a profile to your Saved list, hide one you don't want to see, or report one that breaks the rules. Hiding is
  only for you and has Undo.
- Try for 30 seconds plays a profile without saving anything. Keep adds it the usual way, and Undo or leaving the
  page puts your own sound back.
- Profiles you upload show Yours, with Manage to change the title, note, name and tags, send your current sound as a
  new version, or delete it. Earlier versions stay listed under the profile.
- Upvotes use the owl. Press it again to take your upvote back.
- You can put a nickname on what you share. A word filter checks titles, names and notes.
- Your Saved and Hidden lists, and the key that proves which uploads are yours, are in Settings backups, so a new
  phone or PC can still manage them.

### Equaliser on Windows

- Switching Ruru's equaliser off now gives the plain sound. Before, it put back Equalizer APO's sample bass boost, so
  off and on could sound alike.
- Open Device Selector now starts it the way the Start menu does. Started from the wrong folder it stopped with a
  "no Qt platform plugin" message.
- The line under the switch no longer says On while the switch is off.

### Website

- The headphones table says a Headphone report is coming: it will read what your headphones support, change
  nothing, take out the Bluetooth address and serial number, and show you the report before you send it.

## 0.3.6 (3 December 2026)

### Shared library

- The shared library has its own Library page, under Equaliser on Windows and Linux, and as a Shared library card at
  the top of the Sound tab on Android. Search, All headphones, the curve, who made it and the upvotes are all there.
- An upvote shows straight away. If it doesn't go through, the count goes back and the row says so. Only upvotes the
  library has accepted are remembered.
- Buttons and rows give a short press, and Ruru the owl blinks when you upvote and hops when you add a profile.
  Nothing moves with reduced motion on. Esc on a computer and Back on Android leave the Library page.

### Equaliser on Windows

- Equalizer APO's Device Selector shows many tick boxes. While its installer is open, Ruru now shows four plain
  steps that name your headphones' output, for example Headphones (QC Ultra Headphones).
- Ruru checks, read only, whether Equalizer APO is set up for your headphones. If it isn't, a card says so and
  Open Device Selector opens it for you (Windows asks your permission first).
- If you install Equalizer APO from Ruru's button, Ruru switches the equaliser on by itself afterwards, with no
  second Allow.
- A new Equalizer APO install turns everything down 6 dB and adds a sample bass boost. Ruru now turns those two
  lines off while its own equaliser is on, and puts them back when you switch it off, so you hear only your curve.

### Smaller and tidier

- Windows: updating no longer leaves the old version's files behind (about 14 MB after a few updates).
- The bundled Java runtime is about 19 MB smaller on disk.

## 0.3.5 (3 December 2026)

### Smoother and safer

- Every slider now follows your finger exactly and settles on its step with a short spring, instead of hopping
  from step to step. When the headphones report a different value, the slider glides there. Animations across
  the app are drawn without rebuilding the screen each frame, so they stay smooth on slower machines.
- Now Playing: drag or tap the bar to jump to a point in the song (Windows, Linux and Android players that allow it).
- Install and restart now waits until Ruru has fully closed before the update installs. Before, the update
  could be skipped without a word if Ruru took a moment to close.
- Ruru deletes old, finished and failed update files on every start.
- Up to 50 saved equaliser profiles. When the list is full, Ruru asks before replacing the one you used longest ago.
- A profile that would play louder than it should (for example, many steep shelves stacked together) is
  now measured across the whole curve and made safe, or refused if it can't be. The website checks the same way.
- Windows: the equaliser's "Allow" card no longer disappears a few seconds after you switch the equaliser on.
  The page's own re-check hid it before you could press it. Check again now finishes switching on, too.
- The shared library on the website is live: https://ruru-app.pages.dev/eq/

### Shared equaliser profiles

- Browse profiles on the Equaliser page opens the shared library: most upvoted first, narrowed to your
  headphones until you turn on All headphones, with a search box. Each profile shows its curve, who made it
  and its upvotes; Add and Upvote are one tap each. The library is only asked when you press Browse, and
  an upvote only goes when you press Upvote, in every app. Android now asks for the internet permission
  for this and nothing else network related; the iPhone app uses the system's network library.
- Share opens the website's share page with your profile in the address, so nothing is sent until you press
  Submit there.
- Every way of adding a profile (a file, a pasted code, a drop, a link, the library) now shows the curve on
  Add this profile? first, and sets the preamp so the loudest point stays at 0 dB, holds each boost to 12 dB
  and keeps at most 20 bands. If it had to change anything, it says so.
- Open a .ruru-eq file or a ruru:// link from outside Ruru: double-click on Windows, macOS and Linux (the
  setup program registers both on Windows), a file or shared text on Android, the Files app or a link on
  iPhone. If Ruru is already open it shows Add this profile? there.
- Computers: drag a .ruru-eq or AutoEq file onto the window to add it. A drop zone fades in over the curve
  while you drag.

## 0.3.4 (2 December 2026)

### Smoother sliders

- Every slider now goes under your finger or pointer the moment you press it and follows it exactly, instead
  of hopping between steps after a short delay. When you let go it settles on its step, and when the
  headphones report a different figure the thumb glides there instead of jumping. Reduced motion skips the glide.
- The Now Playing bar can be dragged (or tapped) to move the song on, where the playing app allows it: Spotify
  and browsers on Windows, MPRIS players on Linux, and apps that offer seeking on Android. While you drag, the
  times show where you are pointing.
- Switches, the mode marker and the toasts move on the graphics card's layer rather than being laid out again
  on every frame, and page changes are a little quicker (330 ms in all).

### Faster controls

- The volume slider now changes the headphones while you drag, not when you let go. Ruru sends the newest
  value as soon as the headphones answer the last one, so it never floods them. On a QC Ultra (1st Gen) each
  step takes about 56 ms. The noise level, the headphones' own equaliser and each maker's sliders work the same way.
- Play, pause and skip change on screen at once. A battery reading in progress no longer holds them back (it
  could take up to 3 seconds before).

### Now Playing

- The Sound page shows what is playing: song, artist, cover, the time played and the time left. Long titles
  scroll only when they don't fit. On Windows it works with Spotify, browsers, VLC, Apple Music and other
  players, and play, pause and skip go straight to the player. Linux reads MPRIS players. Android reads the
  playing app after you allow notification access. An iPhone or Mac doesn't let apps see other apps' music, so
  Ruru says so there and shows its own sleep sounds.

### Equaliser

- Save your equaliser as a profile. Export it as a .ruru-eq file or copy it as a code to paste anywhere, and
  import either. Each profile remembers which headphones it was made on. On import the curve glides into place
  and Ruru says Imported.
- Windows: Download and install Equalizer APO now asks Windows for permission properly, so the installer
  starts. If you choose No, Ruru says so and Try again asks again. The downloaded file is deleted afterwards,
  including any left by 0.3.2 or 0.3.3.

### Your headphones

- Settings shows what your headphones support. A setting they don't have is greyed out with the reason
  instead of being hidden.
- Headphone names are cleaned up (for example "LE-WH-1000XM5" shows as "Sony WH-1000XM5"), and you can rename
  your headphones.
- Tools > Lab has Copy report and Report a bug, which opens a GitHub issue ready to fill in. The report never
  contains Bluetooth addresses, serial numbers or your user name.

### Fixes

- Android: no crash when the Equaliser is first switched on after turning the phone. Sleep sounds pause instead
  of playing from the phone speaker if your earbuds disconnect. An alarm with notifications blocked now asks for
  them, and the alarm screen no longer shows the PIN prompt over itself.
- iPhone: a one-time alarm no longer repeats the next day, and alarms can no longer be set twice.
- Night and sleep: a new night no longer forgets to put back settings from the night before, and a setting is
  remembered for putting back even if the headphones answer slowly.
- Bose: Ruru now allows only the 27 commands it uses, the same way as every other maker. Tested on a
  real QC Ultra (1st Gen).
- Every maker: a write to the headphones can no longer hang for ever, and a damaged reply no longer swallows
  the next good one.
- Desktop: a blocked Bluetooth library shows a message instead of leaving Ruru on Connecting. 24-hour clocks show
  24-hour times. Start with Windows no longer freezes the window for a moment. With no headphones nearby, Ruru
  looks for them less often while its window is hidden.

## 0.3.3 (2 December 2026)

- Windows, Mac and Linux: Check for updates and the Equalizer APO download now work in the installed app. Since 0.2.0 the installed app was missing the part of Java that makes web requests, so Check for updates stayed on Checking and never finished. It worked when run from the source code, which is why the tests missed it. The build now refuses to make an app that leaves that part out. If you have 0.2.0 to 0.3.2, download 0.3.3 from the website once; after that, Check for updates works.

## 0.3.2 (1 December 2026)

- Equaliser: a Reset button returns the curve to flat (every gain and the preamp at 0 dB, and the parametric
  bands to their default set). An Undo stays beside it for four seconds. Saved presets are not touched.
- Windows: the Equaliser page can now download and install Equalizer APO for you. Press Download and install
  Equalizer APO and a card shows the progress, the speed and the time left, with Cancel. Ruru downloads one
  pinned version (1.4.2, 64-bit) over https from SourceForge, checks its SHA-256 and only then asks Windows to
  run it. A file that does not match is deleted and never run. When Equalizer APO is installed, Ruru moves on
  to its usual permission step by itself. Equalizer APO is not bundled with Ruru. It is the second thing, after
  Check for updates, that makes Ruru go online, and only when you press the button.
- Downloads: one smoother progress bar for Ruru's own update and for Equalizer APO. It moves every frame, never
  jumps or goes backwards, and shows "12.3 of 22.0 MB", the speed and the time left, changing at most four times
  a second. With reduced motion it shows the real fraction as it is.

## 0.3.1 (1 December 2026)

- Logitech: Ruru can now open Logitech wireless gaming headsets that plug in through a LIGHTSPEED USB
  receiver or a USB cable, such as the G733, on Windows, macOS and Linux. It asks the headset which settings it
  has and shows only those it can change. Today that is the battery and sidetone (how much of your own voice you
  hear). A model that is not in Ruru's list is read but not changed. Ruru never opens a Logitech mouse or
  keyboard receiver, and it never sends firmware, reset or pairing commands. Logitech is marked Experimental,
  because it has not been tried with a real headset yet. The G435 is not supported, because reading its battery
  stops its sound. No Logitech headset shows noise cancelling yet: the models that have it use a protocol
  Logitech has not published.
- Linux: Ruru opens a Logitech headset without administrator rights once a small udev rule is in place. The
  rule is `packaging/linux/70-ruru-logitech.rules`, with the two commands to install it at the top. It covers
  the known headsets only, never a mouse or keyboard.
- The Windows and Mac downloads are smaller: the Windows installers by 3.3 MB and the Mac download by 1.5 MB.
  The libraries for Linux Bluetooth now ship only in the Linux downloads.
- iPhone: Stop in Sleep now fades the sound out over two seconds, as it does on Android.
- Suggestions and bugs: every app and the website now have a Suggestions and bugs link that opens GitHub,
  with one form for a bug and one for an idea.
- iPhone: the alarm sound takes 212 KB instead of 800 KB, and two sounds loading at the same moment no longer
  lose one of them.

## 0.3.0 (1 December 2026)

Ruru now opens headphones from other makers, adds a full equaliser on Windows, Linux and Android, adds
sleep features, and shows more of the everyday settings. Every maker other than Bose is marked Experimental:
it was built from published research and a simulated headset and has not been tried on real hardware. The
only model marked Tested is the QC Ultra Headphones (1st Gen), on Windows.

### Other makers

- Ruru can now open headphones from Sony, Sennheiser, Soundcore, JBL and Skullcandy, and it shows the battery
  of AirPods and Beats. Each is marked Experimental, and the new Support chip on the headphones panel says so.
  Ruru shows only the settings a headset reports, so the list differs between models.
- Each maker's connection has a list of what Ruru may send. Firmware updates, factory resets and unpairing are
  on none of them.
- Sony: headphones that use Sony's MDR v2 protocol, such as the WH-1000XM5, get the ambient sound level, Focus
  on voice, the automatic ambient level, the headphones' own equaliser presets, Auto power off, Speak-to-chat,
  Pause when taken off, DSEE, the Bluetooth connection priority and voice guidance. Older MDR v1 headphones
  (WH-1000XM4 and earlier) are refused with a plain message. A model with a protocol version Ruru does not know
  is read but not changed.
- Sennheiser: headphones and earbuds that use the GAIA v3 protocol (the simulated headset follows the Momentum
  4) get adaptive noise cancelling, Anti-wind, Comfort mode, the transparency level, Pause music in
  transparency, on-head detection, Smart pause, Auto-answer calls, Sidetone, Auto power off and Bass boost. A
  headset that does not list its features is not sent anything.
- Soundcore: 35 models are known. Depending on the model, Ruru offers the noise cancelling and transparency
  types and levels, the listening mode (including the sleep sounds the Sleep A30 earbuds play themselves), Wind
  noise reduction, Multipoint, Gaming mode, Wear detection, Touch tone, 3D surround, Auto power-off and the
  prompts. Ruru learns the model from the earbuds' serial number, and until then it only reads.
- JBL: models from 2021 to 2024 that use Harman's Bluetooth LE service get listening modes, the noise
  cancelling level (1 to 7), the EQ presets and Voice prompts. Newer models, and models that use Airoha's
  protocol, are refused with a plain message. JBL is the only maker of these that can also be tried on an
  iPhone.
- Skullcandy: the Crusher 1080 ANC and the Method 360 and 540 earbuds get the Quiet and Aware modes, the noise
  level and Sidetone where they offer it. The Crusher 1080 also gets Crusher bass with its intensity and feel.
  When the headphones ask to pair with Ruru, Ruru shows a question (with a code to check, if they give one)
  before you choose Pair. Ruru remembers the headphones by their key, never by their address.
- AirPods and Beats: Ruru shows the battery of the left earbud, the right earbud and the case, and which parts
  are charging, from the adverts the headphones send. It sends them nothing and cannot change their settings. This
  works on Windows, Linux and Android. Apple does not let a Mac or iPhone app read these adverts.
- Sony, Sennheiser, Soundcore and Skullcandy cannot work on an iPhone, because an iPhone cannot open the
  Bluetooth service they use. The table in About, and the one in the README, shows every maker on every system.
- Each maker's own settings appear on the Sound and Settings pages, under Noise and sound and Buttons and touch.
  Ruru draws the switches, lists, sliders and read-only rows from what the headphones report.
- Demo mode now has a simulated headset for each maker.

### Pro equaliser

- Windows: a new Equaliser page with a full equaliser, 10 sliders or a list of bands, presets (built in, your
  own, AutoEq files in and out) and an on/off switch. It works through Equalizer APO, a free program Ruru does not
  download for you; the page shows how to set it up. With your agreement Ruru saves one file next to APO's
  config.txt and adds one line to it, and switching off takes the line out again. Mac and iPhone cannot offer this,
  and the Sound page now says so under the headphones' own three bands.
- Linux: the Equaliser page works through PipeWire. Ruru adds a sound output called Ruru EQ, which filters the
  sound and passes it on to your headphones. A button makes Ruru EQ your output, and Ruru puts your old output
  back when you switch the equaliser off or quit. It needs PipeWire with pw-dump and wpctl, and it installs
  nothing.
- Android: the Equaliser page filters the sound with Android's own sound effect (DynamicsProcessing), one for
  each audio session. It works with music and video apps that tell Android about their sound, and only while the
  sound goes to Bluetooth headphones. While it is on, Ruru keeps a small notification showing so Android does not
  stop it. An experimental switch also tries the whole sound output, which most phones do not allow. A phone
  without that sound effect says so.
- The equaliser has a graphic editor and a parametric editor of up to 20 bands, a response curve, a preamp that
  Ruru can set for you, a limiter, built-in presets, your own presets and AutoEq files in and out. Ruru
  remembers the preset for each pair of headphones.
- Settings longer than 8 KB (many saved equaliser presets) are now kept whole on the computer.

### Sleep

- Android: a new Sleep tab. It has a timer from 15 minutes to 6 hours and up to three sounds with a level each:
  white, pink and brown noise, rain, heavy rain, ocean, stream, wind, fireplace and fan. You can save a mix and
  bring it back with one tap. An alarm repeats on the days you pick, rings in the earbuds, on the phone or both,
  and has a chime, birdsong, a classic beep or the phone's own sound, with snooze. If nobody stops an earbud
  alarm within a minute, it rings on the phone as well. When the timer ends, the headphones can stay connected,
  disconnect or switch off. Android asks for your OK before Ruru can ring an alarm at the right minute. The
  sounds add about 2.6 MB to the app, and the app still has no internet permission.
- iPhone: the same Sleep tab. Sounds keep playing while Ruru is in the background. Alarms use AlarmKit on iOS 26.1
  or later, which rings through Silent mode and Focus. On earlier versions an alarm is a notification with a
  sound of up to 30 seconds, which Silent mode or a Focus can mute, and the tab says so. An iPhone cannot set Do
  Not Disturb or limit an app's volume, so those two choices are not offered there. The headphone steps of a
  night (noise cancelling off, touch lock, prompts off, and putting them back) run while Ruru is running. When
  you pick no sound, iOS may pause Ruru once the screen is off, and those steps then wait until you open it.
- Computers: a new Night page. Set a bedtime and a wake time, pick the nights, and choose the mode for the night
  and for the morning (noise cancelling, Aware, Off, or what it was before). Ruru switches the mode at those
  times while it is running, and switches to the night mode when the headphones connect after bedtime. On macOS
  and Linux, Ruru can now start when you sign in, without an admin password.
- Android: the night schedule runs on the phone. An exact alarm wakes Ruru before each step.
- iPhone: the night schedule switches the headphones only while Ruru is open. When Ruru is closed, you get a
  reminder at bedtime, and tapping it switches the mode.

### Everyday settings

- Favourite modes: a star on each listening mode. Once you have starred some, the tray menu lists only those.
- The time left on the battery shows in the sidebar and in the phone header, and a Mic muted chip shows while the
  microphone is muted.
- The Sound page and the Headphones tab show what is playing, with play, pause and skip buttons and a volume
  slider.
- Settings: a switch for touch controls, on headphones that report it. The QC Ultra Headphones (1st Gen) answer
  that they do not have it, so Ruru does not show the switch for them.
- A new Devices page lists the devices the headphones report as paired and shows which one is playing. Switch to
  this moves the sound to that device while the other device is playing something. Ruru never removes or forgets
  a device. The multipoint switch stays in Settings.
- Tools: Find my headphones plays a rising tone, quiet at first, and stops by itself after 30 seconds. Take the
  headphones off before you start. It is not offered on an iPhone yet.
- Tools: Mic check records 5 seconds from the microphone and plays it back, so you hear what the other person
  hears on a call. Nothing is saved. On Android, Ruru asks for the microphone permission when you start it. It is
  not offered on an iPhone yet.
- Tools: Lab reads what your headphones report, one item at a time, and lists it. It changes nothing on the
  headphones, and the list leaves out addresses and serial numbers.
- The Support chip says Tested, Experimental or Battery only for the headphones you have connected. Its Send a
  report button copies a report and opens the page where you paste it. About now has a table of every maker on
  every system.
- Settings and the phone's More tab have a Backup panel. Save a backup writes your equaliser presets and curve,
  sleep plan, alarms, saved mixes and night schedule to one file. Restore a backup shows how many settings the
  file holds and asks before it changes anything. A file that is not a Ruru backup changes nothing. Addresses,
  serial numbers and pairing keys are never in the file. It is on Windows, Mac, Linux and Android, not on an
  iPhone yet.

### Computers and phones

- Linux: Ruru now talks to BlueZ directly over D-Bus and no longer runs bluetoothctl.
- Windows: Ruru opens a headset by the Bluetooth service it lists, and a small helper (ruru-ble-win.exe, about 280
  KB) opens Bluetooth LE headsets such as JBL. The helper never pairs, unpairs or bonds.
- macOS: the Bluetooth helper opens other makers' headsets as well.
- Android: Ruru asks for the Nearby devices permission in one dialog. It looks for AirPods and Beats adverts only
  while Ruru is in front. It still has no internet permission.
- Phones have a bottom bar with Headphones, Sound, Sleep and More. A computer's sidebar lists only the pages that
  have something to show, and Ctrl+1 to Ctrl+6 switch between them.
- The first window opens at 1100 by 720, or at 92% of the screen's work area if that is smaller, in the middle of
  the screen.

### Fixes

- A big window now fills the screen. The pages grow with the window instead of stopping at 1000dp, and
  from a window about 1280dp wide the whole app (title bar, sidebar and pages) is drawn a little larger,
  up to a third larger on a 2560 pixel screen, so it no longer looks tiny. The equaliser sliders and the
  hint text keep a comfortable length.
- Windows: maximised, the window now reaches the edges of the screen. A dark strip of about 16 pixels
  was left along the right and bottom, which also pushed the caption buttons in from the edge.
- Windows: the first start of 0.2.0 could open at the smallest size. The build had left that size in the
  settings. Ruru ignores it now, and the build no longer writes any settings. A window is only
  remembered at a size under the default when you resized it yourself.

## 0.2.0 (25 November 2026)

- On a computer, Ruru now looks like a desktop app. A wide window has a sidebar with your headphones,
  the battery and two pages: Sound (listening modes and noise side by side, the equaliser below with a
  curve that shows its shape) and Settings. Ctrl+1 and Ctrl+2 switch pages. Narrow windows and phones
  are unchanged.
- On Windows, Ruru draws its own title bar in its own colours. Snapping, the shadow and resizing from
  the edges still work as usual.
- A new switch, Keep running in the tray, is on by default. Turn it off and closing the window quits
  Ruru.
- Check for updates now does the work on Windows and Mac. It looks for the newest version, downloads
  it, checks it, then asks if you want to install it and restart. Ruru still goes online only when you
  click the button. Linux and phones open the website.
- Windows: a new installer, Ruru-<version>-setup.exe, with the owl, a smooth progress bar and the
  percentage. It installs for your user only (no admin password), adds a Start menu shortcut and an
  entry in Settings > Apps, and removes an older MSI copy of Ruru first so you never end up with two.
  The .msi stays as the second download, and the old plain .exe is gone.
- Ruru opens faster on Windows: about 1 second from a click to the window, down from 1.5.
- The owl is new: a chubby ruru with black headphones, in the app, the tray, the installers, on phones
  and on the website.
## 0.1.3 (25 November 2026)

- Ruru now speaks 11 languages: English, German, French, Spanish, Italian, Dutch, Portuguese
  (Brazil), Japanese, Chinese (Simplified), Korean and Polish. It uses your computer's or phone's
  language.
- The website is in the same languages.

## 0.1.2 (25 November 2026)

- A new owl icon: a friendlier ruru face, in the app, the tray, the installers and on phones.
- Check for updates: a new button at the bottom of the window opens the Ruru website, which tells
  you if a newer version is out. Ruru itself still never uses the internet.
- Windows, Mac and Linux: the download is about a fifth smaller. Unused library code is left out,
  and Ruru works the same. Tested with real headphones on Windows.
- Mac: About Ruru in the menu now opens Ruru's window, which shows the real version number.
- Phones: a long headphone name now wraps onto a second line instead of being cut off.
## 0.1.1 (25 November 2026)

The first release: everything under 0.1.0, plus these changes.

- iPhone: control over Bluetooth LE is built. The QC Ultra Headphones (1st Gen) answer this way
  from a Windows PC, but the iPhone app hasn't been tried on a real iPhone yet, so it may not
  work. It opens only headphones this iPhone is playing through or has used before, checks their
  own Bluetooth address where iOS gives one, and says in plain words when pairing, permission or
  Bluetooth stops it.
- iPhone: Ruru no longer tries Apple's accessory channel (iAP2), which needs a protocol name Bose
  hasn't published. It uses Bluetooth LE instead.
- macOS: the window opens again. In 0.1.0 a renderer setting meant for Windows stopped it opening
  on a Mac, while the menu bar icon kept running.
- Linux: the .deb has a proper Maintainer line and the .rpm states its licence (MIT). The .deb
  needs Ubuntu 24.04, Debian 13 or newer.

## 0.1.0 (11 November 2026)

First version, tagged but not released: its Mac app couldn't open its window.

- Windows, macOS and Linux desktop app with a tray icon (battery level, quick mode switch).
  Tested on Windows with QC Ultra Headphones (1st Gen).
- Android app (2.4 MB, no internet permission) and iPhone app (demo mode; it can't control
  headphones yet).
- Listening modes, including adding and removing your own; noise cancelling level, Wind Block and
  Immersive Audio; the headphones' equaliser; shortcut button; self voice; multipoint; auto-off;
  auto play/pause; auto-answer; voice prompts.
- Demo mode with a simulated QC Ultra Headphones (1st Gen).
- Opening Ruru while it is already running shows its window instead of starting a second copy.
- Messages in plain words when a change fails or no headphones are found, including Android's
  Nearby devices permission.
- The connection report leaves out every Bluetooth address, the headphones' own included.
- Keyboard focus can be seen on every control; sliders read out their value.
- A Support Ruru button (Ko-fi) at the bottom of the window.
- The tray shows when the headphones are charging, and a notification says when a charge has
  finished or the battery is low.
- Bose protocol and session logic from Earshot (MIT), with the QC Ultra Headphones (1st Gen)
  profile corrected from a real unit: no live audio settings, 47-byte mode slots, auto-off.
