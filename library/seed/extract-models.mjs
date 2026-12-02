// Lists every headphone model Ruru knows, read from the Kotlin tables (no network).
// Usage: node library/seed/extract-models.mjs  ->  library/seed/models.json
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const read = (p) => readFileSync(join(root, p), "utf8");
const V = "core/vendors/src/commonMain/kotlin/io/github/langkurst/ruru/vendors/";
const out = [];
const add = (maker, model, generation, source) => out.push({ maker, model, generation: generation ?? null, source });

// Bose: BoseModel entries `NAME(setOf(..), "displayName", "codename", family = "..", generation = "2nd Gen"|null, ...`
{
  const t = read("core/protocol/src/commonMain/kotlin/io/github/langkurst/ruru/protocol/bose/BoseModel.kt");
  const re = /^    ([A-Z0-9_]+)\(\s*setOf\([^)]*\),\s*"([^"]+)",\s*"[^"]+",\s*family = "([^"]+)", generation = (null|"[^"]+")/gm;
  for (const m of t.matchAll(re)) {
    const gen = m[4] === "null" ? null : m[4].slice(1, -1);
    const model = gen ? m[2].replace(` (${gen})`, "") : m[2];
    add("Bose", model, gen, "BoseModel." + m[1]);
  }
}
// JBL / Logitech: NAME("display", setOf(..)...)
for (const [maker, file] of [["JBL", "jbl/JblModel.kt"], ["Logitech", "logitech/LogitechModel.kt"]]) {
  for (const m of read(V + file).matchAll(/^    ([A-Z0-9_]+)\("([^"]+)", setOf\(/gm)) add(maker, m[2], null, file + ":" + m[1]);
}
// Sennheiser: NAME(\n "display", "code", ...
for (const m of read(V + "sennheiser/SennheiserModel.kt").matchAll(/^    ([A-Z0-9_]+)\(\s*"([^"]+)", "[^"]+", SennheiserNoiseFamily/gm)) add("Sennheiser", m[2], null, "SennheiserModel." + m[1]);
// Skullcandy (Bragi): displayName = "Skullcandy ..."
for (const m of read(V + "bragi/BragiModel.kt").matchAll(/^    ([A-Z0-9_]+)\(\s*displayName = "Skullcandy ([^"]+)"/gm)) add("Skullcandy", m[2], null, "BragiModel." + m[1]);
// Soundcore: NAME("A3947", "Soundcore Liberty 4 NC", ...
for (const m of read(V + "soundcore/SoundcoreModel.kt").matchAll(/^    ([A-Z0-9_]+)\("[A-Z0-9]+", "Soundcore ([^"]+)"/gm)) add("Soundcore", m[2], null, "SoundcoreModel." + m[1]);
// Apple / Beats adverts: 0x0220 to "AirPods (2nd generation)"
for (const m of read(V + "apple/ContinuityAdvert.kt").matchAll(/0x[0-9A-F]{4} to "([^"]+)"/g)) {
  const n = m[1];
  const maker = /^(AirPods)/.test(n) ? "Apple" : "Beats";
  const g = n.match(/^(.*?) \(([^)]+)\)$/);
  add(maker, g ? g[1] : n, g ? g[2] : null, "ContinuityAdvert");
}
writeFileSync(join(root, "library/seed/models.json"), JSON.stringify(out, null, 2) + "\n");
const by = {};
for (const o of out) by[o.maker] = (by[o.maker] ?? 0) + 1;
console.log(out.length, by);
