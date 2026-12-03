// Cleaning and checking the free text people type: titles, headphone names, notes and nicknames.

import { WORDS, INSIDE, ORDINARY, PHRASES, VERBS, GROUPS, FILLERS, LOOKALIKES, SAFE, SPLIT, BAD_PARTS, AUDIO_PARTS, TRANSLIT } from './wordlist.mjs';

export const LIMITS = Object.freeze({ title: 80, note: 300, maker: 60, model: 60, generation: 60, name: 32, credit: 400 }); // credit comes only from the seed (author, source and links), never from a submission

// Control characters, zero-width and direction-changing characters: none of them belong in a title.
const RANGES = [[0, 0x1f], [0x7f, 0x9f], [0xad, 0xad], [0x61c, 0x61c], [0x180e, 0x180e], [0x200b, 0x200f], [0x2028, 0x202e], [0x2060, 0x206f], [0xfeff, 0xfeff]];
const invisible = (c) => RANGES.some(([a, b]) => c >= a && c <= b);

/** One line of plain text: NFC, no control or invisible characters, spaces collapsed, trimmed. Not a string gives ''. */
export function clean(value) {
  if (typeof value !== 'string') return '';
  return value.normalize('NFC').split('').map((ch) => (invisible(ch.charCodeAt(0)) ? ' ' : ch)).join('').replace(/\s+/g, ' ').trim();
}

// ---------------------------------------------------------------- the word filter
//
// The text is looked at as a person would write it to get past a filter. It is folded to plain letters in three ways
// (symbols and digits read as separators; digits and symbols read as letters with 1 = i; the same with 1 = l), cut into
// words, and then each of these is looked for:
//   - a whole word from WORDS (repeated letters allowed: "fuuuck"), so Scunthorpe, Essex, cocktail and Dickens pass
//   - a distinctive word from INSIDE hidden in one run-together word ("ihatenigger")
//   - letters spread out with separators or spaces ("f.u.c.k", "f u c k", "f uck"), joined and looked at as above
//   - a phrase ("sieg heil") or a threat ("kill all the ...") over the words in a row
//   - the number codes 1488, 14 88, 14/88 and HH 88 (not 1488 Hz), and three brackets round a word
//   - a strong word split by one space ("nig ger"), and a short bad word run together with audio words ("shitbass")
//   - Cyrillic read as it sounds ("ниггер"), digits as letters (0 and v as u), and a few common words of other languages
// Phrases that are ordinary but hold a refused word (SAFE: "Sex Pistols", "Maine Coon") are set aside first.
// What it cannot see: spelling that only sounds like a word, and most other languages. The server is the authority; the pages do not copy this list.

// A letter written n times in a list word must be written at least n times; any other letter may be repeated.
const runs = (w) => w.replace(/(.)\1*/g, (m, c) => `${c}{${m.length},}`);
const WHOLE = new RegExp('^(?:' + [...new Set(WORDS)].map(runs).join('|') + ')s?$');
const HIDDEN = new RegExp([...new Set(INSIDE)].map(runs).join('|'));
const ordinary = new Set(ORDINARY.flatMap((w) => [w, w + 's']));
const PHRASE_RE = PHRASES.map((p) => p.map((w) => new RegExp('^(?:' + runs(w) + ')s?$')));
const verbs = new Set(VERBS), groups = new Set(GROUPS), fillers = new Set(FILLERS);
const CODES = /(?<![0-9])(?:14\s*[/\\-]?\s*88(?!\s*(?:k?hz|db)\b)|hh\s*88)(?![0-9])/i;
const BRACKETS = /\(\s*\(\s*\([^()]{1,40}\)\s*\)\s*\)/;
const SAFE_RE = SAFE.map((p) => p.map((w) => new RegExp('^' + runs(w) + '$')));
const SPLIT_RE = new RegExp('^(?:' + SPLIT.map(runs).join('|') + ')$');
const DECOMP = new RegExp('^(?:' + AUDIO_PARTS.join('|') + ')*(?:' + BAD_PARTS.join('|') + ')(?:' + [...AUDIO_PARTS, ...BAD_PARTS].join('|') + ')*$');
const BAD_SET = new Set(BAD_PARTS);
const cyr = (t) => [...t].map((c) => TRANSLIT[c] ?? c).join('');

const LEET = { 0: 'o', 3: 'e', 4: 'a', 5: 's', 6: 'g', 7: 't', 8: 'b', 9: 'g', '@': 'a', $: 's', '+': 't', '(': 'c', '¢': 'c', '€': 'e', '£': 'l', '¥': 'y' };
const lookalike = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').replace(/[^\u0000-\u007f]/g, (c) => LOOKALIKES[c] ?? c);
const tokens = (s) => s.split(/[^a-z]+/).filter(Boolean);

/** The ways one text can be read: lists of words. */
function readings(text) {
  const plain = [...text.normalize('NFKC').toLowerCase()].filter((ch) => !invisible(ch.charCodeAt(0))).join('');
  const base = lookalike(plain);
  const leet = (one, bang) => base.replace(/[0-9@$+(¢€£¥!|]/g, (c) => (c === '1' ? one : c === '!' || c === '|' ? bang : LEET[c] ?? c));
  const out = [tokens(base), tokens(leet('i', 'i')), tokens(leet('l', 'l'))];
  // 0 and v read as u ("sl00t", "fvck"), and Cyrillic read as it sounds
  const zero = lookalike(plain.replace(/0/g, 'u'));
  if (zero !== base) out.push(tokens(zero.replace(/[0-9@$+(¢€£¥!|]/g, (c) => (c === '1' || c === '!' || c === '|' ? 'i' : LEET[c] ?? c))));
  if (base.includes('v')) out.push(tokens(leet('i', 'i').replace(/v/g, 'u')));
  if (/[\u0400-\u04ff]/.test(plain)) out.push(tokens(lookalike(cyr(plain))));
  // "f*ck", "sh*t": a star may stand for any vowel
  if (base.includes('*') && (base.match(/\*/g) || []).length <= 40) for (const v of 'aeiou') out.push(tokens(leet('i', 'i').replace(/\*/g, v)));
  const seen = new Set();
  return out.map(mask).filter((w) => { const k = w.join(' '); return seen.has(k) ? false : (seen.add(k), true); });
}

/** Ordinary phrases that hold a refused word are replaced by a harmless filler word. */
function mask(words) {
  if (!words.some((w) => SAFE_RE.some((p) => p[0].test(w)))) return words;
  const out = [...words];
  for (const p of SAFE_RE) for (let i = 0; i + p.length <= out.length; i++) if (p.every((re, k) => re.test(out[i + k]))) for (let k = 0; k < p.length; k++) out[i + k] = 'qqq';
  return out;
}

/** One space inside a strong word ("nig ger"): two words in a row that read as one. */
function split(words) {
  for (let i = 0; i + 1 < words.length; i++) if (words[i].length > 1 && words[i + 1].length > 1 && SPLIT_RE.test(words[i] + words[i + 1])) return true;
  return false;
}

function threat(words) {
  for (let i = 0; i < words.length; i++) {
    if (!verbs.has(words[i])) continue;
    for (let j = i + 1; j < words.length && j <= i + 4; j++) {
      if (groups.has(words[j])) return true;
      if (!fillers.has(words[j])) break;
    }
  }
  return false;
}

function phrase(words) {
  return PHRASE_RE.some((p) => {
    for (let i = 0; i + p.length <= words.length; i++) if (p.every((re, k) => re.test(words[i + k]))) return true;
    return false;
  });
}

/** Letters spread out: a run of words where only the first and last are longer than two letters, joined together. */
function spread(all) {
  const words = all.map((w) => (ordinary.has(w) ? '_' : w)); // a real word that holds a refused one (snigger) does not join its neighbours
  for (let i = 0; i < words.length - 1; i++) {
    let joined = words[i];
    for (let j = i + 1; j < words.length && j < i + 10; j++) {
      joined += words[j];
      const size = j - i + 1;
      const middle = words.slice(i + 1, j);
      if (middle.some((w) => w.length > 2)) break;
      const short = [words[i], ...middle, words[j]].filter((w) => w.length <= 2).length;
      if (!short) continue;
      if (HIDDEN.test(joined)) return true;
      if (size >= 3 && short === size && WHOLE.test(joined)) return true;
      // "s u c k my dick": three or more single letters spread out, then read like a run-together word ("suckmydick").
      // Ordinary pairs ("kick my ass") have no spread-out letters, so they are not read this way.
      const singles = [words[i], ...middle, words[j]].filter((w) => w.length === 1).length;
      if (singles >= 3 && joined.length <= 40 && !BAD_SET.has(joined) && DECOMP.test(joined)) return true;
    }
  }
  return false;
}

function bad(text) {
  const nfkc = text.normalize('NFKC');
  if (CODES.test(nfkc) || BRACKETS.test(nfkc)) return true;
  for (const words of readings(text)) {
    for (const w of words) {
      if (WHOLE.test(w)) return true;
      if (!ordinary.has(w) && HIDDEN.test(w)) return true;
      if (w.length <= 40 && !BAD_SET.has(w) && DECOMP.test(w)) return true;
    }
    if (spread(words) || phrase(words) || threat(words) || split(words)) return true;
  }
  return false;
}

/** True when any of the texts holds a word that is not allowed (see the comment above). Not strings are skipped. */
export function hasProfanity(...texts) {
  return texts.some((t) => typeof t === 'string' && t !== '' && bad(t));
}

/** Links and mail addresses: a profile has no use for them, and they are what spam is made of. */
export function hasLink(...texts) {
  return texts.some((t) => typeof t === 'string' && /(https?:\/\/|www\.|[a-z0-9-]+\.(com|net|org|io|ru|cn|xyz|top|info)\b|@[a-z0-9-]+\.)/i.test(t));
}

// Compile every pattern now, while the module loads: V8 compiles a regex on its first use, which made the first check on a
// fresh server process take 11-14 ms against the 10 ms CPU allowance of a request.
hasProfanity('Warm and clear bass', 'Bose', 'QC Ultra', 'Gen 1', 'A gentle lift for the commute.', 'Kiri');
