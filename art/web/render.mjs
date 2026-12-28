// Renders bush-back.svg and bush-front.svg (from bush.py) to PNG at twice their size, with the edges faded so the
// scene can stand anywhere on the page. Needs Playwright.
//
//   python3 art/web/bush.py out && node art/web/render.mjs out && python3 art/web/bush.py --pack out site/img
import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const { chromium } = createRequire(import.meta.url)('playwright');
const dir = path.resolve(process.argv[2]);
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 860, height: 760 }, deviceScaleFactor: 2 });
for (const name of ['bush-back', 'bush-front']) {
  const svg = fs.readFileSync(path.join(dir, `${name}.svg`), 'utf8');
  const x = 'linear-gradient(90deg, transparent, #000 15%, #000 80%, transparent 93%)';
  const y = 'linear-gradient(180deg, transparent, #000 5%, #000 88%, transparent)';
  await page.setContent(`<style>body{margin:0}svg{display:block;width:860px;height:760px;-webkit-mask:${x},${y};-webkit-mask-composite:source-in;mask:${x},${y};mask-composite:intersect}</style>${svg}`);
  await page.screenshot({ path: path.join(dir, `${name}.png`), omitBackground: true });
}
await browser.close();
