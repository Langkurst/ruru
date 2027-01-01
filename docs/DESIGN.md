# DESIGN.md: Ruru

Feel: a quiet, exact control panel for headphones that reads like a well-made desktop tool. Since 0.3.8 the
look follows Cursor (cursor.com, picked from designtaste.wtf in December 2026): a warm near-black, panels a
step lighter with hairline borders, pill buttons, small uppercase group labels with counts, two-line rows
with a status glyph, and mono for figures and status lines. Dark by default, light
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
- **No serif in the app.** EB Garamond is gone from the app's code and resources. The website no longer loads it either.
- Sizes (sp): page title 14 / 600 sans in the pane header (17 / 600 on a phone); device name 14 / 600 (sidebar) or 17 / 600 (phone header); panel title
  14 / 500 in ink; group label 11 / 500 uppercase, letter spacing 0.08em, ink-3 (it is a heading, so it must pass contrast), with its count in mono;
  body 14 / 400, line height 20, tracking +0.2sp; small 12 / 400 in ink-3; mono 12.5 / 400.
- Figures sit in fixed-width, end-aligned slots, so nothing jumps as they change.
- Uppercase only for group labels. No italics.

## Colour

Named after the ruru (morepork): its night bush, its bark-brown feathers and its yellow eyes. The darks are
warm (brown-black), never blue-black.

| Name | Dark | Light | Use |
|---|---|---|---|
| night (page) | `#13120D` | `#F7F6F1` | window background, sidebar, the page area, the Sound page's detail pane, bottom bar |
| bough (panel) | `#1A1914` | `#FFFFFF` | panels, the Sound page's list pane |
| bark (raised) | `#25241E` | `#ECEBE4` | selected row, selected segment, secondary pill fill |
| hover | `#201F19` | `#F1F0EA` | hover and press tint on rows |
| frame | `#2A2923` | `#E6E4DC` | the recessed frame round app windows on the website |
| ink | `#EDECE6` | `#1A1914` | main text; never `#000` or `#FFF` |
| ink-2 / ink-3 / ink-4 | ink at 72% / 52% / 30% | ink at 74% / 62% / 36% | ink-2 secondary text; ink-3 hints and group labels (at least 4.5:1, checked by ThemeContrastTest); ink-4 only for decoration that is not needed to read the page: shortcut hints, slider ticks, idle rings |
| line | white 8% | black 9% | 1px panel borders |
| line-soft | white 5% | black 5% | dividers inside a panel |
| eye (accent) | `#E8C547` | `#D9AE12` | the active listening mode's dot, the active device's dot, the links in the Sound page's panes, links on the website, the owl's eyes |
| alarm | `#FF6B5E` | `#C23B3B` | battery at 15% or less, errors |
| calm | `#5BD08E` | `#1E8A5A` | the connected dot, a confirmed change |

The accent appears in at most two places on a screen (on the wide Sound page: the active mode's dot and its links). Switches, sliders and the primary pill are ink.

## Shape and surfaces

- Radius: **8** for panels, **6** for rows and inputs, **10** for app windows (and the phone frame on the
  website), **4** for the website's section panels and frames, a full pill for every button, chip, segmented
  control and switch. The exception is the wide Sound page's flat panes, where the small buttons, the segmented
  control and the card's buttons are 6dp squares and the chips 5dp, as in a code editor's side panes. The website's own
  buttons have 8px corners, and the main one fills with eye from the middle on hover.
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
- In the wide Sound page's list pane a row sits 6dp in from the pane's edges and reads: the glyph level with the
  name (14sp Medium), a second line in ink-3 ("Built in" for a built-in mode, the summary such as "Noise 7, Wind
  Block" for the person's own) and, at the end level with the name, the favourite star or, while the headphones
  are asked, "Switching" shimmering in mono.
- Group labels above rows: "CONNECTED 2", "NOT CONNECTED 3", "MODES 5" (the word comes from the strings, the
  uppercase from the style).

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
- `DropZone.kt` and `VotePill.kt`: the drop zone's spring and the vote pill's roll and wings, each with its own
  durations. The owl's timings are in `OwlPose.kt` (see Ruru the owl, below).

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

### Ruru the owl

The owl is the one in `art/owl/owl.py` (the design source, which also draws the icons and the website owl), drawn in a 400 by 400 cell scaled to the
size it is given: a round brown body lit from the top left, a cream chest with chevrons, wings with spots, big yellow eyes on a dark mask,
pale brows, a small beak, cheeks, and slim black headphones with a yellow dot on each cup. At 40dp and under (and in every icon of 32px or
less) the small owl is drawn: no crown speckles, chest chevrons, wing spots, second glint or band highlight, and the eye lines and brows are
1.5 times thicker so they survive. `OwlMark` and `OwlPainter` draw the still Awake pose.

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

A change of mood crosses the eyes over in 180ms. The owl by the headphones' name (sidebar 34dp, phone header 36dp, and 96dp on the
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
- **Status strip**: one flat row at the top of the phone Headphones tab and of the computer's detail pane. It says
  one thing at a time, and only what the app already knows: connecting (spinner), a mode change waiting (spinner,
  "Switching to Quiet"), a battery under 15% and not charging, or "Connected" with a tick for 3s after the
  connection comes up. Its height is kept for as long as it shows, so nothing below it moves while it fades; inside
  that height only its opacity and a 6dp lift move. The content below does step down by the strip's 34dp once when it
  appears and steps back up once when it has gone; it does not move in between. The phone header already says "Connected", so there the strip
  leaves the tick out and it is said once. The status of asleep or off the head is not shown, because the app does
  not know it.
- **STATUS**: the phone header and the Devices page show the word STATUS (small uppercase, ink-3) over its value.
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
  with full-width hairlines between them and an uppercase group label as each heading; no cards, no serif. Rows
  are 48dp minimum (touch). A control row's label column is 104dp under 480dp so the control keeps room. The page
  header is 48dp: the page name in 17 / 600 sans, the same end slot as on a computer. The headphones header is the
  owl (36dp), the short name in 17 / 600 sans (two lines at most), the status line with the chips under it, then
  the battery line. Headphones tab: now playing (the buttons sit under the progress row), volume, LISTENING MODE with
  the "Built in" and "Your modes" groups and two-line rows as on a computer, an outlined "Add a mode" pill under
  them, then NOISE and EQUALISER as control rows. Sound tab: the Pro EQ page, with the shared library as one flat
  row with a chevron at its top. Sleep tab: timer, sounds and alarms as sections. More tab: shortcut button,
  settings, about the headphones, then the switches for this system, version, updates, report and support. Each
  tab opens at its top.
- From a window about 1280dp wide the whole interface (title bar, sidebar, pages) is drawn larger by
  clamp(1 + (width - 1280) / 1280 * 0.35, 1, 1.35), so a big screen does not look tiny. The 880dp switch below
  is checked before this scale, which is 1 under 1280dp.
- From 880dp (a computer window, the default is 1100 x 720): three flat areas edge to edge with 1px hairlines
  between them and no cards round the page: the title bar, a 232dp sidebar on night, and the page area on night
  beside it (no raised surface, no rounded corner). Every page is one flat pane: a 42dp header (the page name in
  14 / 600 sans, an end slot for a switch or search, a `lineSoft` line under it), then a scrolling body of sections
  (`PanelStyle.Section`: 16 / 20dp padding, a hairline above, an uppercase group label as the heading). Content
  inside a section stops at 720dp. A message from the app sits under the header. No page title in a serif, no
  sentence under it, no bordered cards.
  - Rows are flat and two lines where they have a second thing to say (name, then status in ink-3), with hairlines
    between them. A setting's hint is its second line, 12sp ink-3. A control row's label may take two lines; its
    column is 150dp, or 180dp when the pane is wider than 640dp. A segmented control shrinks its padding before it
    cuts a word (checked in German at 900dp).
  - The sidebar shows the short name ("Bose QC Ultra", two lines at most). Only a name that starts with a maker Ruru
    knows is shortened, and a later generation keeps its marker ("Bose QC Ultra (2nd Gen)"). The full name is in
    Settings ("Your headphones support") and is the accessible name.
  - Title bar: 40dp, the word "Ruru" centred in ink-3 at 12sp (no owl), the three caption buttons at the right,
    and a 1px line along its bottom edge across the whole window.
  - Sidebar, top to bottom: owl 34dp beside the device name 14 / 600, and under it the status line in small sans
    ink-3 (calm dot, "Connected") followed by the support chip; then "Battery" with the figure in mono at the right
    and a 3dp bar; then the nav in two groups with uppercase labels: HEADPHONES (Sound, Equaliser, Library,
    Devices) and THIS COMPUTER (Settings, Tools, Night), each listed only when it has content. Nav rows are
    32dp, 6dp radius, 16dp line icons, the selected row on bark; the keyboard hint ("Ctrl 1") shows at the end
    in mono ink-4 only while the row is hovered or has the keyboard focus (the keys work all the time). A 1px
    line runs down its right edge. At the bottom: the update card (only while an update is checking,
    downloading, ready or failed), then one line with "Ruru <version>" in mono ink-4 at the left and a "Check for
    updates" link at the right (shown while nothing is being checked), then About, Support Ruru and Suggestions
    and bugs as small links. About opens a page with the version, licence, demo switch, connection report and support.
  - Only what the headphones report is drawn. The sidebar's battery gets a second line, "about 14 h left", when
    the headphones give a time left (the QC Ultra 1st Gen does not). A small "Mic muted" chip (pill, 1px
    line, bark fill, ink-2 text) sits after the connected status only while the mic is muted. The phone header
    shows the same two, on one line. Next to them a support chip of the same look says "Tested", "Experimental" or "Battery only"
    (from `SupportTier.of(state, platform)`: Tested only for the QC Ultra Headphones (1st Gen) on Windows). Pressing it opens a
    card (8dp corners) under the name with one plain sentence; for Experimental headphones a link-style "Send a report" button
    copies the connection report and opens GitHub's new-issue page in the browser (the person pastes it; nothing is sent by Ruru).
  - Sound: two panes inside the page area, as in a code editor. Both start with a 42dp header (the title
    14 / 600 in ink, a `line-soft` hairline under it).
    - The list pane is 300dp wide on bough with a 1px line on its right. Its header says "Sound" and, when the
      headphones can save a mode and a slot is free, has a small outlined "+ Add a mode" pill at the end, which opens
      the new-mode editor at the bottom of the list (the list scrolls it into view). Under it, group labels with counts ("BUILT IN 3", "YOUR MODES 2";
      a group with no modes is left out) and the modes as two-line rows (see "Status glyphs and rows"). With no
      listening modes there is no list pane.
    - The detail pane fills the rest, on night. Its header is the current mode's name and, for a built-in mode, an
      outlined "Built in" chip; at the end a built-in mode says "Can't be changed." with a "Make your own mode"
      link (when a slot is free), and one of the person's own modes has a small "Remove" pill. The name and chip keep
      their width in any language; the end of the header gives way first. Remove opens its question right under the
      header, in one line with Remove and Cancel after it (and closes the editor if that was open). Under that the
      pane scrolls: flat sections with 20dp side and 16dp top and bottom padding and a `line-soft` hairline between
      them, each headed by a group label. In order: NOW PLAYING (since the player bar, see below, this section is not drawn on a computer; the card below is the phone's and the old Sound page's: a 44dp cover with 6dp corners, the title 14 / 500,
      "artist · album" in small ink-3, previous, play or pause and next as 28dp squares with a 1px line, and under
      them one mono 11sp row: the time, a 2dp bar filled in ink-2, the time left; it can be dragged where the
      playing app allows it); the volume as one control row; NOISE (Noise cancelling, Wind Block, Immersive Audio);
      EQUALISER (Bass, Mid, Treble, with "Reset to flat" and an accent "Open the equaliser" link at the end of its
      heading); then the maker's own sound controls. A section's hairline runs the full width; what is drawn in it stops
      at 720dp. When the noise controls are off and the header has not said why, a small ink-3 sentence under the rows does. There is no response curve on this page; it is on the Equaliser page.
    - A control row is 34dp high: the label in 14sp ink-2 in a 150dp column, the control, and the figure in mono
      12.5sp ink-2, end-aligned in a 64dp slot (so every slider ends in the same place). A switch or a segmented
      control sits at the end and leaves the figure slot empty. Sliders have a 2dp hairline track, the filled part
      and the 12dp thumb in ink; a band that crosses zero fills from zero; there is no tick and no ring round the
      thumb. The switch is 28 x 16dp here.
    - The activity line (see Motion) is pinned to the bottom of the detail pane, outside the scroll.
    - Links in these panes use the accent colour at full strength (the owl yellow; in light mode it is pulled towards
      ink so it reads at 4.5 : 1 on both night and bough, which a test checks) and turn ink on hover. The arrow after
      a link is drawn but not read out.
    On a phone the same things stack as sections: the card, Listening mode, Noise and the Equaliser (see Layout).
  - No headphones (looking, not paired, Bluetooth off, an error): the owl, a 20 / 600 sans title, the
    sentence and the buttons, centred in the content area; the sidebar keeps the owl and the status.
  - Pages change with a cross-fade: the old page fades out in 150ms, the new one fades in over 250ms
    starting 80ms later and rises 8dp, ease-out-quint, and its panels stream in (see Motion). Reduced motion
    changes pages instantly.
  - Keyboard: Ctrl+1 to 7 (Command on a Mac) open the pages in the sidebar, top to bottom, whichever are
    listed; Tab goes through the sidebar first, then the page. The chosen page is kept while the app runs, also when the window is closed.
- No rows of equal cards, no stat tiles, no hero.
- The first window is 1100 x 720, or 92% of the screen's work area (the screen without the taskbar or
  menu bar) when that is smaller, centred. A remembered window is also kept inside the work area.

### Player bar

The player is the hero of a music app, so it is on every page and not only on Sound. On a computer it is one bar along the bottom of the
window, under the sidebar and the page, 84dp high, with a hairline on top and the bough colour behind it. It shows while the headphones are
connected and there is a song, or the headphones list transport buttons or a volume.

- Left, a third of the width: the cover (52dp, 6dp corners, fades in 180ms when the song changes) and the title (14 / 500, scrolls only when too long) over
  "artist, album" (12 / 400 ink-3). With nothing playing it says "Nothing playing" in ink-3 and keeps the cover's note.
- Middle, half of the width: previous, play or pause and next, centred, then the time track under them (the same ticks, scrubbing and
  "2 min left" as the Now playing card, up to 520dp wide). Play or pause is the one ink pill (36dp, night glyph); previous and next are
  30dp outlined circles. Every button has a 40dp tap area, 48dp on a phone. This is the order and place that Spotify, Apple Music and
  YouTube Music use, so nobody has to learn it.
- Right, a third: a small speaker, the volume slider and "22 of 31" in mono. It steps aside under 720dp.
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
| Sound | listening modes (list pane), now playing, volume, noise, the headphones' own 3-band equaliser (detail pane) | when the headphones have any |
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
  both panels sit in More. The iPhone has neither yet, so it shows neither. The Lab panel, titled Headphones report (any headphones Ruru has a
  session for; not AirPods or Beats) runs the session's read-only scan, GET only through the write guards, and lists what it
  read in a scrolling box (addresses masked); Copy report puts the list on the clipboard. Review and send shows the whole
  report in a second scrolling box with a note; only Send copies it and opens the Headphones report form (Back closes the box).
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
  right under Equaliser in the sidebar (where the equaliser exists), and on a phone a flat row at the top of the Sound tab ("Shared
  library", one line, a chevron) that opens the page one step in, with Back. A fifth bottom tab was rejected: five tabs leave
  72dp each at 360dp, tight for the longer tab names in other languages. The page asks the library only when it is opened and lets go
  of it when it is left. On a computer the header holds the small Ruru and a search box; under it one slim row has the All headphones switch (off, with
  "Showing profiles for <maker model>", while headphones are connected) and the sort and filter chips, then one flat two-line row per
  profile with hairlines between them: title, then "headphones, credit" (AutoEq or the person who shared it) in ink-3, and at the end a
  112 x 40dp curve on a fixed 9 dB scale, the upvote count, Upvote and Add as small outlined pills. On a phone it keeps the title,
  one sentence and a flat two-line row per profile with a hairline under it. Upvote
  answers at once (outlined with an up arrow, then filled and "Upvoted", the count one higher) and is taken back with a short
  plain sentence if the library does not answer. Offline, an empty list or an empty search is one plain sentence and one action
  (Try again, Show all headphones, Clear search), with a 72dp Ruru that blinks now and then.
- Press feedback: every button and row dips to 0.96 (rows 0.985) on a press and springs back in about 150 ms with a little overshoot,
  one modifier (`pressSpring`) in a graphics layer. Ruru reacts a little: the Upvote arrow pops and a small owl by the count
  blinks as an upvote goes in, the owl by the headphones' name hops once for an upvote, and the owl by the title hops once when a profile is added. Draw step only; with reduced motion nothing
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
thing the app shows off. 

## Website

The website has its own look, **Night watch** (December 2026). The app still has the look described above until its turn comes. The
website's tokens, type and dial are in `site/night.css`; its sections are in `site/styles.css`. Dark only.

- **Reference:** outcrowd.io, measured: near-black page, one orange, Avant Garde style headlines, a centred headline under a beam of
  light, small panels of the product floating beside it. Values and structure only, never their words, pictures or logos.
- **Type:** Ruru Gothic for headlines (TeX Gyre Adventor, cut down and renamed, GUST licence in `site/fonts/`), Figtree for the rest
  (SIL OFL 1.1). A 0.4 to 0.8 px stroke in the text colour stands in for the medium weight the family doesn't have.
- **Colour:** page #080808, cards #121112, controls #2a2829, card edge #353233, text white, #bdbabb and #969293. Ember #fd4a22 is for
  the one main button, the dial and ticks. Amber #ffc51f is the light. On ember, text is #1d0701.
- **The dial is the page.** A real 3D noise dial, drawn in Blender (`art/night/`), with the level in the middle. There is one picture
  for each level from 0 to 10, blended on a canvas by `site/night.js`. Drag the bead, press the ring or use the arrow keys. "Play the
  noise" plays made-up engine noise that the dial quietens. It never touches anyone's headphones, and the page says it is a demo.
- **The app is shown as it is.** Pictures of the real app in demo mode (`site/img/app/`) on a hatched ember panel, cut off at the
  bottom so the words stay large enough to read. The caption says it's demo mode. No mascot.
- **Shape:** buttons 8 px corners, 48 px high, 24 px at the sides, and a second colour fills from the middle on hover (600 ms). Cards
  27 px corners (22 on a phone). A hatched ember panel marks the one loud thing in a group.
- **Motion:** house curve `cubic-bezier(.116, .418, .13, .98)`, 850 ms on arrival. The lights come on and the
  dial turns up to 7. Menu links glide to their section. Reduced motion lands on the finished page at once, and without JavaScript
  the still picture shows.
- **The headline says what it does** ("Change your noise cancelling from your computer, and share your sound settings with other
  owners."), and Download is the one main button. It opens the download page, where the warnings about opening an unsigned app
  come before the set-up steps. The waiting list is the second button, for news.
- **The waiting list page** shares the dial. Its Discord invite stays hidden until the server is open (`CHAT` in
  `site/waitlist/waitlist.js`, and the comment in both footers).

Download marks are colour: Windows blue, Android green, Linux yellow. Apple's mark is grey, like the text.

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

### Music visuals

Three 1dp lines in the quiet text colour (11, 8 and 5% opacity, low enough to stay behind the words) drift behind the player bar over 14s, fading in and out over 180ms. Off by default, a desktop-only switch in Settings (`MusicVisuals.enabled`). The phase is read while drawing; nothing is composed when off, paused or on reduced motion. They never follow the audio: reading what plays needs the person's yes first.

### Mini player

The phone player bar in a 340dp panel (bough fill, hairline border, no shadow), 16dp in from the bottom right of the work area. Its window is on top, cannot be focused or resized, and exists only while the main window is minimised and the Settings switch is on.
