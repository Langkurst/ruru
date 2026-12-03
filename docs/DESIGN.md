# DESIGN.md: Ruru

Feel: a quiet, exact control panel for headphones that reads like a well-made desktop tool. Since 0.3.8 the
look follows Cursor (cursor.com, picked from designtaste.wtf in December 2026): a warm near-black, panels a
step lighter with hairline borders, pill buttons, small uppercase group labels with counts, two-line rows
with a status glyph, mono for figures and status lines, and a serif only for titles. Dark by default, light
follows the system.

Reference: Cursor's website and the app windows it shows (`designtaste.wtf/sites/cursor`). Take the look,
never its brand: no Cursor names, logos, artwork, fonts or orange. Borrowed detail kept from before: Apple's
alpha text ramp (secondary text is the ink colour at lower alpha, not a separate grey).

## Type

- **Mona Sans** (GitHub, SIL OFL 1.1), Regular 400, Medium 500, SemiBold 600: every label, sentence and button.
- **Ruru Mono** (Monaspace Neon Frozen by GitHub, SIL OFL 1.1, cut down and renamed because "Monaspace" is a
  reserved name; `tools/fonts/subset-accent-fonts.py`): figures that change (levels, dB, volume "8/31",
  battery "72%", times), the status line under the device name, counts in group labels, keyboard hints
  ("Ctrl 1"), the version, the activity line, the connection report and the Lab box. 12.5sp, never bold.
- **EB Garamond** (SIL OFL 1.1, cut down): page titles only (26sp on a computer, 24sp on a phone, Regular),
  the phone header's device name, and the no-headphones title. Never in a button, a row or a sentence.
- Sizes (sp): page title 26 serif; device name 15 / 600 (sidebar) or 24 serif (phone header); panel title
  14 / 500 in ink; group label 11 / 500 uppercase, letter spacing 0.08em, ink-3 (it is a heading, so it must pass contrast), with its count in mono;
  body 14 / 400, line height 20, tracking +0.2sp; small 12 / 400 in ink-3; mono 12.5 / 400.
- Figures sit in fixed-width, end-aligned slots, so nothing jumps as they change.
- Uppercase only for group labels. No italics.

## Colour

Named after the ruru (morepork): its night bush, its bark-brown feathers and its yellow eyes. The darks are
warm (brown-black), never blue-black.

| Name | Dark | Light | Use |
|---|---|---|---|
| night (page) | `#13120D` | `#F7F6F1` | window background, sidebar, bottom bar |
| bough (panel) | `#1A1914` | `#FFFFFF` | the page area and section panels |
| bark (raised) | `#25241E` | `#ECEBE4` | selected row, selected segment, secondary pill fill |
| hover | `#201F19` | `#F1F0EA` | hover and press tint on rows |
| frame | `#2A2923` | `#E6E4DC` | the recessed frame round app windows on the website |
| ink | `#EDECE6` | `#1A1914` | main text; never `#000` or `#FFF` |
| ink-2 / ink-3 / ink-4 | ink at 72% / 50% / 30% | ink at 74% / 62% / 36% | ink-2 secondary text; ink-3 hints and group labels (at least 4.5:1, checked by ThemeContrastTest); ink-4 only for decoration that is not needed to read the page: shortcut hints, slider ticks, idle rings |
| line | white 8% | black 9% | 1px panel borders |
| line-soft | white 5% | black 5% | dividers inside a panel |
| eye (accent) | `#E8C547` | `#D9AE12` | the active listening mode's dot, the active device's dot, links on the website, the owl's eyes |
| alarm | `#FF6B5E` | `#C23B3B` | battery at 15% or less, errors |
| calm | `#5BD08E` | `#1E8A5A` | the connected dot, a confirmed change |

The accent appears in at most two places on a screen. Switches, sliders and the primary pill are ink.

## Shape and surfaces

- Radius: **8** for panels, **6** for rows and inputs, **10** for app windows (and the phone frame on the
  website), **4** for the website's section panels and frames, a full pill for every button, chip, segmented
  control and switch.
- Borders: 1px at the line alpha. No shadows anywhere. No glass, no blur. The only gradient is the moving
  highlight of the shimmer (see Motion).
- Buttons: primary is an ink pill with night text (the one action a card expects); secondary is a bark pill
  with a 1px line; small pills are 26dp high, others 32dp (44 on the website's hero).

## Status glyphs and rows

- Every list row (listening modes, devices, shared profiles, sleep sounds) is: a 14dp glyph, the title in ink,
  an optional second line in ink-3 (12sp), and an optional end slot in mono ink-3 or a small pill.
- Glyphs: an empty ring (ink-4) for an idle choice; a filled eye-yellow dot with a soft eye-coloured halo for
  the active one; a spinner (eight short bars fading round, one turn a second) while a change is on its way;
  a ring with a tick when something finished.
- The selected row sits on bark. Hover and press use the hover tint.
- Group labels above rows: "CONNECTED 2", "NOT CONNECTED 3", "MODES 5" (the word comes from the strings, the
  uppercase from the style).

## Motion

- Signature curve: ease-out-quint `cubic-bezier(.23, 1, .32, 1)`. 300ms for things that move, 160ms for
  hover and press tints.
- **Pending and confirmed** (from Cursor's agent rows): when a change is sent (a listening mode, a device
  switch) its row shows the spinner and its second line or end slot shimmers ("Switching") until the
  headphones report it, then the glyph turns into the active dot (scale 0.6 to 1, 200ms, no overshoot). After
  3 s without an answer the row goes back and nothing else changes. A mode change then shows one mono
  activity line under the list: "Quiet confirmed by the headphones" and the time it took ("0.4 s").
- **Shimmer**: a soft highlight band (ink over ink-3) sweeps across the text once every 1.6 s, drawn in the
  draw step. Only on text that is waiting.
- **Lists stream in**: when a page opens, its panels rise 6dp and fade in, 40ms apart, 250ms each. Only on a
  page change, never on a value update.
- Nothing else animates unless the user did something. Battery and pushed changes from the headset update in
  place without animation. A slider's thumb glides (about 300ms) to a figure the headphones report.
- Sliders and scrubbers (volume, noise, equaliser bands, the Now Playing bar) go under the finger the moment
  they are pressed, with no touch slop, and follow the pointer's exact position, not the nearest step; only
  the value sent is rounded. On release the thumb settles on its step in about 150ms with a spring that does
  not overshoot. The thumb's place is read only while drawing, so a drag does not compose anything again. A
  finger that starts a page scroll across a slider lets it go and puts the value back.
- Everything that moves is a transform or an alpha in a graphics layer, or is drawn in the draw step (hover
  tints, the switch, the spinner, the shimmer, the toast fade). No animation reads its value in composition
  to set a size, an offset or a padding. Moves last 150 to 350ms.
- Reduced motion: Windows "Show animations" off, macOS "Reduce motion", or Android animator scale 0 sets every
  duration to 0; the spinner becomes a still ring of bars and the shimmer is off.

## Layout

- Under 880dp (phones, narrow windows): one column per tab, 360 to 520dp wide, panels stacked with 12dp
  gaps, 16dp padding, rows 40dp minimum (48dp on touch), and a bottom bar (see "Pages"). Headphones tab:
  headset header, listening mode, noise, equaliser. More tab: shortcut button, settings, about the
  headphones, then the switches for this system, version, updates, report and support. Each tab opens at its top.
- From a window about 1280dp wide the whole interface (title bar, sidebar, pages) is drawn larger by
  clamp(1 + (width - 1280) / 1280 * 0.35, 1, 1.35), so a big screen does not look tiny. The 880dp switch below
  is checked before this scale, which is 1 under 1280dp.
- From 880dp (a computer window, the default is 1100 x 720): a 264dp sidebar on night, and the page on
  bough beside it (1px line on its top and left edges, 10dp top-left radius, padding 22 / 32, the content
  fills the window; hint text stops at 460dp and the equaliser sliders at 480dp). Page title 26 in EB Garamond and one plain sentence in ink-3 under it.
  - Sidebar, top to bottom: owl 44dp beside the device name 15 / 600, and under it the status line in mono
    (calm dot, "Connected") followed by the support chip; then "Battery" with the figure in mono at the right and
    a 3dp bar; then the nav in two groups with uppercase labels: HEADPHONES (Sound, Equaliser, Library,
    Devices) and THIS COMPUTER (Settings, Tools, Night), each listed only when it has content. Nav rows are
    32dp, 6dp radius, 16dp line icons, the selected row on bark, and the keyboard hint ("Ctrl 1") at the end in
    mono ink-4. At the bottom: the update card (only while an update is checking, downloading,
    ready or failed; otherwise a "Check for updates" row) and "Ruru <version>  About  Support Ruru".
    About opens a page with the version, licence, demo switch, connection report and support.
  - Only what the headphones report is drawn. The sidebar's battery gets a second line, "about 14 h left", when
    the headphones give a time left (the QC Ultra 1st Gen does not). A small "Mic muted" chip (pill, 1px
    line, bark fill, ink-2 text) sits after the connected status only while the mic is muted. The phone header
    shows the same two, on one line. Next to them a support chip of the same look says "Tested", "Experimental" or "Battery only"
    (from `SupportTier.of(state, platform)`: Tested only for the QC Ultra Headphones (1st Gen) on Windows). Pressing it opens a
    card (8dp corners) under the name with one plain sentence; for Experimental headphones a link-style "Send a report" button
    copies the connection report and opens GitHub's new-issue page in the browser (the person pastes it; nothing is sent by Ruru).
  - Sound: a now playing strip first, one panel, one row: previous, play or pause and next (32dp round buttons, 1px line, glyphs drawn in the app, ink), what the headphones are doing in ink-2, then the volume
    slider with "8 of 31" in a fixed-width slot. A button the headphones do not list is not drawn, and there
    is no track title because the headphones send none. On a phone the buttons and the volume stack. Below it: Listening mode and Noise in two equal columns, the Equaliser full width below, with the
    response curve (2dp ink line, a hairline at 0 dB) on the left half and the sliders on the right.
    Panels here are one shade darker than the page (night in dark, #FAFBF9 in light).
  - No headphones (looking, not paired, Bluetooth off, an error): the owl, a 26 serif title, the
    sentence and the buttons, centred in the content area; the sidebar keeps the owl and the status.
  - Pages change with a cross-fade: the old page fades out in 150ms, the new one fades in over 250ms
    starting 80ms later and rises 8dp, ease-out-quint, and its panels stream in (see Motion). Reduced motion
    changes pages instantly.
  - Keyboard: Ctrl+1 to 7 (Command on a Mac) open the pages in the sidebar, top to bottom, whichever are
    listed; Tab goes through the sidebar first, then the page. The chosen page is kept while the app runs, also when the window is closed.
- No rows of equal cards, no stat tiles, no hero.
- The first window is 1100 x 720, or 92% of the screen's work area (the screen without the taskbar or
  menu bar) when that is smaller, centred. A remembered window is also kept inside the work area.

## Pages

One file per page in `ui/pages` (`SoundPage.kt`, `EqualiserPage.kt` and so on); a feature edits only
its own page file and adds its page to `PageAvailability.ShippedPages`.

| Page | Holds | Where |
|---|---|---|
| Sound | listening modes, noise, the headphones' own 3-band equaliser | when the headphones have any |
| Equaliser | the Pro EQ | Windows, Linux, Android |
| Night | the night schedule | every system |
| Devices | paired devices and "Switch to this" | when the headphones report paired devices |
| Settings | the headphones' settings and shortcut button, then the settings for this computer | when there are any |
| Tools | Find my headphones (while connected), mic check, Lab | where a tool works |
| Sleep | timer, sounds and alarms | phones (a bottom bar tab) |
| More | settings, about the headphones, updates, report, support | bottom bar only |

- A page appears only when it has content. Until its feature is built, a page file holds a plain
  placeholder (title, one sentence of what will be there, "This page isn't ready yet.") and the page is
  left out of the sidebar and the bar. Nothing is drawn that does not work.
- Devices lists each paired device (name, then "Playing now", "Connected" or "Not connected", and "this device"
  for the one running Ruru). A connected device that is not playing has one quiet button, "Switch to this". There
  is no remove, forget or clear anywhere in Ruru, and the page says so and points to the system's Bluetooth
  settings. The multipoint switch stays in Settings with the touch controls switch (shown only when the
  headphones report it).
- Tools holds one panel per tool, each with a sentence, a note and one button. Find plays a rising tone that
  starts quiet, gets louder over 6 s and stops by itself after 30 s; it is listed only while connected and
  stops when the page is left. Mic check records 5 s, plays it back and keeps nothing; Windows (and often
  other systems) switch the headphones to call quality while it records, and the panel says so. On a phone
  both panels sit in More. The iPhone has neither yet, so it shows neither. The Lab panel (any headphones Ruru has a
  session for; not AirPods or Beats) runs the session's read-only scan, GET only through the write guards, and lists what it
  read in a scrolling box (addresses masked); Copy report puts the list on the clipboard.
- About has a "What works where" table beside the version panel: every maker against every system, from `SupportMatrix` (the
  same data the README and the site are generated from). A phone shows only its own system.
- A pairing question (Skullcandy Crusher) covers the window: a title, one sentence, the six-digit code in 20sp with wide
  letter spacing (when there is one), then Not now and Pair. Nothing pairs until Pair is pressed.
- About stays at the foot of the sidebar, next to the version.
- Bottom bar (phones and windows under 880dp): up to four tabs, in this order: Headphones, Sound (the
  Pro EQ, only where the Equaliser page exists), Sleep (phones), More. A tab appears only if it has
  content, so today the bar is Headphones and More, and it is hidden if only one tab is left. 56dp
  high on night, with a 1px line on top, an icon (22dp, drawn in the app, no icon font or emoji) over
  the name. The chosen tab is ink, the others ink-3. No accent colour and no marker. On a phone the
  bar sits above the system's gesture or navigation bar, on the same colour.

## Equaliser page

Top to bottom, up to 880dp wide: a status panel (the on/off switch, one line of state, and when something is
needed first, one sentence and one button), the response curve, then one panel with the preset menu (built in,
saved; Save as, Rename, Delete with a confirm, Import AutoEq file, Export), the Graphic / Parametric switch, the editor
and the preamp. The curve runs 20 Hz to 20 kHz on a log axis with a 0 dB line and labels at 50, 200, 1k, 5k and 10k. It shows at
least 12 dB either way and grows when the sum needs more. Graphic is ten vertical sliders in 0.5 dB steps, -12 to +12 dB.
Parametric is a list of bands (on, type, frequency, gain, Q, Remove) and an Add button, up to 20. The preamp is set
automatically (headroom, so boosts cannot clip) unless switched off; the limiter row appears only where the backend has one
(Windows has none). On a phone or in a narrow window it is the same in one column and the band rows take two lines.

On Windows the page is always listed, so people find out it exists. Without Equalizer APO it shows its plain
setup state with a button that opens APO's website (Ruru downloads nothing). On a Mac and an iPhone there is no page: one
sentence under the headphones' own 3-band equaliser says why.

### Shared profiles: Browse, Share, Add this profile, the drop zone

- The preset panel's buttons start with "Browse the shared library" and end with Share. Browse goes to the Library page: a row
  right under Equaliser in the sidebar (where the equaliser exists), and on a phone a card at the top of the Sound tab ("Shared
  library", one line, a chevron) that opens the page one step in, with Back. A fifth bottom tab was rejected: five tabs leave
  72dp each at 360dp, tight for the longer tab names in other languages. The page asks the library only when it is opened and lets go
  of it when it is left. Title and one sentence, Ruru (40dp) at the right, a search box, an All headphones switch (off, with
  "Showing profiles for <maker model>", while headphones are connected), then one 6dp-radius row per profile: title, headphones,
  credit (AutoEq or the person who shared it), a 112 x 40dp curve on a fixed 9 dB scale, the upvote count, Upvote and Add. Upvote
  answers at once (outlined with an up arrow, then filled and "Upvoted", the count one higher) and is taken back with a short
  plain sentence if the library does not answer. Offline, an empty list or an empty search is one plain sentence and one action
  (Try again, Show all headphones, Clear search), with a 72dp Ruru that blinks slowly.
- Press feedback: every button and row dips to 0.96 (rows 0.985) on a press and springs back in about 150 ms with a little overshoot,
  one modifier (`pressSpring`) in a graphics layer. Ruru reacts a little: the Upvote arrow pops and a small owl by the count
  blinks as an upvote goes in, and the owl by the title hops once when Add is pressed. Draw step only; with reduced motion nothing
  moves; nothing animates while the page is idle or off screen.
- Every way of adding a profile (a file, a pasted code, a drop, a link, the library) ends at one card, "Add this profile?",
  drawn over the whole window: the name, where it was made, the curve exactly as it will play, and, if it had to change, a
  short note (boosts held to 12 dB, the first 20 bands kept, the preamp lowered so the loudest point stays at 0 dB). Cancel
  or Add; Escape and Enter work. Nothing changes until Add; then the curve eases to the new sound and says Imported.
- Dragging a file over a computer window fades a drop zone in over the Equaliser page's curve: a flat veil, a 1.5dp ink ring
  with two fainter rings round it, and "Drop to add this profile". Only opacity, scale (98.5 to 100%) and 6dp of lift move, on a
  spring driven by the frame clock; with reduced motion it just appears. Any other file gets the same zone with no ring and the
  sentence "Ruru can add .ruru-eq and AutoEq files".

## Favourite modes

Each mode row ends with a 16dp star (drawn in the app, ink at 50% until it is a favourite or hovered, filled
when it is a favourite). Never the accent. The tray's quick
list shows only the favourites once any are set, and every mode until then.

## Product animation

Switching listening mode: the spinner on the chosen row while the command is on its way, the yellow dot
settling on it when the headphones confirm, and the activity line with the time it took. That is the one
thing the app shows off. The website plays the same thing by itself in its live app window.

## Words

Plain labels the Bose app's owners already know (Listening mode, Noise cancelling, Wind Block,
Immersive Audio, Self voice, Multipoint, Auto-off). One factual sentence where a control needs
explaining. NZ English. No slogans, no exclamation marks, no em dashes, no middle dots.

## Never

Inter, Geist, Instrument Serif, Space Grotesk, Fraunces or Newsreader; Cursor's name, logo, fonts or orange;
`#000` text; framework default easing; shadows on cards; blue-black or cream pages; italics; uppercase
anywhere but group labels; serif in buttons, rows or sentences; 01 / 02 / 03 markers; animation on load
outside the page stream-in and the website's demo; purple to blue gradients; emoji icons; Bose's logo,
artwork or product photos.
