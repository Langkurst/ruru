// Two checks around a publish, used by .github/workflows/publish-site.yml. No libraries.
//   node .github/publish.mjs before   Stops if the live site has something this commit doesn't.
//   node .github/publish.mjs after    Checks that every live file is the one just built, and that the form still answers.
// Settings: PROJECT, FOLDER, HOLD (paths that need a step by hand first), FORM (an address that saves sign-ups),
// REPLACES (the live deployment's id, typed by hand to skip the "before" checks once).
import { execFileSync } from "node:child_process";
import { appendFileSync, readdirSync, readFileSync } from "node:fs";
import { join, relative, sep } from "node:path";

const { PROJECT, FOLDER, HOLD = "", FORM = "", REPLACES = "", GITHUB_SHA, CLOUDFLARE_API_TOKEN, CLOUDFLARE_ACCOUNT_ID } = process.env;
const API = process.env.TEST_API || "https://api.cloudflare.com/client/v4";
const SITE = process.env.TEST_SITE || `https://${PROJECT}.pages.dev`;
const WAIT = Number(process.env.TEST_WAIT ?? 10000);

const say = (text) => { console.log(text); if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${text}\n\n`); };
const stop = (text) => { console.log(`::error::${text}`); say(`**Stopped.** ${text}`); process.exit(1); };
const git = (...args) => execFileSync("git", args, { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }).trim();
const sleep = (ms) => new Promise((done) => setTimeout(done, ms));

async function live() {
  const r = await fetch(`${API}/accounts/${CLOUDFLARE_ACCOUNT_ID}/pages/projects/${PROJECT}`, { headers: { authorization: `Bearer ${CLOUDFLARE_API_TOKEN}` } });
  if (!r.ok) stop(`Cloudflare answered ${r.status} for the project ${PROJECT}. The key may have run out, or may not be allowed to change Pages.`);
  const now = (await r.json()).result?.canonical_deployment;
  if (!now) stop(`Cloudflare has no live version of ${PROJECT}.`);
  const from = now.deployment_trigger?.metadata ?? {};
  return { id: now.id, commit: /^[0-9a-f]{40}$/.test(from.commit_hash ?? "") ? from.commit_hash : "", dirty: from.commit_dirty === true };
}

async function before() {
  const now = await live();
  say(`Live now: deployment \`${now.id}\`, commit ${now.commit ? `\`${now.commit}\`` : "unknown"}. To undo this publish, roll back to that deployment in Cloudflare.`);
  if (REPLACES) {
    if (REPLACES.length < 8 || !now.id.startsWith(REPLACES)) stop(`You typed ${REPLACES}, but the live deployment is ${now.id}. Someone may have published since you looked.`);
    return say("The live deployment was named by hand, so the other checks were skipped.");
  }
  const byHand = `If this commit has everything the live site has, run this again by hand with ${now.id} in the box.`;
  if (!now.commit || now.dirty) stop(`The live site was published by hand, so I can't tell what is in it. ${byHand}`);
  try { git("merge-base", "--is-ancestor", now.commit, GITHUB_SHA); }
  catch { stop(`The live site is commit ${now.commit}, which isn't part of this one. Publishing would undo it. Merge it first. ${byHand}`); }
  const held = HOLD.trim() && git("diff", "--name-only", now.commit, GITHUB_SHA, "--", ...HOLD.trim().split(/\s+/));
  if (held) stop(`These changed and need a step by hand first: ${held.split("\n").join(", ")}. ${byHand}`);
}

// The address each file is served at: index.html is its folder, and other pages lose the .html.
const address = (file) => "/" + file.split(sep).map(encodeURIComponent).join("/").replace(/(^|\/)index\.html$/, "$1").replace(/\.html$/, "");

async function same(file) {
  try {
    const r = await fetch(SITE + address(relative(FOLDER, file)), { headers: { "cache-control": "no-cache" } });
    return Buffer.from(await r.arrayBuffer()).equals(readFileSync(file));
  } catch { return false; }
}

async function after() {
  const now = await live();
  if (now.commit !== GITHUB_SHA) stop(`Cloudflare says commit ${now.commit || "unknown"} is live, not ${GITHUB_SHA}.`);
  const rules = new Set(["_headers", "_redirects", "_routes.json", ".nojekyll"]);
  const files = readdirSync(FOLDER, { recursive: true, withFileTypes: true }).filter((f) => f.isFile() && !rules.has(f.name)).map((f) => join(f.parentPath, f.name));
  if (!files.length) stop(`${FOLDER} is empty.`);
  let left = files;
  for (let go = 0; left.length && go < 6; go++) { // a new version can take a moment to reach every server
    if (go) await sleep(WAIT);
    const wrong = [];
    for (let i = 0; i < left.length; i += 8) {
      const some = left.slice(i, i + 8), ok = await Promise.all(some.map(same));
      wrong.push(...some.filter((_, n) => !ok[n]));
    }
    left = wrong;
  }
  if (left.length) stop(`${left.length} of ${files.length} live files don't match, starting with ${left.slice(0, 5).join(", ")}.`);
  if (FORM) { // an empty sign-up is refused with 400 before anything is saved; 423 or 503 means the list is closed
    const r = await fetch(SITE + FORM, { method: "POST", headers: { origin: SITE, "content-type": "application/json" }, body: "{}" });
    if (r.status !== 400) stop(`The waiting list answered ${r.status} to an empty sign-up instead of 400, so it may be closed.`);
  }
  say(`Published \`${GITHUB_SHA}\` as deployment \`${now.id}\`. All ${files.length} files match${FORM ? " and the waiting list answers" : ""}: ${SITE}`);
}

const step = { before, after }[process.argv[2]];
if (!step) stop("Say before or after.");
if (!CLOUDFLARE_API_TOKEN || !CLOUDFLARE_ACCOUNT_ID) stop("CLOUDFLARE_API_TOKEN and CLOUDFLARE_ACCOUNT_ID aren't both saved in this repository's settings, so nothing was published.");
await step();
