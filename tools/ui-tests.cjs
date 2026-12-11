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
    const v = await txt(p, '#pg0 .g-v'), acc = await txt(p, '#pg0 .gx-v'), word = await txt(p, '#pg0 .gx-word');
    check(v.trim() === '0', 'standing still shows 0 km/h', `got "${v}"`);
    check(/^[+−]0\.0/.test(acc) && word === 'Steady', 'standing still shows no speeding up or braking', `"${acc}" ${word}`);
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
    // 2b. Tapping the tilt card asks for motion access even while the screen redraws.
    await p.evaluate(() => { window.__asked = 0; window.DeviceOrientationEvent = window.DeviceOrientationEvent || function () {}; DeviceOrientationEvent.requestPermission = () => { window.__asked++; return Promise.resolve('denied'); }; });
    const tEl = await p.$('#pg0 .tiltT'); await p.click('#pg0 .tiltT'); await p.waitForTimeout(1300);
    check(await tEl.evaluate((e) => e.isConnected), 'the tilt block stays the same element across redraws (taps land)');
    check(await p.evaluate(() => window.__asked) >= 1, 'tapping the tilt card asks for motion access');
    // 3. Second page.
    await p.click('#pg0 .dots button >> nth=1'); await p.waitForTimeout(400);
    await p.waitForTimeout(500); check(/Today ·/i.test(await p.locator('#pg1').innerText()), 'second page shows today\'s drives');
    await p.click('#pg1 .dots button >> nth=0'); await p.waitForTimeout(400);
    check(await p.locator('.gcard').count() === 1, 'first page is the dashboard');
    await p.context().close();
  }
  // 5. Layout: nothing overlaps or spills out of its card, in portrait and landscape, on both pages.
  for (const [name, vp] of [['portrait', { width: 393, height: 659 }], ['portrait-tall', { width: 393, height: 852 }], ['landscape', { width: 852, height: 340 }], ['small-phone', { width: 375, height: 553 }], ['safari-bars', { width: 393, height: 740 }]]) {
    for (const page of [0, 1, 2, 3]) {
      const ctx = await b.newContext({ viewport: vp, geolocation: { ...home, accuracy: 17 }, permissions: ['geolocation'] });
      const p = await ctx.newPage(); await p.goto(base + `?nostart&page=${page}`); await p.waitForTimeout(1500);
      const bad = await p.evaluate(() => {
        const out = [], r = (e) => e.getBoundingClientRect();
        const inside = (a, b) => a.left >= b.left - 1 && a.right <= b.right + 1 && a.top >= b.top - 1 && a.bottom <= b.bottom + 1;
        const hit = (a, b) => a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1;
        const cur = document.querySelector(`#pg${new URLSearchParams(location.search).get('page') || 0}`) || document;
        const cards = [...cur.querySelectorAll('.dash .tile, .recbtn, .t-sum span, .drv')];
        for (const c of cards) for (const k of c.querySelectorAll('.label, .big, .sub, .tv, .tl, svg, i, b, .sd-row, .drv-ft')) {
          if ((k.closest('.gs') || k.closest('svg')) && k.tagName !== 'svg') continue;
          if (k.closest('.gbar2') || k.closest('.sd-bar')) continue;
          if (r(k).width === 0 && r(k).height === 0) continue;
          if (!inside(r(k), r(c))) out.push(`${c.className}: "${(k.textContent || k.tagName).trim().slice(0, 20)}" spills out`);
        }
        for (let i = 0; i < cards.length; i++) for (let j = i + 1; j < cards.length; j++) if (hit(r(cards[i]), r(cards[j]))) out.push(`cards overlap: ${cards[i].className} / ${cards[j].className}`);
        const msg = cur.querySelector('.dmsg'), top = cur.querySelector('.topbar');
        if (msg && msg.textContent.trim()) for (const c of cards) if (hit(r(msg), r(c))) out.push(`message overlaps ${c.className}`);
        for (const c of cards) if (top && hit(r(top), r(c))) out.push(`header overlaps ${c.className}`);
        const rb = document.querySelector('.recbtn');
        if (rb && r(rb).bottom > innerHeight) out.push(`Start button is below the screen (${Math.round(r(rb).bottom)} > ${innerHeight})`);
        for (const el of document.querySelectorAll('body *')) {
          const cs = getComputedStyle(el);
          if (/(auto|scroll)/.test(cs.overflowY) && el.scrollHeight > el.clientHeight + 1) out.push(`scrolls: ${el.id || el.className}`);
        }
        const pgEl = document.querySelector(`#pg${new URLSearchParams(location.search).get('page') || 0}`);
        if (pgEl) for (const k of pgEl.querySelectorAll('.tile, .recbtn, .drv, .dots')) if (r(k).bottom > innerHeight + 1 || r(k).height < 1) out.push(`off screen: ${k.className}`);
        const grid = cur.querySelector('.dgrid2, .today2');
        if (grid && r(grid).bottom < innerHeight - 40) out.push(`blocks don't fill the screen: ${Math.round(innerHeight - r(grid).bottom)}px empty below`);
        if (top && r(top).top < 12) out.push(`header too close to the top edge (${Math.round(r(top).top)}px)`);
        return out;
      });
      check(bad.length === 0, `no overlaps: ${name}, page ${page + 1}`, bad.slice(0, 6).join(' | '));
      await p.screenshot({ path: `/tmp/layout-${name}-${page + 1}.png` }).catch(() => {});
      await ctx.close();
    }
  }
  // 6. Swipe: the page follows the finger and settles on the next page; a short drag springs back.
  {
    const p = await newPage('?nostart');
    const tx = () => p.evaluate(() => new DOMMatrix(getComputedStyle(document.getElementById('track')).transform).m41);
    const W = await p.evaluate(() => document.getElementById('pager').clientWidth);
    await p.mouse.move(600, 200); await p.mouse.down();
    for (let x = 600; x >= 380; x -= 20) { await p.mouse.move(x, 202); await p.waitForTimeout(16); }
    const mid = await tx();
    check(mid < -150 && mid > -W, 'page follows the finger while swiping', `translate ${Math.round(mid)}`);
    for (let x = 380; x >= 200; x -= 30) { await p.mouse.move(x, 204); await p.waitForTimeout(16); }
    await p.mouse.up(); await p.waitForTimeout(120);
    const during = await tx();
    await p.waitForTimeout(600);
    const end = await tx();
    check(Math.abs(end + W) < 2, 'swipe left settles on page 2', `end ${Math.round(end)} of ${-W}`);
    check(during > end + 1, 'it glides into place (animated, not a jump)', `${Math.round(during)} -> ${Math.round(end)}`);
    check(/Today ·/i.test(await p.locator('#pg1').innerText()), 'page 2 content is there');
    await p.mouse.move(300, 200); await p.mouse.down(); for (let x = 310; x <= 360; x += 10) { await p.mouse.move(x, 200); await p.waitForTimeout(60); } await p.waitForTimeout(150); await p.mouse.up(); await p.waitForTimeout(700);
    check(Math.abs((await tx()) + W) < 2, 'a short drag springs back');
    await p.mouse.move(200, 200); await p.mouse.down(); await p.mouse.move(700, 202, { steps: 12 }); await p.mouse.up(); await p.waitForTimeout(700);
    check(Math.abs(await tx()) < 2, 'swipe right goes back to page 1');
    check(p.errs.length === 0, 'no script errors (swipe)', p.errs.join(' | '));
    await p.context().close();
  }
  // 7. New pages: this week, the car; costs; the 0-100 timer.
  {
    const p = await newPage('?nostart&demo=trips&page=1');
    check(/fuel/i.test(await p.locator('#pg1 .t-sum').innerText()), 'today has a fuel cost block');
    check(/₹\d/.test(await p.locator('#pg3 .cf > .label').innerText()), 'car page shows this week\'s fuel cost in rupees');
    const wk = await p.locator('#pg2').innerText();
    check(/This week/i.test(wk) && /Your records/i.test(wk) && /Top speed/i.test(wk), 'page 3 shows this week and records');
    check(await p.locator('#pg2 .wk-bars rect').count() === 7, 'week has a bar for each day');
    const car = () => p.locator('#pg3 .cf').innerText();
    check(/₹103\.0/.test(await car()), 'car page shows the petrol price');
    await p.click('#pg1 .dots button >> nth=3'); await p.waitForTimeout(600);
    await p.click('#pg3 .stp-b[data-key="fuelPrice"][data-v="0.5"]'); await p.waitForTimeout(400);
    check(/₹103\.5/.test(await car()), 'tapping + raises the petrol price', await car());
    check(/kg CO₂/.test(await p.locator('#pg3 .cw').innerText()) && await p.locator('#pg3 [data-act="shareLoc"]').count() === 1, 'car page shows litres, CO₂, idling and Share my location');
    check(p.errs.length === 0, 'no script errors (new pages)', p.errs.join(' | '));
    await p.context().close();
    const q = await newPage('?nostart&practice=launch');
    await q.waitForTimeout(9000);
    const sp = await q.evaluate(() => JSON.parse(localStorage.getItem('speedocar.sprints') || '[]'));
    check(sp.length > 0 && sp[0].t100 > 5 && sp[0].t100 < 25, '0-100 timer catches a launch by itself', JSON.stringify(sp[0]));
    check(q.errs.length === 0, 'no script errors (0-100)', q.errs.join(' | '));
    await q.context().close();
  }
  // 4c. Standing still: a GPS jump and the phone being picked up never lock the screen.
  {
    const p = await newPage();
    await p.context().setGeolocation({ ...north(0), accuracy: 5 }); await p.waitForTimeout(1000);
    await p.context().setGeolocation({ ...north(25), accuracy: 5 }); await p.waitForTimeout(1000); // one 25 m jump
    await p.context().setGeolocation({ ...north(25), accuracy: 5 }); await p.waitForTimeout(1000);
    check(!(await p.evaluate(() => document.body.classList.contains('moving'))), 'a single GPS jump while standing still does not lock the screen');
    await p.click('button.recbtn'); await p.waitForTimeout(400);
    check(await recOn(p), 'Start still works after a GPS jump');
    await p.context().close();
  }
  // 4b. Parked after a drive and the iPhone stops sending GPS: the screen unlocks again (taps and swipes work).
  {
    const p = await newPage();
    for (let i = 0; i < 10; i++) { await p.context().setGeolocation({ ...north(i * 12), accuracy: 5 }); await p.waitForTimeout(1000); }
    check(await p.evaluate(() => document.body.classList.contains('moving')), 'driving locks the screen');
    await p.waitForTimeout(23000); // no more GPS updates
    check(!(await p.evaluate(() => document.body.classList.contains('moving'))), 'no GPS for 20 s after stopping unlocks the screen');
    await p.click('button.recbtn'); await p.waitForTimeout(500);
    check(await recOn(p), 'Start can be tapped again after the unlock');
    check(p.errs.length === 0, 'no script errors (GPS goes quiet)', p.errs.join(' | '));
    await p.context().close();
  }
  // 4a. Driving off WITHOUT pressing Start: nothing is recorded (Start / Stop only).
  {
    const p = await newPage();
    for (let i = 0; i < 8; i++) { await p.context().setGeolocation({ ...north(i * 12), accuracy: 5 }); await p.waitForTimeout(1000); }
    check(!(await recOn(p)), 'driving without pressing Start does not record');
    await p.context().close();
  }
  // 4. Start pressed, then driving off: recording carries on and the screen locks.
  {
    const p = await newPage();
    await p.click('.recbtn'); await p.waitForTimeout(400);
    for (let i = 0; i < 12; i++) { await p.context().setGeolocation({ ...north(i * 12), accuracy: 5 }); await p.waitForTimeout(1000); }
    const v = +(await txt(p, '.g-v'));
    check(v >= 30 && v <= 55, 'driving at ~43 km/h shows the speed', `got ${v}`);
    check(await recOn(p), 'recording carries on while driving');
    check(/Recording/.test(await txt(p, '.recbtn')) && (await p.locator('button.recbtn').count()) === 0, 'while driving the record button cannot be tapped');
    // stop: GPS stays put, speed returns to 0
    for (let i = 0; i < 4; i++) { await p.context().setGeolocation({ ...north(11 * 12), accuracy: 5 }); await p.waitForTimeout(1000); }
    check((await txt(p, '.g-v')).trim() === '0', 'stopping returns to 0 km/h', await txt(p, '.g-v'));
    check(await recOn(p) && /Stop/.test(await txt(p, '.recbtn')), 'once parked it keeps recording until Stop is tapped');
    check(p.errs.length === 0, 'no script errors (driving)', p.errs.join(' | '));
    await p.context().close();
  }
  await b.close();
  console.log(fails ? `${fails} UI check(s) failed` : 'all UI checks passed');
  process.exit(fails ? 1 : 0);
})().catch((e) => { console.log(`::error title=UI tests crashed::${String(e.stack || e).replace(/\n/g, ' ')}`); process.exit(1); });
