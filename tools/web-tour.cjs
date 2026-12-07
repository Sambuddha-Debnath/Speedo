// Screenshots the Speedo Car web app in WebKit (Safari's engine) at iPhone landscape size.
// Usage: node car/tools/web-tour.cjs <base-url> <out-dir>. Fails if any page throws a script error.
const pw = require('playwright'); const { devices } = pw; const webkit = process.env.TOUR_ENGINE === 'chromium' ? pw.chromium : pw.webkit;
const [base = 'http://localhost:8790/', out = 'web-shots'] = process.argv.slice(2);
require('fs').mkdirSync(out, { recursive: true });
(async () => {
  const b = await webkit.launch(); const isChromium = process.env.TOUR_ENGINE === 'chromium';
  const phone = devices['iPhone 15 Pro landscape'] || devices['iPhone 14 Pro landscape'];
  const upright = devices['iPhone 15 Pro'] || devices['iPhone 14 Pro'];
  const ctxP = await b.newContext({ ...(isChromium ? { viewport: upright.viewport, deviceScaleFactor: 1 } : upright), geolocation: { latitude: 12.9756, longitude: 77.606 }, permissions: ['geolocation'], timezoneId: 'Asia/Kolkata', locale: 'en-IN' });
  const ctx = await b.newContext({ ...(isChromium ? { viewport: phone.viewport, deviceScaleFactor: 1 } : phone), geolocation: { latitude: 12.9756, longitude: 77.606 }, permissions: ['geolocation'], timezoneId: 'Asia/Kolkata', locale: 'en-IN' });
  const shots = [['01-start', ''], ['02-home-drive', '?nostart&demo=drive'], ['03-location', '?nostart&screen=location&tiltdemo=1'],
    ['04-trips', '?nostart&demo=trips&screen=trips'], ['05-places', '?nostart&demo=trips&screen=places'], ['06-settings-alerts', '?nostart&screen=settings&settings=Alerts'],
    ['07-night', '?nostart&demo=drive&theme=night'], ['08-search', '?nostart&search=Lalbagh'], ['09-practice-over-limit', '?nostart&practice=highway&set=alertMode:fixed,alertKmh:60'], ['13-practice-free-clock', '?nostart&practice=city'], ['14-home-parked', '?nostart&demo=trips'], ['16-today', '?nostart&demo=trips&page=1'], ['17-live-score', '?nostart&practice=city&set=liveScoreMin:1'], ['15-hud', '?nostart&practice=city&set=hud:true'],
    ['10-practice-gmeter', '?nostart&practice=stopgo&set=idlePanel:g'], ['11-settings-trips', '?nostart&screen=settings&settings=Trips'], ['12-classic', 'classic/'],
    ['P1-portrait-home', '?nostart&demo=trips'], ['P2-portrait-drive', '?nostart&demo=drive'], ['P3-portrait-location', '?nostart&screen=location&tiltdemo=1'],
    ['P4-portrait-trips', '?nostart&demo=trips&screen=trips'], ['P5-portrait-settings', '?nostart&screen=settings&settings=Alerts'], ['P6-portrait-search', '?nostart&search=Lalbagh'], ['P8-portrait-today', '?nostart&demo=trips&page=1'], ['P7-portrait-over', '?nostart&practice=highway&set=alertMode:fixed,alertKmh:60']];
  let bad = 0;
  for (const [name, q] of shots) {
    const p = await (name.startsWith('P') ? ctxP : ctx).newPage(); const errs = [];
    p.on('pageerror', (e) => errs.push(String(e)));
    await p.goto(base + q);
    if (await p.getByText('One more step').count()) { // the free mirror shows a one-time notice page first
      const opts = await p.locator('a,button,input[type=submit]').evaluateAll((els) => els.map((e) => (e.innerText || e.value || '').trim()).filter(Boolean));
      console.log('mirror notice, options:', JSON.stringify(opts));
      if (name === '01-start') await p.screenshot({ path: `${out}/00-mirror-notice.png`, fullPage: true });
      const go = p.locator('a,button,input[type=submit]').filter({ hasText: /continue|proceed|open|view|go to|understand|accept/i }).first();
      if (await go.count()) { await go.click(); await p.waitForLoadState('load'); }
    }
    await p.waitForTimeout(/live-score/.test(name) ? 40000 : /drive|night|practice|over|hud/.test(name) ? 12000 : 4000);
    await p.screenshot({ path: `${out}/${name}.png` });
    console.log(errs.length ? `::error title=${name}::${errs.join(' | ').replace(/\n/g, ' ')}` : `${name} ok`);
    bad += errs.length; await p.close();
  }
  await b.close();
  process.exit(bad ? 1 : 0);
})().catch((e) => { console.log(`::error title=web tour crashed::${String(e.stack || e).replace(/\n/g, ' ')}`); process.exit(1); });
