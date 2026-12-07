// Functional tests for the drive logic (run: node --test tests/functional.test.mjs). No browser needed.
import test from 'node:test';
import assert from 'node:assert/strict';
globalThis.window = { addEventListener() {} };
const { makeSpeedFilter, motion, aiGrade } = await import('../more.js');

const base = { lat: 12.9756, lon: 77.606 };
const at = (m, b = base) => ({ latitude: b.lat + m / 111320, longitude: b.lon });

test('standing still with GPS jitter reads 0 km/h (no speed from the phone)', () => {
  const f = makeSpeedFilter();
  let t = 0, out = [];
  for (let i = 0; i < 60; i++) { t += 1000; out.push(f({ ...at((i % 2 ? 4 : -4)), accuracy: 10, speed: null }, t)); }
  assert.ok(out.every((v) => v === 0 || v == null), `got ${out.filter((v) => v).join(',')}`);
});
test('standing still with noisy phone speed (1-6 km/h) reads 0', () => {
  const f = makeSpeedFilter();
  let t = 0;
  for (let i = 0; i < 60; i++) { t += 1000; assert.equal(f({ ...at(0), accuracy: 8, speed: (1 + (i % 5)) / 3.6 }, t), 0); }
});
test('a single 8 km/h blip while parked stays 0', () => {
  const f = makeSpeedFilter();
  assert.equal(f({ ...at(0), accuracy: 8, speed: 0 }, 1000), 0);
  assert.equal(f({ ...at(0), accuracy: 8, speed: 8 / 3.6 }, 2000), 0);
  assert.equal(f({ ...at(0), accuracy: 8, speed: 0 }, 3000), 0);
});
test('driving away is picked up within two fixes and stopping returns to 0', () => {
  const f = makeSpeedFilter();
  let t = 0; const vs = [0, 8, 12, 16, 20, 24, 20, 10, 4, 2, 0];
  const out = vs.map((v) => f({ ...at(0), accuracy: 6, speed: v / 3.6 }, (t += 1000)));
  assert.equal(out[1], 0); assert.ok(out[2] > 10); assert.ok(out[5] > 20);
  assert.equal(out[9], 0); assert.equal(out[10], 0);
});
test('phone says 0 km/h but the car is clearly moving: speed comes from the distance moved', () => {
  const f = makeSpeedFilter();
  let t = 0, out = [];
  for (let i = 0; i < 8; i++) out.push(f({ ...at(i * 12), accuracy: 5, speed: 0 }, (t += 1000)));
  assert.ok(out[7] > 35 && out[7] < 50, `got ${out.join(',')}`);
});
test('a one-off GPS spike while driving is dropped', () => {
  const f = makeSpeedFilter();
  let t = 0;
  for (const v of [0, 30, 32, 34]) f({ ...at(0), accuracy: 6, speed: v / 3.6 }, (t += 1000));
  assert.ok(f({ ...at(0), accuracy: 6, speed: 250 / 3.6 }, (t += 1000)) < 40);
});
test('motion: stopped means no speeding up / braking and 0 km/h', () => {
  motion.reset(); motion.onFix({ time: 1000 }, 0);
  motion.onMotion({ acceleration: { x: 2, y: 1, z: 0.5 } });
  assert.equal(motion.a, 0); assert.equal(motion.liveKmh(1500), 0);
  assert.equal(motion.peakAccel, 0); assert.equal(motion.peakBrake, 0);
});
test('motion: GPS acceleration while driving is reported, tiny wobble is 0', () => {
  motion.reset();
  motion.onFix({ time: 0 }, 20); motion.onFix({ time: 1000 }, 30); // +10 km/h in 1 s = 2.8 m/s²
  assert.ok(motion.a > 1, `a=${motion.a}`);
  motion.onFix({ time: 2000 }, 30.3); motion.onFix({ time: 3000 }, 30.4); motion.onFix({ time: 4000 }, 30.5);
  assert.ok(Math.abs(motion.a) < 0.3, `a=${motion.a}`);
});
test('AI grade: a smooth 10-minute drive gets a high score; harsh braking scores lower', () => {
  const drive = (brakes) => {
    const pts = []; let lat = base.lat, v = 0;
    for (let s = 0; s < 600; s++) {
      const target = 40 + 8 * Math.sin(s / 30);
      const hard = brakes && s % 120 === 60;
      v = hard ? Math.max(0, v - 30) : v + Math.max(-4, Math.min(4, target - v));
      lat += v / 3.6 / 111320;
      pts.push([s * 1000, lat, base.lon, v, 0, 5, 900, 50]);
    }
    return aiGrade(pts);
  };
  const calm = drive(false), rough = drive(true);
  assert.ok(calm.score != null && calm.score >= 80, `calm ${calm.score}`);
  assert.ok(rough.score < calm.score, `rough ${rough.score} vs calm ${calm.score}`);
  assert.ok(rough.hardBrakes > 0);
});
