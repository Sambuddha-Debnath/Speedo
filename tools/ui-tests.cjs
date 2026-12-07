// UI tests for the Speedo web app in a real browser (WebKit on GitHub, Safari's engine).
// Usage: node tools/ui-tests.cjs <base-url>. TOUR_ENGINE=chromium runs it in Chromium instead.
// Exits non-zero if any check fails or any page throws a script error.
const pw = require('playwright');
const engine = process.env.TOUR_ENGINE === 'chromium' ? pw.chromium : pw.webkit;
const base = process.argv[2] || 'http://localhost:8790/';
const home = { latitude: 12.9756, longitude: 77.606 };
let fails = 0;
const check = (ok, name, detail = '') => { console.log(ok ? `ok - ${name}` : `::error title=UI test failed::${name} ${detail}`); if (!ok) fails++; };
const north = (m) => ({ latitude: home.latitude + m / 111320, longitude: home.longitude });

(async () => {
  const b = await engine.launch();
  const newPage = async (q = '?nostart') => {
    const ctx = await b.newContext({ viewport: { width: 874, height: 402 }, geolocation: { ...home, accuracy: 10 }, permissions: ['geolocation'], timezoneId: 'Asia/Kolkata' });
    const p = await ctx.newPage(); p.errs = [];
    p.on('pageerror', (e) => p.errs.push(String(e)));
    await p.goto(base + q); await p.waitForTimeout(1500);
    return p;
  };
  const txt = (p, sel) => p.locator(sel).first().textContent().then((s) => (s || '').trim()).catch(() => '');
  const recOn = (p) => p.locator('.li.ok', { hasText: 'REC' }).count().then((n) => n > 0);

  // 1. Standing still with GPS jitter: no speed, no speeding up or braking, no recording.
  {
    const p = await newPage();
    for (let i = 0; i < 15; i++) { await p.context().setGeolocation({ ...north(i % 2 ? 4 : -4), accuracy: 10 }); await p.waitForTimeout(1000); }
    const v = await txt(p, '.g-v'), acc = await txt(p, '.gx .big'), brk = await p.locator('.gx .big').nth(1).innerText();
    check(v.trim() === '0', 'standing still shows 0 km/h', `got "${v}"`);
    check(acc.startsWith('0.0') && brk.startsWith('0.0'), 'standing still shows no speeding up or braking', `accel "${acc}" brake "${brk}"`);
    check(!(await recOn(p)), 'standing still does not start recording');
    check(/^Start/.test((await txt(p, '.recbtn')).trim()), 'Start button is shown');
    const body = await p.locator('body').innerText();
    check(!/Where to|Arrive|Google Maps|Turn (left|right)/.test(body), 'no navigation anywhere on the page');
    check(p.errs.length === 0, 'no script errors (standing still)', p.errs.join(' | '));
    // 2. Start and Stop by hand.
    await p.click('.recbtn'); await p.waitForTimeout(600);
    check(await recOn(p), 'Start turns recording on (REC light)');
    check(/Stop/.test(await txt(p, '.recbtn')), 'button becomes Stop & save');
    await p.click('.recbtn'); await p.waitForTimeout(600);
    check(!(await recOn(p)), 'Stop turns recording off');
    check(/too short|saved/i.test(await txt(p, '#notice')), 'Stop says what happened', await txt(p, '#notice'));
    // 3. Second page.
    await p.click('.dots button >> nth=1'); await p.waitForTimeout(400);
    check(/Drives today/i.test(await p.locator('body').innerText()), 'second page shows today\'s drives');
    await p.click('.dots button >> nth=0'); await p.waitForTimeout(400);
    check(await p.locator('.gcard').count() === 1, 'first page is the dashboard');
    await p.context().close();
  }
  // 5. Layout: nothing overlaps or spills out of its card, in portrait and landscape, on both pages.
  for (const [name, vp] of [['portrait', { width: 393, height: 659 }], ['portrait-tall', { width: 393, height: 852 }], ['landscape', { width: 852, height: 340 }], ['small-phone', { width: 375, height: 553 }]]) {
    for (const page of [0, 1]) {
      const ctx = await b.newContext({ viewport: vp, geolocation: { ...home, accuracy: 17 }, permissions: ['geolocation'] });
      const p = await ctx.newPage(); await p.goto(base + `?nostart&page=${page}`); await p.waitForTimeout(1500);
      const bad = await p.evaluate(() => {
        const out = [], r = (e) => e.getBoundingClientRect();
        const inside = (a, b) => a.left >= b.left - 1 && a.right <= b.right + 1 && a.top >= b.top - 1 && a.bottom <= b.bottom + 1;
        const hit = (a, b) => a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1;
        const cards = [...document.querySelectorAll('.dash .tile, .recbtn')];
        for (const c of cards) for (const k of c.querySelectorAll('.label, .big, .sub, .tv, .tl, svg, i')) {
          if (k.closest('.gs') && k.tagName !== 'svg') continue;
          if (!inside(r(k), r(c))) out.push(`${c.className}: "${(k.textContent || k.tagName).trim().slice(0, 20)}" spills out`);
        }
        for (let i = 0; i < cards.length; i++) for (let j = i + 1; j < cards.length; j++) if (hit(r(cards[i]), r(cards[j]))) out.push(`cards overlap: ${cards[i].className} / ${cards[j].className}`);
        const msg = document.querySelector('.dmsg'), top = document.querySelector('.topbar');
        if (msg && msg.textContent.trim()) for (const c of cards) if (hit(r(msg), r(c))) out.push(`message overlaps ${c.className}`);
        for (const c of cards) if (top && hit(r(top), r(c))) out.push(`header overlaps ${c.className}`);
        const rb = document.querySelector('.recbtn');
        if (rb && r(rb).bottom > innerHeight) out.push(`Start button is below the screen (${Math.round(r(rb).bottom)} > ${innerHeight})`);
        if (top && r(top).top < 12) out.push(`header too close to the top edge (${Math.round(r(top).top)}px)`);
        return out;
      });
      check(bad.length === 0, `no overlaps: ${name}, page ${page + 1}`, bad.slice(0, 6).join(' | '));
      await p.screenshot({ path: `/tmp/layout-${name}-${page + 1}.png` }).catch(() => {});
      await ctx.close();
    }
  }
  // 4. Driving off: recording starts by itself and the screen locks.
  {
    const p = await newPage();
    for (let i = 0; i < 12; i++) { await p.context().setGeolocation({ ...north(i * 12), accuracy: 5 }); await p.waitForTimeout(1000); }
    const v = +(await txt(p, '.g-v'));
    check(v >= 30 && v <= 55, 'driving at ~43 km/h shows the speed', `got ${v}`);
    check(await recOn(p), 'recording starts by itself when driving');
    check(/Recording/.test(await txt(p, '.recbtn')) && (await p.locator('button.recbtn').count()) === 0, 'while driving the record button cannot be tapped');
    // stop: GPS stays put, speed returns to 0
    for (let i = 0; i < 4; i++) { await p.context().setGeolocation({ ...north(11 * 12), accuracy: 5 }); await p.waitForTimeout(1000); }
    check((await txt(p, '.g-v')).trim() === '0', 'stopping returns to 0 km/h', await txt(p, '.g-v'));
    check(p.errs.length === 0, 'no script errors (driving)', p.errs.join(' | '));
    await p.context().close();
  }
  await b.close();
  console.log(fails ? `${fails} UI check(s) failed` : 'all UI checks passed');
  process.exit(fails ? 1 : 0);
})().catch((e) => { console.log(`::error title=UI tests crashed::${String(e.stack || e).replace(/\n/g, ' ')}`); process.exit(1); });
