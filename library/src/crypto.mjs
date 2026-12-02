// Small crypto helpers on Web Crypto, which Pages Functions, Node 20+ and browsers all have.

const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');

export async function sha256Hex(text) {
  return hex(await crypto.subtle.digest('SHA-256', enc.encode(text)));
}

export async function hmacHex(secret, message) {
  const key = await crypto.subtle.importKey('raw', enc.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return hex(await crypto.subtle.sign('HMAC', key, enc.encode(message)));
}

/** A separate key for each purpose, all from the one secret the owner sets. */
export const derive = (secret, purpose) => hmacHex(secret, 'ruru-library/' + purpose);

/**
 * Compares two strings without stopping at the first difference. Both are hashed first, so the work does not
 * depend on how long either text is or where they differ.
 */
export async function safeEqual(a, b) {
  const [x, y] = await Promise.all([sha256Hex('cmp/' + a), sha256Hex('cmp/' + b)]);
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x.charCodeAt(i) ^ y.charCodeAt(i);
  return diff === 0 && a.length === b.length;
}

/** 12 random hex characters: an id for a profile. */
export function randomId(bytes = 6) {
  return hex(crypto.getRandomValues(new Uint8Array(bytes)));
}
