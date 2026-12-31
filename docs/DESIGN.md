# DESIGN.md: Ruru

Feel: Ruru on a glowing dial in a dark room. The look is called Night watch (picked by the maker on 30 December 2026) and
the app and the website share it: near-black, one ember orange, one amber, big calm figures, and a 3D goose that is the
control, not a decoration. Dark by default, light follows the system; the dial's card is dark in both.

Reference: Outcrowd's audio app concept (Dribbble 27937629) for the cards, tiles and hatched fills. Take the look, never
its artwork, wording or brand.

## Type

- **Ruru Gothic** (TeX Gyre Adventor by GUST, cut down and renamed as its licence asks; `tools/fonts/make-app-fonts.py`),
  Regular only: page titles, the big figures and mode names, mode tiles, the short name in the top bar.
- **Figtree** (SIL OFL 1.1), Regular 400, Medium 500, SemiBold 600: every label, sentence, button and figure in a row.
  Figures that change use tabular numbers, so nothing jumps.
- **Ruru Mono** only for the connection report and the Lab box, where columns must line up.
- Sizes are in `RuruType` (`ui/Theme.kt`): `big` 34 for the figures, `page` 30 (24 on a phone), `head` 26, `title` 20, `tile` 15,
  `body` 14, `group` 13, `small` 12.5.
- Sentence case everywhere, group labels too. No capitals for effect, no italics.

## Colour

| Name | Dark | Light | Use |
|---|---|---|---|
| night (page) | `#080808` | `#F1EFF0` | window background, top bar, page area |
| bough (card) | `#131112` | `#FFFFFF` | cards, the player bar |
| bark (raised) | `#2A2829` | `#E6E3E4` | mode tiles, selected segment, secondary buttons |
| hover | `#1F1D1E` | `#F0EEEF` | hover and press tint on rows |
| ink | `#FFFFFF` | `#131112` | main text |
| ink-2 / ink-3 | `#C9C6C7` / `#9C9899` | `#4A4748` / `#625E5F` | secondary text; hints and labels (at least 4.5:1, checked by ThemeContrastTest) |
| eye (ember) | `#FD4A22` | `#FD4A22` | the noise ring, the equaliser's field, switches that are on, the song's progress, links |
| amber | `#FFC51F` | `#FFC51F` | the volume ring, the equaliser's zero line, a favourite's star |
| lamp | `#FFFFFF` | `#131112` | the open page's tab, the mode that is on, play and pause |
| alarm | `#FF7D93` | `#B3123A` | battery at 15% or less, errors |
| calm | `#5BD08E` | `#1E8A5A` | the connected dot, a confirmed change |

Ember means noise, sound and "on"; amber means volume. Keep the two apart.

## Shape and surfaces

- Cards: 20 to 24dp corners and one hairline that is brighter at the top left. No shadows, no glass, no blur.
- Buttons and segmented controls on a computer: 8dp corners. Round buttons only for an icon alone. Tiles 12dp.
- Hatching (diagonal lines) marks what is filled or free: under the equaliser's curve, the song's progress, the "Add a mode" tile.

## Status glyphs and rows

- Every list row (listening modes, devices, shared profiles, sleep sounds) is: a 14dp glyph, the title in ink,
  an optional second line in ink-3 (12sp), and an optional end slot in mono ink-3 or a small pill.
- Glyphs: an empty ring (ink-4) for an idle choice; a filled eye-yellow dot with a soft eye-coloured halo for
  the active one; a spinner (eight short bars fading round, one turn a second) while a change is on its way;
  a ring with a tick when something finished.
- The selected row sits on bark. Hover and press use the hover tint.
- On a phone's list of modes a row sits 6dp in from the edges and reads: the glyph level with the
  name (14sp Medium), a second line in ink-3 ("Built in" for a built-in mode, the summary such as "Noise 7, Wind
  Block" for the person's own) and, at the end level with the name, the favourite star or, while the headphones
  are asked, "Switching" shimmering in mono.
- Group labels above rows, in sentence case with a count: "Connected 2", "Not connected 3", "Modes 5".

## Motion

The controls and touches below take their numbers from one object, `Motion` (`ui/Motion.kt`). Every token in it is
used; a token that nothing uses is deleted. Some older animations still hold their own numbers (listed under the
table), and the website's live app window has its own timings.

| Token | Value | Used for |
| --- | --- | --- |
| fast | 120ms | hover and press tints, the press dip, the thumb of a slider fading in |
| base | 180ms | a rolling figure, the active dot |
| panel | 300ms in, 200ms out | things that move after a click: a panel opening, the status strip |
| tick | 250ms | a confirmed tick drawing itself |
| hold | 600ms, drains in 200ms | a hold-to-confirm ring filling and emptying |
| reduced fade | 100ms | the longest a fade lasts under reduced motion |
| ease-out | `cubic-bezier(.16, 1, .3, 1)` | the default for anything that arrives |
| exit | `cubic-bezier(.4, 0, .2, 1)` | things that leave |
| pop | `cubic-bezier(.34, 1.45, .64, 1)`, 200ms at most | the star when it is saved |
| snap | spring, damping 0.97, stiffness 840 | coming back after a press |

Still outside `Motion`, as they were before it existed (they move to it when they are next touched):

- `Scrub.kt`: the slider thumb's own springs, damping 1.0 at stiffness 400 (gliding to a figure the headphones report)
  and 1500 (settling on its step after a release). It has no token because it is a spring of its own kind.
- `Status.kt`: the spinner turns once a second (`tween(1000)`), the shimmer sweeps once every 1.6s, and a page's panels
  rise in 250ms (`tween(250)`).
- `DropZone.kt` and `VotePill.kt`: the drop zone's spring and the vote pill's roll and arrow, each with its own
  durations. The owl's timings are in `OwlPose.kt` (see The goose's portrait, below).

The rules that keep it smooth:

- An animated value is read in a graphics layer or a draw step, never in composition, and only transforms and alpha
  move. `MotionRecompositionTest` counts how often each animated control composes while it animates: the switch, the
  slider and its number chip, the pill, a rolling figure, the star and the press dip. Each test fails when its control
  reads its animated value in composition (tried on every one).
- Every animation can be interrupted. They are `Animatable` or `animate*AsState`, so a second press starts from where
  the first one is.
- Reduced motion (Windows "Show animations" off, macOS "Reduce motion", Android animator scale 0) turns every move
  off. A fade stays, under 120ms. The spinner becomes a still ring of bars, the shimmer is off, and a hold ring
  still fills because it is the progress itself.
- Nothing runs while the app is idle. Battery and changes the headphones push update in place without animation.

### The goose's portrait

`OwlMark.kt` draws its head and neck in front of a dark disc, in a 400 by 400 cell scaled to the size asked for. At 40dp or less the face is a little larger
and has no fine highlight. `OwlMark` and `OwlPainter` draw it still. The names are from when it was an owl. Its face never changes: no blinks, no
smile. Where the pose says the eyes shut, the head goes down a little instead.

`OwlPose.kt` is the pure model: a mood, a reaction and `owlPose(mood, timeMs, reaction, reactionTimeMs, reducedMotion)`, which gives the
numbers for one frame. `RuruOwl` runs it with one frame clock and reads the time only in the draw step, so a moving owl composes nothing
(`OwlMotionTest` counts). The clock runs only while the owl is in composition, so it stops when its page or row goes. With reduced motion
there is no clock: the owl is its mood's still pose and ignores reactions.

| Mood | Where | Eyes and motion |
| --- | --- | --- |
| Awake | the default, and any other listening mode | open; blinks every 3.8 to 5.2s (close 110ms, open 140ms) |
| Quiet | the Quiet mode | shut in a calm curve; breathes, height 1.00 to 1.02 over 3.2s, ease in and out |
| Aware | the Aware mode | one lid down; looks left, middle, right, each hold 1.4s, each move 260ms; the right brow lifts while it looks right |
| Immersion | the Immersion mode | open with lids at 0.3; bobs 3% up and tilts 3 degrees each way at 100 bpm; the cup dots pulse |
| Sleeping | no headphones found, Bluetooth off, an error | headphones off, shut eyes, breathes over 4s, a "z" rises 30 units and fades every 2.4s |
| Searching | looking for or connecting to headphones | eyes sweep left and right over 1.6s with a 5 degree tilt |
| Asleep | headphones connected but in standby or off the head | as Sleeping with the headphones on; not wired yet, the app does not know this state |

A change of mood crosses the eyes over in 180ms. The owl by the headphones' name (top bar 34dp, phone header 36dp, and 96dp on the
no-headphones page) follows the phase and the current listening mode. Reactions play on top of the mood and end by themselves:
**hop** (an upvote goes in, a profile is added: a 90ms rise, a springy landing, a squash of 0.92 by 1.05 for 120ms), **squint** (a
favourite is saved: happy eyes and stronger cheeks for 600ms) and **nod** (the headphones confirm a change: a 0, 6, 0, 4, 0 degree
tilt about the feet over 520ms). `OwlReactions` (`LocalOwlReactions`) carries them from where they happen to the device owl.

What the person sees:

- **Pending and confirmed** (from Cursor's agent rows): when a change is sent (a listening mode, a device switch) its
  row shows the spinner and its second line or end slot shimmers ("Switching") until the headphones report it, then
  the glyph turns into the active dot (scale 0.6 to 1, base). After 3s without an answer the row goes back and
  nothing else changes. A mode change then draws a tick at the end of the row (250ms, the stroke grows along its
  path) and shows one mono activity line: "Quiet confirmed by the headphones" and the time it took ("0.4 s"). The
  tick belongs to the headphones' answer, never to the press.
- **Status strip**: one flat row at the top of the phone Headphones tab. It says
  one thing at a time, and only what the app already knows: connecting (spinner), a mode change waiting (spinner,
  "Switching to Quiet"), a battery under 15% and not charging, or "Connected" with a tick for 3s after the
  connection comes up. Its height is kept for as long as it shows, so nothing below it moves while it fades; inside
  that height only its opacity and a 6dp lift move. The content below does step down by the strip's 34dp once when it
  appears and steps back up once when it has gone; it does not move in between. The phone header already says "Connected", so there the strip
  leaves the tick out and it is said once. The status of asleep or off the head is not shown, because the app does
  not know it.
- **Status**: the phone header and the Devices page show the word Status (small, ink-3) over its value.
  A LAST SEEN beside it is left out until Ruru records when the headphones were last connected.
- **Number chip**: while a Volume or Noise cancelling slider is held, its figure sits above the thumb in an ink chip
  that fades in (fast) and out (160ms). It stays inside the track at both ends.
- **Rolling figures**: a figure rolls (old digit up and out, new digit up from below, base) only when the person
  pressed something. While dragging, and for a figure the headphones pushed, it changes at once. Only a digit that
  changes rolls; any other character (the Japanese 中, the Korean 분) is plain text at its own width. A second change
  while a roll runs carries on from where it is.
- **Segmented pill**: each place is as wide as its word needs, with the same room either side, so a long word in
  German keeps at least 6dp clear of the border at 320dp. The filled block glides to the new option in 240ms on ease-out while the labels cross-fade. With
  reduced motion the block does not travel: the old place fades out and the new one fades in, within 100ms.
- **Star and switch**: saving a favourite pops the star (0.85 to 1, pop curve, fill at once); un-saving only fades. A
  switch's thumb widens by a fifth while it is pressed, towards the middle of the track.
- **Press**: a button, row or pill dips to 0.96 in fast and comes back on the snap spring.
- **Hold to confirm**: Remove a mode, Reset to flat and Delete a profile can be done directly by holding the button for
  0.6s. A ring fills round the button as you hold; let go early and it drains (200ms) and nothing happens. A
  press that ends early is the ordinary click, which opens the question for all three. The keyboard (Enter, Space)
  and a screen reader's activate take that same route, so they ask the question too and never act at once. The
  question sits where the button was (for Reset to flat on the Sound tab, in the title row where its link was),
  takes the focus on Cancel, and gives it back to the button when it is cancelled.
- **Explaining lines**: Wind Block and Immersive Audio each have one plain 12sp ink-3 line under them saying what
  they do.
- **Time track** (Now playing): evenly spaced ticks, 5dp apart. The played ones are ink-2 and the rest are ink at 40% (dark) or 52% (light), which is at
  least 3:1 on night (`ThemeContrastTest`). On a
  computer the time under the pointer shows in a small ink chip above the ticks. From one to 59 minutes left, the
  time left reads whole minutes rounded down (2:12 left is "2 min left") if the track keeps 120dp, and "-11:02" if not. Dragging, tapping and the
  keyboard seek as before.
- **Shimmer**: a soft highlight band (ink over ink-3) sweeps across the text once every 1.6s, drawn in the draw step.
  Only on text that is waiting.
- **Lists stream in**: when a page opens, its panels rise 6dp and fade in, 40ms apart. Only on a page change, never on
  a value update.
- Sliders and scrubbers (volume, noise, equaliser bands, the Now Playing bar) go under the finger the moment they are
  pressed, with no touch slop, and follow the pointer's exact position, not the nearest step; only the value sent is
  rounded. On release the thumb settles on its step with a spring that does not overshoot. A finger that starts a page scroll across
  a slider lets it go and puts the value back.

Each touch has a test that runs the animation on a manual clock and saves frames to `shots/motion-*.png` (not
committed): `MotionTouchesTest` (chip, rolling figures, pill, star, switch, press), `MotionHoldTest` (tick, hold),
`MotionStatusTest` (strip, STATUS) and `MotionTrackTest` (time track).

## Layout

- Under 880dp (phones, narrow windows): the same flat look as the computer, in one column per tab, edge to edge
  with 16dp side padding, and a bottom bar (see "Pages"). Every tab is a stack of `PanelStyle.Section` sections
  with full-width hairlines between them and a group label as each heading; no cards. Rows
  are 48dp minimum (touch). A control row's label column is 104dp under 480dp so the control keeps room. The page
  header is 48dp: the page name in 17 / 600 sans, the same end slot as on a computer. The headphones header is the
  owl (36dp), the short name in 17 / 600 sans (two lines at most), the status line with the chips under it, then
  the battery line. Headphones tab: now playing (the buttons sit under the progress row), volume, the listening modes with
  the "Built in" and "Your modes" groups and two-line rows as on a computer, an outlined "Add a mode" pill under
  them, then noise and the equaliser as control rows. Sound tab: the Pro EQ page, with the shared library as one flat
  row with a chevron at its top. Sleep tab: timer, sounds and alarms as sections. More tab: shortcut button,
  settings, about the headphones, then the switches for this system, version, updates, report and support. Each
  tab opens at its top.
- From a window about 1280dp wide the whole interface (title bar, top bar, pages) is drawn larger by
  clamp(1 + (width - 1280) / 1280 * 0.35, 1, 1.35), so a big screen does not look tiny. The 880dp switch below
  is checked before this scale, which is 1 under 1280dp.
- From 880dp (a computer window, the default is 1240 x 800): the title bar, a 60dp top bar, the page, and the player bar in
  a card along the bottom. Pages are cards on night with 12dp between them.
  - Title bar: 40dp, the word "Ruru" centred in ink-3, the three caption buttons at the right.
  - Top bar, left: the owl, the short name ("Bose QC Ultra"; only a name that starts with a maker Ruru knows is shortened, and
    a later generation keeps its marker), the status line, the support chip and "Mic muted" while the mic is muted. The full
    name is in Settings and is the accessible name.
  - Top bar, middle: the pages (Sound, Equaliser, Library, Devices, Settings, Tools, Night), each only when it has content.
    The open page is a lamp tab. Under 1080dp only the open page keeps its name; the others are icons with a tooltip.
  - Top bar, right: the battery with "about 14 h left" when the headphones say so, a round Suggestions and bugs button, and a
    round button for About (version, licence, updates, demo switch, connection report, support).
  - The update card sits in the bottom right corner, only while an update is checking, downloading, ready or failed.
  - The support chip comes from `SupportTier.of(state, platform)`: Tested only for the QC Ultra Headphones (1st Gen) on
    Windows. Pressing it opens a card with one plain sentence; for Experimental headphones a "Send a report" button copies the
    connection report and opens GitHub's new-issue page (the person pastes it; nothing is sent by Ruru).
  - Sound: the dial, the modes, the noise extras and the equaliser. Three columns from 1120dp (dial | modes over noise |
    equaliser), two from 760dp with the equaliser under them, else one.
    - The dial (`ui/NightDial.kt`) is the noise control. A picture of the room for each level from 0 to 10, the ember ring
      lit up to the level, and a bead to drag; pressing the ring, or the arrow keys, does the same. The amber ring inside it
      shows the volume, which is set in the player bar. A built-in mode's level can't be changed on some headphones: then
      the bead is a small dot and the dial is read-only.
    - The goose is drawn live (`ui/dance/`), as one list of about 3,800 triangles a frame, made off the UI thread (about 0.2 ms on a computer). The head
      never moves while it dances: that is the joke, and a test holds it. Auto (the default) listens, with one move that fits the genre for 8 of every
      48 seconds; Full dance dances whenever music plays; Chill only idles; Off takes it off the dial. A genre none of the eight dances fits is only
      listened to. A press dances until the next song, and each press after that is the next dance. It idles at 30 frames a second and dances at the
      screen's own rate. Asleep, its eyes stay open and the neck slowly gives way. Aware makes the neck longer, Quiet a little shorter.
    - Wings, legs and ear pads are painted before the body, so where they meet it the edge is the body's own. Everything else goes far to near.
    - The shape, the light and the scripts are in `art/goose`.
    - On a phone the same card sits at the top of the Headphones tab, 330dp high.
    - The modes card names the mode that is on, says "Can't be changed." with a "Make your own mode" link for a built-in one,
      and has Remove for the person's own, which asks in the same card. Modes are tiles; the one that is on is a lamp tile.
      The editor opens in this card. The line after a confirmed change sits under it.
    - The equaliser card shows the largest change as its title and a curve over three handles, with "Reset to flat".
  - Every other page: a 30sp title, then cards up to 940dp wide in the middle of the window. A setting's hint is its second line.
  - No headphones (looking, not paired, Bluetooth off, an error): the owl, a title, one sentence and the buttons, centred.
  - Pages change with a cross-fade: the old page fades out in 150ms, the new one fades in over 250ms starting 80ms later and
    rises 8dp, ease-out-quint. Reduced motion changes pages instantly.
  - Keyboard: Ctrl+1 to 7 (Command on a Mac) open the pages in the order of the top bar; Tab goes through the top bar first,
    then the page. The chosen page is kept while the app runs, also when the window is closed.
- No rows of equal cards, no stat tiles, no hero.
- The first window is 1240 x 800, or 92% of the screen's work area (the screen without the taskbar or
  menu bar) when that is smaller, centred. A remembered window is also kept inside the work area.

### Player bar

The player is the hero of a music app, so it is on every page and not only on Sound. On a computer it is one card along the bottom of the
window, 84dp high. It shows while the headphones are
connected and there is a song, or the headphones list transport buttons or a volume.

- Left, a third of the width: the cover (52dp, 6dp corners, fades in 180ms when the song changes) and the title (14 / 500, scrolls only when too long) over
  "artist, album" (12 / 400 ink-3). With nothing playing it says "Nothing playing" in ink-3 and keeps the cover's note.
- Middle, half of the width: previous, play or pause and next, centred, then the time track under them (an ember hatched bar, with scrubbing and
  "2 min left" as the Now playing card, up to 520dp wide). Play or pause is the one ink pill (36dp, night glyph); previous and next are
  30dp outlined circles. Every button has a 40dp tap area, 48dp on a phone. This is the order and place that Spotify, Apple Music and
  YouTube Music use, so nobody has to learn it.
- Right, a third: a small speaker, the volume slider and "22 of 31". It steps aside under 720dp.
- A button goes to the playing app first and to the headphones' own transport only when the app will not take it, as the card does. Nothing
  new is sent to the headphones.
- On a phone (under 560dp) the bar is one slim 64dp row: cover (40dp), the words, and the three buttons, above the bottom tabs on every tab
  except Headphones, which already opens with the full card. The track and the volume stay on the Headphones tab.
- The Sound page's own NOW PLAYING section is not drawn on a computer, so the song is written once. The headphones' volume row stays there.
- Kept free for later, off by default: a calm, moving effect behind the cover and words. The bar draws nothing but its own content, so one
  can sit behind it without changing the layout.

## Pages

One file per page in `ui/pages` (`SoundPage.kt`, `EqualiserPage.kt` and so on); a feature edits only
its own page file and adds its page to `PageAvailability.ShippedPages`.

| Page | Holds | Where |
|---|---|---|
| Sound | the noise dial, listening modes, Wind Block and Immersive Audio, the headphones' own 3-band equaliser | when the headphones have any |
| Equaliser | the Pro EQ | Windows, Linux, Android |
| Night | the night schedule | every system |
| Devices | paired devices and "Switch to this" | when the headphones report paired devices |
| Settings | the headphones' settings and shortcut button, then the settings for this computer | when there are any |
| Tools | Find my headphones (while connected), mic check, Lab | where a tool works |
| Sleep | timer, sounds and alarms | phones (a bottom bar tab) |
| More | settings, about the headphones, updates, report, support | bottom bar only |

- A page appears only when it has content. Until its feature is built, a page file holds a plain
  placeholder (title, one sentence of what will be there, "This page isn't ready yet.") and the page is
  left out of the top bar and the bottom bar. Nothing is drawn that does not work.
- Devices lists each paired device (name, then "Playing now", "Connected" or "Not connected", and "this device"
  for the one running Ruru). A connected device that is not playing has one quiet button, "Switch to this". There
  is no remove, forget or clear anywhere in Ruru, and the page says so and points to the system's Bluetooth
  settings. The multipoint switch stays in Settings with the touch controls switch (shown only when the
  headphones report it).
- Tools holds one panel per tool, each with a sentence, a note and one button. Find plays a rising tone that
  starts quiet, gets louder over 6 s and stops by itself after 30 s; it is listed only while connected and
  stops when the page is left. Mic check records 5 s, plays it back and keeps nothing; Windows (and often
  other systems) switch the headphones to call quality while it records, and the panel says so. On a phone
  both panels sit in More. The iPhone has neither yet, so it shows neither. The Lab panel, titled Headphones report (any headphones Ruru has a
  session for; not AirPods or Beats) runs the session's read-only scan, GET only through the write guards, and lists what it
  read in a scrolling box (addresses masked); Copy report puts the list on the clipboard. Review and send shows the whole
  report in a second scrolling box with a note; only Send copies it and opens the Headphones report form (Back closes the box).
- About has a "What works where" table beside the version panel: every maker against every system, from `SupportMatrix` (the
  same data the README and the site are generated from). A phone shows only its own system.
- A pairing question (Skullcandy Crusher) covers the window: a title, one sentence, the six-digit code in 20sp with wide
  letter spacing (when there is one), then Not now and Pair. Nothing pairs until Pair is pressed.
- About opens from the round button at the end of the top bar.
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

### Shared sound settings: Browse, Share, Add this sound setting, the drop zone

On screen the word is "sound setting", or "setting" once that is clear. Code, file names and the .ruru-eq format still say profile, and so do the notes below.

- The preset panel's buttons start with "Browse the shared library" and end with Share. Browse goes to the Library page: a row
  right after Equaliser in the top bar (where the equaliser exists), and on a phone a flat row at the top of the Sound tab ("Shared
  library", one line, a chevron) that opens the page one step in, with Back. A fifth bottom tab was rejected: five tabs leave
  72dp each at 360dp, tight for the longer tab names in other languages. The page asks the library only when it is opened and lets go
  of it when it is left. On a computer the header holds a search box; under it one slim row has the sort tabs and the filters, then one flat two-line row per
  profile with hairlines between them: title, then "headphones, credit" (AutoEq or the person who shared it) in ink-3, and at the end a
  112 x 40dp curve on a fixed 9 dB scale, the upvote count, Upvote and Add as small outlined pills. On a phone the header has a Back arrow and
  the title, then the search box, the sort tabs and the filters take a row each, so the first group starts within 300dp of the top. Upvote
  answers at once (outlined with an up arrow, then filled and "Upvoted", the count one higher) and is taken back with a short
  plain sentence if the library does not answer. Offline, an empty list or an empty search is one plain sentence and one action
  (Try again, Show all headphones, Clear search), with no picture.
- Hearing a profile: every row starts with a 34dp round play button (48dp to press on a phone). While its profile plays, the button is ember with pause bars and a
  ring that runs down over 30 seconds, and the row keeps the hover tint. From a page width of 960dp the list shares the page with the booth, 1.28 to 1, and the page may be
  1400dp wide. The booth is one card: what is playing and the seconds left, the profile's name in the head size, where it was made and who by, the ember panel, then Keep it
  (the one filled button), Put mine back and the upvote. The top and the foot keep one height, so the panel doesn't move when a profile starts. Narrower than 960dp, and on a
  phone, the booth is a bar under the list with the name, the seconds left and the two buttons, so the row that was pressed doesn't move.
- The ember panel runs from 20 Hz to 20 kHz, so bass, mid and treble are a third each, and 12 dB up and down. Amber is no change, the dark line is the person's own sound, the
  white line over slanted lines is what plays. When the headphones' own bass, mid and treble stand in for a profile, the white line is still what plays, the profile's own
  curve is dashed, and a line under the buttons says it is a close match. A new curve eases in from the last one over 300 ms, or at once with reduced motion.
- The filters are the same at every width: one menu for the sound tags, one for the music tags, and Saved, with a chip to take off for one uploader or All
  headphones while the list is set to it. A search or tag that matches nothing made for the connected headphones offers Show all headphones and stays on. While the list is narrowed to the connected headphones it
  has three groups: made for them, for any headphones, and a last row that opens the rest. When no owner has shared one for them, a hatched tile says so and offers Share mine
  (and Test my headphones, where the page is given a test to open). A list with no groups (All headphones, one uploader, Saved) is one run of rows.
- Press feedback: every button and row dips to 0.96 (rows 0.985) on a press and springs back in about 150 ms with a little overshoot,
  one modifier (`pressSpring`) in a graphics layer. The upvote's arrow is an outline that fills in: it rises
  2dp and lands as an upvote goes in, dips as one is taken back, and the count rolls. Draw step only; with reduced motion nothing
  moves; nothing animates while the page is idle or off screen.
- Every way of adding a profile without hearing it (a file, a pasted code, a drop, a link, Add in the library) ends at one card, "Add this sound setting?",
  drawn over the whole window: the name, where it was made, the curve exactly as it will play, and, if it had to change, a
  short note (boosts held to 12 dB, the first 20 bands kept, the preamp lowered so the loudest point stays at 0 dB). Cancel
  or Add; Escape and Enter work. Nothing changes until Add; then the curve eases to the new sound and says Imported.
- Dragging a file over a computer window fades a drop zone in over the Equaliser page's curve: a flat veil, a 1.5dp ink ring
  with two fainter rings round it, and "Drop to add this sound setting". Only opacity, scale (98.5 to 100%) and 6dp of lift move, on a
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

## Website

The website has its own look, **Night watch** (December 2026). The app still has the look described above until its turn comes. The
website's tokens, type and dial are in `site/night.css`; its sections are in `site/styles.css`. Dark only.

- **Reference:** outcrowd.io, measured: near-black page, one orange, Avant Garde style headlines, a centred headline under a beam of
  light, small panels of the product floating beside it. Values and structure only, never their words, pictures or logos.
- **Type:** Ruru Gothic for headlines (TeX Gyre Adventor, cut down and renamed, GUST licence in `site/fonts/`), Figtree for the rest
  (SIL OFL 1.1). A 0.4 to 0.8 px stroke in the text colour stands in for the medium weight the family doesn't have.
- **Colour:** page #080808, cards #121112, controls #2a2829, card edge #353233, text white, #bdbabb and #969293. Ember #fd4a22 is for
  the one main button, the dial and ticks. Amber #ffc51f is the owl's eyes and the light. On ember, text is #1d0701.
- **The dial is the page.** The owl sits inside a real 3D noise dial, drawn in Blender (`art/night/`). There is one picture for each
  level from 0 to 10 and one of the closed eyes, blended on a canvas by `site/night.js`. Drag the bead, press the ring or use the
  arrow keys. "Play the noise" plays made-up engine noise that the dial quietens. It never touches anyone's headphones, and the page
  says it is a demo.
- **Shape:** buttons 8 px corners, 48 px high, 24 px at the sides, and a second colour fills from the middle on hover (600 ms). Cards
  27 px corners (22 on a phone). A hatched ember panel marks the one loud thing in a group.
- **Motion:** house curve `cubic-bezier(.116, .418, .13, .98)`, 850 ms on arrival. The lights come on, the dial turns up to 7, and the
  owl blinks now and then. Menu links glide to their section. Reduced motion lands on the finished page at once, and without
  JavaScript the still owl shows.
- **The headline leads with the owl** ("Meet the owl that runs your headphones.", picked by the maker), the line under it names the result, and joining the waiting list is the one main
  button. Downloads have their own page.
- **The waiting list page** shares the dial. Its Discord invite stays hidden until the server is open (`CHAT` in
  `site/waitlist/waitlist.js`, and the comment in both footers).

Download marks are colour: Windows blue, Android green, Linux yellow. Apple's mark is grey, like the text.

## Words

Plain labels the Bose app's owners already know (Listening mode, Noise cancelling, Wind Block,
Immersive Audio, Self voice, Multipoint, Auto-off). One factual sentence where a control needs
explaining. NZ English. No slogans, no exclamation marks, no em dashes, no middle dots.

## Never

Inter, Geist, Instrument Serif, Space Grotesk, Fraunces or Newsreader; Cursor's name, logo, fonts or orange;
`#000` text; framework default easing; shadows on cards; blue-black or cream pages; italics; capitals
for effect; serif in buttons, rows or sentences; 01 / 02 / 03 markers; animation on load
outside the page stream-in and the website's demo; purple to blue gradients; emoji icons; Bose's logo,
artwork or product photos.

### Music visuals

Three 1dp lines in the quiet text colour (11, 8 and 5% opacity, low enough to stay behind the words) drift behind the player bar over 14s, fading in and out over 180ms. Off by default, a desktop-only switch in Settings (`MusicVisuals.enabled`). The phase is read while drawing; nothing is composed when off, paused or on reduced motion. They never follow the audio: reading what plays needs the person's yes first.

### Mini player

The phone player bar in a 340dp panel (bough fill, hairline border, no shadow), 16dp in from the bottom right of the work area. Its window is on top, cannot be focused or resized, and exists only while the main window is minimised and the Settings switch is on.
