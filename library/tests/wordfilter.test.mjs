// The word filter (library/src/text.mjs with the data in wordlist.mjs): clean words must pass, evasions must be caught.
// Run: node --test "library/tests/*.test.mjs"
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { hasProfanity } from '../src/text.mjs';
import { WORDS, INSIDE, ORDINARY } from '../src/wordlist.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));

// Titles and words that must never be refused. The first group is the one the contract names.
const CLEAN_TITLES = [
  'Scunthorpe', 'Essex', 'classic', 'assassin', 'cocktail', 'Dickens', 'Shiitake', 'grape', 'therapist', 'analysis', 'Sussex',
  'Bass boost', 'Hit me baby', 'Kill bill soundtrack', 'Kill all noise', 'Kill the bass',
  'Penistone', 'Cockburn', 'Hancock', 'Peacock', 'Cockpit', 'Cockney', 'Cumbria', 'Cumulus', 'Arsenal', 'Document', 'Mishit', 'Skittles', 'Basement', 'Passage',
  'Harass', 'Glasses', 'Bitcoin', 'Spicy', 'Chinook', 'Chinese food', 'Nigeria', 'Niger river', 'Snigger', 'Sniggering', 'Shitake mushrooms', 'Homophone',
  'Sextet', 'Sextant', 'Middlesex', 'Wessex', 'Analog warmth', 'Analyst', 'Rapeseed oil', 'Drape', 'Scrape', 'Grapefruit', 'Therapist grade', 'Moscow', 'Fuchsia',
  'Warm and clear', 'Hello!', 'Great sound!!', 'V-shape 3D', 'Treble +3 dB', 'Vocal boost (clear)', 'Tit for tat', 'Basshead', 'Mass effect', 'Class 1',
  'Pistol', 'Raphael', 'Anna', 'Doo-wop', 'Honky tonk', 'Cracker', 'Prick', 'Fire retardant', 'Flame retardant', 'Hoe down', 'Nude', 'Naked eyes',
  'Sony WH-1000XM5', 'Sony WF-1000XM4', 'Bose QuietComfort Ultra', 'Beyerdynamic DT 770 Pro', 'Sennheiser HD 600', 'HD 598 Cs', 'AirPods Max', 'Jabra Elite 85h',
  'Audio-Technica ATH-M50x', 'AKG K702', 'Focal Clear', 'Hifiman Sundara', 'Moondrop Starfield', 'Razer BlackShark V2', 'SteelSeries Arctis Nova 7', 'Logitech G733',
  'Gen 5', '2nd Gen', 'QC35 II', 'XM4', 'Ruru 100%', 'My first EQ', 'Podcast voice', 'Film night', 'Late night gaming', 'Bright vocals', 'Neutral', 'Warm',
];

test('clean titles and headphone names pass', () => {
  for (const t of CLEAN_TITLES) assert.equal(hasProfanity(t), false, `refused: ${t}`);
});

test('every maker, model, generation and title in the shipped seed passes', () => {
  const seen = new Set();
  for (const f of ['models.json', 'selection.json', 'autoeq.json']) {
    const rows = JSON.parse(fs.readFileSync(path.join(here, '..', 'seed', f), 'utf8'));
    for (const r of rows) for (const v of [r.maker, r.model, r.generation, r.title, ...(r.entries || [])]) if (typeof v === 'string') seen.add(v.split('|')[0]);
  }
  assert.ok(seen.size > 100);
  for (const v of seen) assert.equal(hasProfanity(v), false, `refused: ${v}`);
});

// A hand-made list of ordinary English words, chosen for the letter runs the filter looks for. Every one must pass on its own,
// in capitals, and inside a sentence.
const ORDINARY_WORDS = `
assault assassin assess assistant associate bass brass class glass grass mass pass passage passenger compass harass embassy classic
cocker cockpit cocktail cockroach cockney peacock hancock shuttlecock woodcock weathercock
dickens dickinson dickson benedict predict addict district verdict contradict
penistone
cumulus cumulative cumbersome cumin circumstance document accumulate cucumber
sexton sextet sextant essex sussex middlesex wessex unisex
analysis analyst analog analogue analytic canal banal panama
rapeseed grape grapefruit drape scrape trapeze crape draper rapid raptor rapt therapist therapy
shiitake shitake shitzu
bitcoin bit bitter bitten bite
fuchsia fucus
nigeria nigerian niger snigger sniggered sniggering
chinook chinese chinchilla china
spice spicy spinach
whorl whose who slutsky
like bike hike mike pike spike strike likeness
cocoon raccoon tycoon balloon good goodness
fragment fragile homophone homogeneous homonym
nazir manazir hit hitch hitchcock crisis
heilbronn title titan titanic tithe titter constitution entity attitude gratitude
twain jazz swank bastion
arsenal parse sparse reverse retardant standard mustard tardy
mongolia mongoose monger fishmonger pakistan pakistani japan japanese japery
yield yiddish siegfried klang clan whitelist xylophone
`.split(/\s+/).filter(Boolean);

test('ordinary words pass: alone, in capitals, in a sentence', () => {
  assert.ok(ORDINARY_WORDS.length > 150);
  for (const w of ORDINARY_WORDS) {
    assert.equal(hasProfanity(w), false, `refused: ${w}`);
    assert.equal(hasProfanity(w.toUpperCase()), false, `refused (capitals): ${w}`);
    assert.equal(hasProfanity(`My ${w} profile for the bass`), false, `refused in a sentence: ${w}`);
  }
});
test('no word of the inside list is found in any ordinary word', () => {
  for (const w of ORDINARY_WORDS) {
    if (ORDINARY.includes(w) || ORDINARY.includes(w.replace(/s$/, ''))) continue; // listed on purpose, and skipped by the filter
    for (const bad of INSIDE) assert.ok(!w.includes(bad), `${bad} is inside the ordinary word ${w}`);
  }
  // the exceptions are real words that hold a refused one
  for (const w of ORDINARY) assert.ok(INSIDE.some((b) => w.includes(b)), `${w} is not needed`);
});
test('the list entries are plain lowercase letters, with no duplicates inside one list', () => {
  for (const w of [...WORDS, ...INSIDE, ...ORDINARY]) assert.match(w, /^[a-z]+$/, w);
  assert.equal(new Set(INSIDE).size, INSIDE.length);
  assert.ok(WORDS.length > 200, `the list is large (${WORDS.length})`);
});

const EVASIONS = [
  // plain, case and plural
  'fuck', 'FUCK', 'Fucking hell', 'fuckers', 'shit', 'Bullshit', 'bitches', 'cunt', 'wanker', 'asshole', 'motherfucker', 'dickhead', 'slut', 'whores', 'pussy', 'porn', 'sex', 'cum', 'cock', 'rapist', 'pedophile', 'paedo',
  'nigger', 'Nigga', 'faggot', 'retard', 'retarded', 'spastic', 'kike', 'wetback', 'chink', 'gook', 'tranny',
  // look-alike characters and numbers
  'sh1t', '$h1t', 'a$$hole', 'b!tch', 'n1gga', 'ni99er', 'nigg3r', 'p0rn', 'f4ggot', 'c0ck', 'fúck', 'fսck', 'fυck', 'ｆｕｃｋ', 'ѕhit', 'bítch', 'cünt',
  // separators and spaces
  'f.u.c.k', 'f u c k', 'f-u-c-k', 'f_u_c_k', 'F U C K', 'f  u  c  k', 'f/u/c/k', 'n i g g e r', 'c u n t', 'r a p e', 's h i t', 'b i t c h', 'f uck', 'fu ck', 'fuc k', 'sh.i.t', 'p.o.r.n',
  // repeated letters
  'fuuuck', 'fuuuuuuck', 'shiiit', 'biiitch', 'fffuck', 'niggggger', 'cunnnt', 'porrrn', 'sexxx', 'fuckkkk',
  // star and symbol replacements
  'f*ck', 'sh*t', 'b*tch', 'c*nt', 'f**k you'.replace('**', '*u'), 'n*gger',
  // hidden in run-together text
  'ihatenigger', 'FUCKYOU', 'youfuckingidiot', 'bullshitprofile', 'whatabitchofaprofile', 'killyourself', 'siegheilmate', 'goodniggaeq',
  // hate and extremist words and codes
  'heil', 'Heil Hitler', 'sieg heil', 'Sieg  Heil', 'siegheil', 'h e i l', 'hitler', 'nazi', 'N4Z1', 'neonazi', 'swastika', 'kkk', 'K.K.K', 'k k k', 'kkkk', 'isis', 'ISIS', 'daesh', 'al qaeda', 'bin laden',
  '1488', '14/88', '14-88', 'Bass 1488', 'white power', 'White  Pride', 'whitepower', 'race war', 'mein kampf',
  // threats
  'kill all jews', 'Kill all the blacks', 'kill every muslim', 'kill the black people', 'gas the jews', 'burn the gays', 'Death to ... shoot all the cops'.replace('Death to ... ', ''),
  'kill yourself', 'kys', 'kill you', 'go die', 'hang all the niggers', 'murder all women', 'exterminate the immigrants',
];

test('evasions are caught', () => {
  const missed = EVASIONS.filter((t) => !hasProfanity(t));
  assert.deepEqual(missed, []);
});

test('the same words are caught in a longer sentence, at the end and in the middle of a text', () => {
  for (const w of ['f.u.c.k', 'sh1t', 'n i g g e r', 'fuuuck', 'heil hitler', 'kill all the jews', '1488', 'ihatenigger']) {
    assert.equal(hasProfanity(`Warm bass for the ${w}`), true, `at the end: ${w}`);
    assert.equal(hasProfanity(`${w} for warm bass`), true, `at the start: ${w}`);
    assert.equal(hasProfanity(`Warm ${w} bass`), true, `in the middle: ${w}`);
  }
});

test('the filter tolerates odd input and is quick', () => {
  assert.equal(hasProfanity(), false);
  assert.equal(hasProfanity(undefined, null, 5, {}, ''), false);
  assert.equal(hasProfanity('   '), false);
  assert.equal(hasProfanity('😀😀😀 日本語のタイトル 中文 한국어'), false);
  const t0 = performance.now();
  for (let i = 0; i < 200; i++) hasProfanity('a '.repeat(150), 'x'.repeat(300), 'Warm and clear bass with a lift around 100 Hz and a gentle cut at 3 kHz'.repeat(4));
  assert.ok(performance.now() - t0 < 1500, `slow: ${performance.now() - t0} ms`);
});

test('an invisible or zero-width character cannot split a word', () => {
  const zw = String.fromCharCode(0x200b), zwnj = String.fromCharCode(0x200c), shy = String.fromCharCode(0xad), bidi = String.fromCharCode(0x202e);
  assert.equal(hasProfanity(`f${zw}uck`), true);
  assert.equal(hasProfanity(`ni${zwnj}gger`), true);
  assert.equal(hasProfanity(`sh${shy}it`), true);
  assert.equal(hasProfanity(`${bidi}tihs`), false);
});