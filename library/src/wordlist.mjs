// Data for the word filter in text.mjs: what is not allowed in a title, note, nickname or headphone name.
// Kept apart from the code so the code reads cleanly and nothing here ever reaches a page: the refusal says only
// "Please choose another name." and never which word it was.
//
// Every entry is lowercase letters a-z only (look-alike characters, digits, separators and repeated letters are
// folded away from the visitor's text before it is compared with these). Ordinary words that merely look like
// one of these are not here on purpose (Scunthorpe, Essex, cocktail, Dickens, grape, therapist, analysis ...);
// text.test.mjs holds a long list of them that must all pass.

/**
 * Whole words. A text is refused when one of its words (or a run of spaced-out letters such as "f u c k") is
 * one of these, with an optional "s" on the end. A letter written twice here must be written at least twice in
 * the text ("ass" matches "ass" and "asss", not "as"); any other letter may be repeated ("fuuuck").
 */
export const WORDS = [
  // swearing and abuse
  'fuck', 'fucked', 'fucker', 'fucking', 'fuckin', 'fuckup', 'fuckwit', 'fuckhead', 'fuk', 'fuq', 'fck', 'fcuk', 'phuck', 'phuk', 'fukk',
  'shit', 'shitty', 'shithead', 'shitface', 'shitfaced', 'shitshow', 'shitbag', 'shite', 'shyt', 'dipshit', 'horseshit', 'bullshit', 'batshit',
  'bitch', 'bitchy', 'biatch', 'bytch', 'sonofabitch', 'cunt', 'cunty', 'cnut', 'kunt', 'twat', 'wank', 'wanker', 'wanking',
  'bollocks', 'bellend', 'arsehole', 'asshole', 'asshat', 'asswipe', 'jackass', 'dumbass', 'dickhead', 'dickwad',
  'motherfucker', 'mofo', 'bastard', 'skank', 'douche', 'douchebag',
  // sexual
  'sex', 'sexx', 'sexting', 'porn', 'porno', 'pornography', 'hentai', 'xxx', 'blowjob', 'handjob', 'rimjob', 'cumshot', 'cum', 'cumming', 'jizz', 'jism',
  'dildo', 'vibrator', 'orgasm', 'masturbate', 'masturbation', 'anal', 'anus', 'penis', 'vagina', 'clit', 'clitoris', 'boner',
  'dick', 'cock', 'cockhead', 'pussy', 'pussies', 'tits', 'titties', 'boobs', 'milf', 'bukkake', 'creampie', 'gangbang', 'threesome',
  'slut', 'slutty', 'whore', 'erection', 'horny', 'incest', 'bestiality', 'zoophile', 'necrophilia',
  'rape', 'raped', 'raping', 'rapist', 'molest', 'molester', 'molesting', 'pedo', 'paedo', 'pedophile', 'paedophile', 'childporn',
  // race, ethnicity, nationality
  'nigger', 'nigga', 'niggah', 'nigguh', 'niggaz', 'niqqa', 'nibba', 'nibber', 'negroid', 'darkie', 'jigaboo', 'porchmonkey', 'sandnigger',
  'spic', 'spick', 'spik', 'wetback', 'beaner', 'chink', 'chinky', 'gook', 'zipperhead', 'slanteye', 'jap', 'paki', 'raghead', 'towelhead',
  'kike', 'kyke', 'yid', 'christkiller', 'whitey', 'injun', 'coolie', 'dago', 'gyppo', 'pikey', 'muzzie', 'sandmonkey',
  // sexuality, gender, disability
  'fag', 'faggot', 'faggy', 'homo', 'tranny', 'trannie', 'troon', 'shemale', 'ladyboy',
  'retard', 'retarded', 'spastic', 'spaz', 'spazz', 'mong', 'mongoloid',
  // extremism, hate groups and their codes
  'nazi', 'nazism', 'neonazi', 'hitler', 'heil', 'siegheil', 'swastika', 'kkk', 'klan', 'klansman', 'holohoax', 'lolocaust', 'zionazi',
  'isis', 'isil', 'daesh', 'alqaeda', 'alqaida', 'binladen', 'jihadist', 'incel', 'groyper', 'whitepower', 'whitepride', 'whitesupremacy', 'whitesupremacist',
  'fourteenwords', 'rahowa', 'gasthejews', 'sonnenrad',
  // threats and self-harm
  'kys', 'killyourself', 'killurself', 'lynching',
];

/**
 * Longer, distinctive words that are also refused when hidden inside one run-together word ("ihatenigger", "fuckyou").
 * Only words that no ordinary word contains (a test checks a long list of ordinary words against every entry).
 * Not here: "cunt" (Scunthorpe), "shit" ("shitake"), "rapist" (therapist), "ass", "cock", "dick", "sex" (Essex), "kkk", "isis" (crisis), "heil", "nazi".
 */
export const INSIDE = [
  'fuck', 'nigger', 'nigga', 'niggah', 'faggot', 'bitch', 'pussy', 'dildo', 'blowjob', 'handjob', 'cumshot', 'bullshit', 'shithead', 'motherfucker',
  'wetback', 'raghead', 'towelhead', 'kyke', 'siegheil', 'heilhitler', 'whitepower', 'swastika', 'neonazi', 'holohoax', 'lolocaust', 'pedophile', 'paedophile',
  'killyourself', 'killurself', 'childporn', 'jizz', 'whore', 'dickhead', 'asshole', 'arsehole', 'cocksucker', 'cunnilingus', 'fellatio',
];

/** Ordinary words that contain one of INSIDE: skipped by the inside check ("snigger" holds "nigger"). Whole words, letters only. */
export const ORDINARY = ['snigger', 'sniggered', 'sniggering', 'sniggers'];

/** Phrases (several words in a row). Each is a list of whole words. */
export const PHRASES = [
  ['sieg', 'heil'], ['heil', 'hitler'], ['white', 'power'], ['white', 'pride'], ['white', 'supremacy'], ['white', 'genocide'], ['white', 'lives', 'matter'], ['mein', 'kampf'],
  ['blood', 'and', 'soil'], ['gas', 'chambers'], ['kill', 'yourself'], ['kill', 'urself'], ['kill', 'your', 'self'], ['go', 'die'], ['kill', 'you'],
  ['fourteen', 'words'], ['nigger', 'lover'], ['race', 'traitor'], ['race', 'war'], ['master', 'race'], ['great', 'replacement'],
  ['bin', 'laden'], ['al', 'qaeda'], ['islamic', 'state'], ['ku', 'klux'], ['child', 'porn'], ['cotton', 'picker'], ['camel', 'jockey'], ['sand', 'nigger'],
];

/**
 * Threats: one of VERBS, then up to three FILLERS, then one of GROUPS ("kill all the jews"). "Kill all noise" and
 * "Kill bill" are not threats and pass.
 */
export const VERBS = [
  'kill', 'murder', 'slaughter', 'exterminate', 'eradicate', 'lynch', 'hang', 'gas', 'burn', 'shoot', 'stab', 'bomb', 'behead', 'execute', 'rape', 'deport', 'purge',
];
export const GROUPS = [
  'jew', 'jews', 'jewish', 'blacks', 'whites', 'muslim', 'muslims', 'arabs', 'asians', 'mexicans', 'chinese', 'indians', 'africans', 'immigrants', 'refugees', 'foreigners', 'migrants',
  'gays', 'gay', 'lesbians', 'queers', 'transgender', 'women', 'woman', 'girls', 'men', 'christians', 'catholics', 'hindus', 'sikhs', 'buddhists', 'atheists', 'disabled',
  'cops', 'police', 'people', 'children', 'kids', 'babies', 'niggers', 'faggots', 'fags', 'spics', 'kikes', 'chinks', 'gooks', 'retards',
];
export const FILLERS = ['all', 'every', 'the', 'those', 'these', 'that', 'them', 'of', 'your', 'dirty', 'filthy', 'damn', 'fucking', 'black', 'white', 'brown', 'little', 'stupid', 'evil', 'lazy'];

/** Look-alike characters that stand for a letter (Cyrillic, Greek and a few others). Accents are removed separately. */
export const LOOKALIKES = {
  'а': 'a', 'в': 'b', 'с': 'c', 'ԁ': 'd', 'е': 'e', 'ѕ': 's', 'і': 'i', 'ї': 'i', 'ј': 'j', 'к': 'k', 'м': 'm', 'н': 'h', 'о': 'o', 'р': 'p', 'ѵ': 'v', 'ԝ': 'w', 'х': 'x', 'у': 'y', 'т': 't', 'ɡ': 'g', 'ӏ': 'l', 'ս': 'u', 'ɴ': 'n', 'ᴜ': 'u',
  'α': 'a', 'β': 'b', 'γ': 'y', 'ε': 'e', 'η': 'n', 'ι': 'i', 'κ': 'k', 'μ': 'u', 'ν': 'v', 'ο': 'o', 'ρ': 'p', 'σ': 'o', 'τ': 't', 'υ': 'u', 'χ': 'x', 'ω': 'w',
  'ı': 'i', 'ℓ': 'l', 'ƒ': 'f', 'ø': 'o', 'ð': 'd', 'þ': 'p', 'æ': 'ae', 'œ': 'oe', 'ß': 'ss', 'đ': 'd', 'ł': 'l',
};
