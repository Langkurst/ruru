// Cleaning and checking the free text people type: titles, headphone names and notes.

export const LIMITS = Object.freeze({ title: 80, note: 300, maker: 60, model: 60, generation: 60, credit: 400 }); // credit comes only from the seed (author, source and links), never from a submission

// Control characters, zero-width and direction-changing characters: none of them belong in a title.
const RANGES = [[0, 0x1f], [0x7f, 0x9f], [0x200b, 0x200f], [0x2028, 0x202e], [0x2060, 0x206f], [0xfeff, 0xfeff]];
const invisible = (c) => RANGES.some(([a, b]) => c >= a && c <= b);

/** One line of plain text: NFC, no control or invisible characters, spaces collapsed, trimmed. Not a string gives ''. */
export function clean(value) {
  if (typeof value !== 'string') return '';
  return value.normalize('NFC').split('').map((ch) => (invisible(ch.charCodeAt(0)) ? ' ' : ch)).join('').replace(/\s+/g, ' ').trim();
}

// Obvious words only. Matched whole-word after folding common look-alike characters, so "class" and "Scunthorpe" pass.
const WORDS = [
  'fuck', 'fucking', 'fucker', 'shit', 'bullshit', 'bitch', 'cunt', 'asshole', 'dickhead', 'bastard', 'wanker',
  'twat', 'slut', 'whore', 'nigger', 'nigga', 'faggot', 'retard', 'rape', 'rapist', 'nazi', 'porn', 'pussy', 'cock',
];
const FOLD = { '0': 'o', '1': 'i', '3': 'e', '4': 'a', '5': 's', '7': 't', '@': 'a', '$': 's', '!': 'i' };

export function hasProfanity(...texts) {
  for (const raw of texts) {
    if (typeof raw !== 'string' || !raw) continue;
    const folded = raw.toLowerCase().replace(/[01345@$!7]/g, (c) => FOLD[c]).replace(/[^a-z]+/g, ' ');
    const joined = folded.split(' ');
    for (const w of joined) if (WORDS.includes(w)) return true;
  }
  return false;
}

/** Links and mail addresses: a profile has no use for them, and they are what spam is made of. */
export function hasLink(...texts) {
  return texts.some((t) => typeof t === 'string' && /(https?:\/\/|www\.|[a-z0-9-]+\.(com|net|org|io|ru|cn|xyz|top|info)\b|@[a-z0-9-]+\.)/i.test(t));
}
