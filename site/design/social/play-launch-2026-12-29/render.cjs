// node render.cjs [chromium path]: writes <name>.png for every size in ad.html. Needs playwright
// (set NODE_PATH to it). Fails loudly when the words do not fit their safe box.
const path = require('path');
const { chromium } = require('playwright');
(async () => {
  const browser = await chromium.launch(process.argv[2] ? { executablePath: process.argv[2] } : {});
  const page = await browser.newPage();
  const url = 'file://' + path.join(__dirname, 'ad.html');
  await page.goto(url);
  for (const [name, width, height] of await page.evaluate(() => window.FORMATS)) {
    await page.setViewportSize({ width, height });
    await page.goto(url + '?f=' + name, { waitUntil: 'networkidle' });
    await page.evaluate(() => document.fonts.ready);
    const spill = await page.evaluate(() => {
      const box = document.querySelector('.words').getBoundingClientRect();
      return [...document.querySelectorAll('.words > *')].filter((e) => {
        const r = e.getBoundingClientRect();
        return r.top < box.top - 1 || r.bottom > box.bottom + 1 || r.right > box.right + 15;
      }).map((e) => e.className || e.tagName);
    });
    if (spill.length) console.log(name, 'does not fit:', spill.join(' '));
    await page.screenshot({ path: path.join(__dirname, name + '.png') });
    console.log(name);
  }
  await browser.close();
})();
