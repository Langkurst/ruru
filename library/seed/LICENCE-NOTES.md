# Licence notes for the AutoEq seed profiles

Checked on 2 December 2026 against AutoEq commit `7ae0f56d53074872b028649617a22bbb4232feb7` (20 July 2025, "New measurements and results").
These are notes from reading public pages, not legal advice. Where a page could not be read, that is said.

## Decision (2 December 2026, owner)

Ship only sources that clearly permit it. That is **Kuulokenurkka**, whose page says its measurements may be used in AutoEq (quoted below). Every other source is held back until it has a written licence: its entries moved from `selection.json` to `selection-pending-licence.json` (not built; `build-seed` refuses any source but Kuulokenurkka). The tables below describe the evidence as found; the "Sources used" section now reads "held back" for all but Kuulokenurkka.

The one Kuulokenurkka entry for the QuietComfort Ultra headphones is taken to be the 1st Gen: AutoEq's snapshot is from 20 July 2025, before the 2nd Gen came out. That is an inference, not something the page states.

## What AutoEq itself allows

- AutoEq is under the MIT Licence, copyright 2018-2022 Jaakko Pasanen: https://github.com/jaakkopasanen/AutoEq/blob/7ae0f56d53074872b028649617a22bbb4232feb7/LICENSE
- MIT allows use, copying, modification, publishing and distribution, including commercially, as long as the copyright notice and licence text travel with "all copies or substantial portions". Ruru therefore keeps the notice below with the seed and credits "AutoEq by Jaakko Pasanen" in every profile.
- The README says the repository holds "measurements as numerical data from oratory1990, crinacle, Innerfidelity, Rtings and legacy headphone.com", plus the pre-computed results: https://github.com/jaakkopasanen/AutoEq/blob/7ae0f56d53074872b028649617a22bbb4232feb7/README.md
- The MIT licence is AutoEq's own. It does not say that each measurement source agreed to its data being reused. The repository has no licence file per source (`measurements/<source>/` holds only `data/` and `name_index.tsv`).
- An open question to AutoEq asks exactly this (commercial use of the results, and whether each source gave permission), opened 22 November 2026 and unanswered when read: https://github.com/jaakkopasanen/autoeq/issues/1107

MIT notice to keep with the seed:

> MIT License. Copyright (c) 2018-2022 Jaakko Pasanen. Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files, to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies, subject to the above copyright notice and this permission notice being included in all copies or substantial portions of the Software. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND. Full text: the LICENCE URL above.

## Sources left out

| Source | What it says | URL | Decision |
|---|---|---|---|
| oratory1990 | His wiki page of presets says "Unlicensed commercial use is prohibited." and gives no licence that lets an app redistribute data made from his measurements. (Read from an Internet Archive copy dated 28 Nov 2026, page "latest update: 22.10.2025"; reddit.com itself refused automated reads.) A forum post says AutoEq presets "with Oratory's name on them are not his presets, they are AutoEq presets based on his measurement data". A claim that he objects to apps redistributing his data is unverified, and his own page was not found stating either way. | https://www.reddit.com/r/oratory1990/wiki/index/list_of_presets/ and https://forum.qudelix.com/post/add-oratory1990-eq-presets-12657916 | Left out. Terms unclear. |
| Rtings | Terms of Use allow personal, private, non-commercial use only and forbid creating databases from the content, reproducing or creating derivative works, and copying or giving rights in the material "without RTINGS prior written consent". | https://www.rtings.com/company/terms-of-use | Left out. Redistribution not allowed. |
| crinacle | No licence or reuse terms found on his site (the home page and its terms links show only a privacy policy). His data is also reported to have had commercial-use limits. Nothing allows redistribution. | https://crinacle.com/ | Left out. Terms unclear. |
| Innerfidelity | Archived Stereophile/Innerfidelity measurements, copyright held by the publisher. No reuse licence found. | https://www.stereophile.com/content/innerfidelity-headphone-measurements | Left out. |
| Headphone.com Legacy | Legacy measurements of a company, "not the same as what the company produces today" (AutoEq README). No reuse licence found. | https://github.com/jaakkopasanen/AutoEq/blob/7ae0f56d53074872b028649617a22bbb4232feb7/README.md | Left out. |

## Sources found with no written licence (held back since the decision above, except Kuulokenurkka)

None of these gives a written licence. Each is a measurement source whose data AutoEq publishes in its MIT repository and whose pages (where found) state no restriction. That is **not** a grant. If any of them objects, delete its entries: the `source` field in `autoeq.json` names the measurer, and `selection.json` lists them.

| Source | Evidence found | URL |
|---|---|---|
| Kuulokenurkka (Headphone Corner) | States: "You can also use Headphone Corner's measurements in AutoEQ, as they are now available in the application's database." | https://kuulokenurkka.com/en/headphone-measurements/ |
| DHRME | Says its tests are free to read; no reuse terms found. | https://www.dhrme.nl/blog/ |
| Regan Cipher | Public measurements page; no reuse terms found. | https://regancipher.com/measurements/ |
| Filk, HypetheSonics, Super Review, Harpo, Kazi, freeryder05, Auriculares Argentina | No terms found. Their data sits in AutoEq's `measurements/<source>/` folders. | https://github.com/jaakkopasanen/AutoEq/tree/7ae0f56d53074872b028649617a22bbb4232feb7/measurements |

## Credit that every profile carries

`AutoEq by Jaakko Pasanen (<URL of that result in AutoEq at the pinned commit>), measurement by <source> (<source's site, or its folder in AutoEq>)`

Shown wherever a library profile is shown. The profile title is `AutoEq: <source> target`.

## Decision for the owner

To bring a held-back source in once it gives a written licence: move its entries from `selection-pending-licence.json` to `selection.json`, add it to `ALLOWED` in `build-seed.mjs` and to the test, then run `library/seed/build-seed`.
