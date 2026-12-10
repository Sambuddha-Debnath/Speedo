// Tests for the new features (run: node --test tests/). No browser needed.
import test from 'node:test';
import assert from 'node:assert/strict';
import { FEATURE_DEFAULTS as D, fuelCost, idleMin, rupees, makeSprint, bestSprint, makeBreaks, weekStats, records, mapsLink, driveSummary } from '../features.js';

const MIN = 60000;

test('fuel cost: 19 km at 19 km/l and ₹103/l is ₹103, idle adds its own share', () => {
  const c = fuelCost({ distanceKm: 19, totalMin: 30, movingMin: 30 }, D);
  assert.equal(Math.round(c.rupees), 103);
  assert.equal(c.idleRupees, 0);
  const idle = fuelCost({ distanceKm: 19, totalMin: 40, movingMin: 30 }, D); // 10 min idling at 0.6 l/h = 0.1 l
  assert.equal(Math.round(idle.idleRupees * 10) / 10, 10.3);
  assert.equal(idle.idleMin, 10);
  assert.ok(Math.abs(idle.co2Kg - 1.1 * 2.31) < 1e-9);
});
test('fuel cost adds up a list and copes with bad settings', () => {
  const c = fuelCost([{ distanceKm: 10 }, { distanceKm: 9 }], { ...D, kmpl: 0, fuelPrice: 'x' });
  assert.equal(c.rupees, 0);
  assert.ok(c.litres > 0);
  assert.equal(idleMin({ totalMin: 5, movingMin: 9 }), 0);
  assert.equal(rupees(1234.4), '₹1,234');
  assert.equal(rupees(null), '–');
});

const run = (s, profile, dt = 1000, t0 = 0) => { let t = t0, out = []; for (const v of profile) { const r = s.feed((t += dt), v); if (r) out.push(r); } return out; };
test('0-100: a steady launch at 10 km/h per second gives 0-60 ≈ 6 s and 0-100 ≈ 10 s', () => {
  const s = makeSprint();
  const prof = [0, 0, 0, ...Array.from({ length: 12 }, (_, i) => (i + 1) * 10)];
  const [r] = run(s, prof);
  assert.ok(r, 'a run is found');
  assert.equal(r.t60, 6); assert.equal(r.t100, 10);
});
test('0-100: rolling start (no stop first) is not timed', () => {
  const s = makeSprint();
  assert.equal(run(s, [20, 30, 40, 50, 60, 70, 80, 90, 100, 110]).length, 0);
});
test('0-100: lifting off on the way keeps only the 0-60', () => {
  const s = makeSprint();
  const out = run(s, [0, 0, 0, 15, 30, 45, 60, 70, 60, 50, 60, 80, 100]);
  assert.equal(out.length, 1); assert.ok(out[0].t60 > 0); assert.equal(out[0].t100, null);
});
test('0-100: city creeping (never 60) gives nothing; a run longer than 40 s keeps only its 0-60', () => {
  const s = makeSprint();
  assert.equal(run(s, [0, 0, 10, 20, 30, 20, 0, 0, 0, 10, 25, 40, 35, 0]).length, 0);
  const slow = [0, 0, 0, ...Array.from({ length: 50 }, (_, i) => (i + 1) * 2.2)];
  const [r] = run(makeSprint(), slow); // past 40 s: 100 is never timed, the 0-60 it did is kept
  assert.ok(r && r.t60 > 26 && r.t60 < 29 && r.t100 == null, JSON.stringify(r));
  assert.deepEqual(bestSprint([{ t60: 7, t100: 12 }, { t60: 6.5, t100: null }]), { t60: 6.5, t100: 12 });
});

test('break: asks once after 2 h of driving, again 30 min later; a 15 min stop resets', () => {
  const b = makeBreaks();
  let asks = 0, t = 0;
  for (let m = 0; m <= 150; m++) { if (b.feed((t = m * MIN), 50).ask) asks++; }
  assert.equal(asks, 2, 'at 120 and 150 min');
  for (let m = 1; m <= 16; m++) b.feed(t + m * MIN, 0);
  const after = b.feed(t + 17 * MIN, 50);
  assert.equal(after.due, false); assert.ok(after.drivenMin < 1);
});
test('break: short stops at lights do not reset the clock', () => {
  const b = makeBreaks();
  let r;
  for (let m = 0; m < 125; m++) r = b.feed(m * MIN, m % 10 === 5 ? 0 : 40);
  assert.equal(r.due, true);
});

test('week: km per day starting Monday, totals and distance-weighted score', () => {
  const now = new Date(2026, 11, 10, 18).getTime(); // Thu 10 Dec 2026
  const at = (d, h) => new Date(2026, 11, d, h).getTime();
  const trips = [
    { start: at(7, 9), distanceKm: 10, totalMin: 20, movingMin: 18, score: 90 },  // Mon
    { start: at(10, 9), distanceKm: 30, totalMin: 50, movingMin: 45, score: 70 }, // Thu
    { start: at(6, 9), distanceKm: 99, totalMin: 99, movingMin: 99, score: 10 },  // Sun before: last week
  ];
  const w = weekStats(trips, now, D);
  assert.equal(w.days[0].km, 10); assert.equal(w.days[3].km, 30); assert.equal(w.days[4].future, true);
  assert.equal(w.drives, 2); assert.equal(w.km, 40); assert.equal(w.score, 75);
  const r = records(trips.concat({ start: 1, distanceKm: 1, topKmh: 200, score: 100 }), [{ t60: 8, t100: 14 }]);
  assert.equal(r.long.distanceKm, 99); assert.equal(r.top.topKmh, 200); assert.equal(r.score.score, 90, 'drives under 2 km do not count for best score');
  assert.equal(r.sprint.t100, 14);
});

test('location link and spoken summary', () => {  assert.match(mapsLink({ lat: 12.97, lon: 77.6 }, 'My location'), /^https:\/\/maps\.apple\.com\/\?ll=12\.970000,77\.600000&q=My%20location$/);
  assert.equal(driveSummary({ distanceKm: 12.4, totalMin: 28, movingMin: 28, score: 88 }, D), 'Drive saved. 12 kilometres in 28 minutes. Score 88. Fuel about 67 rupees.');
});
