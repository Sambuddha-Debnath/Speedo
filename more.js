// Features brought over from the classic Speedo web app (classic/), rebuilt for the car app:
// app log, speed-alert beep, live acceleration and braking, tilt (pitch/roll) referenced to GPS,
// analog dial, old-trip import, trip events, distance windows, exports and GitHub uploads.
import { createTiltReference, tiltReferenceAtAngle, calculateTiltAngles, validTiltReference } from './lib/tilt-reference.js';
import { createGpsReference, trustGpsReference, serialiseGpsReference, applyGpsReference, isGpsReferenceConfident, updateGpsReference } from './lib/gps-reference.js';
import { detectEvents } from './lib/event-detector.js';
import { calculateScore, calculateControlScore } from './lib/scoring-engine.js';
import { buildDistanceWindows, distanceWeightedScore } from './lib/analytics-dashboard.js';

const ls = {
  get(k, d) { try { const v = localStorage.getItem('speedocar.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem('speedocar.' + k, JSON.stringify(v)); } catch {} },
};

// ---------- App log (the classic app's debug log, kept on the phone) ----------
export const log = {
  items: ls.get('log', []),
  add(kind, data = {}) {
    this.items.push({ t: Date.now(), kind, ...data });
    if (this.items.length > 600) this.items.splice(0, this.items.length - 600);
    clearTimeout(this.timer);
    this.timer = setTimeout(() => ls.set('log', this.items), 1500);
  },
  clear() { this.items = []; ls.set('log', []); },
  text(blur = true) {
    const b = (v) => (blur && typeof v === 'number' ? Math.round(v * 100) / 100 : v);
    return this.items.map((e) => {
      const { t, kind, ...rest } = e;
      for (const k of ['lat', 'lon']) if (k in rest) rest[k] = b(rest[k]);
      return `${new Date(t).toISOString()} ${kind} ${JSON.stringify(rest)}`;
    }).join('\n');
  },
};
window.addEventListener('error', (e) => log.add('error', { msg: String(e.message || e) }));
window.addEventListener('unhandledrejection', (e) => log.add('error', { msg: String(e.reason?.message || e.reason) }));

// ---------- Sound: a short chime for speed alerts (Web Audio; needs one tap first) ----------
export const chime = {
  ctx: null,
  unlock() {
    try {
      if (!this.ctx) this.ctx = new (window.AudioContext || window.webkitAudioContext)();
      if (this.ctx.state === 'suspended') this.ctx.resume();
    } catch {}
  },
  play(times = 2) {
    if (!this.ctx) return;
    const now = this.ctx.currentTime;
    for (let i = 0; i < times; i++) {
      const o = this.ctx.createOscillator(), g = this.ctx.createGain();
      o.type = 'sine'; o.frequency.value = 1046;
      g.gain.setValueAtTime(0.0001, now + i * 0.22);
      g.gain.exponentialRampToValueAtTime(0.35, now + i * 0.22 + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, now + i * 0.22 + 0.16);
      o.connect(g).connect(this.ctx.destination);
      o.start(now + i * 0.22); o.stop(now + i * 0.22 + 0.18);
    }
    if (navigator.vibrate) navigator.vibrate([120, 80, 120]);
  },
};

// ---------- Speed alert ----------
// mode 'limit': above the posted limit + tolerance; 'fixed': above a speed you choose; 'off'.
export function alertLine(v, lim, settings) {
  if (settings.alertMode === 'fixed') return Number(settings.alertKmh) || 0;
  if (settings.alertMode === 'limit' && lim) return lim + (Number(settings.alertTolerance) || 0);
  return 0;
}
export const speedAlert = {
  over: false, last: 0,
  check(v, lim, settings) {
    const line = alertLine(v, lim, settings);
    const over = line > 0 && v > line;
    const now = Date.now();
    if (over && settings.alertBeep && (!this.over || now - this.last > 12000)) { chime.play(2); this.last = now; log.add('alert', { v: Math.round(v), line }); }
    this.over = over;
    return over;
  },
};

// ---------- GPS speed filter ----------
// GPS speed as the phone reports it, with three fixes: when Safari gives no speed, work it out from the
// distance moved (only when the move is bigger than the GPS error); drop one-off jumps no car can make
// (over ~25 km/h in a second); and standing still reads 0. GPS wanders a few metres and reports 1-6 km/h
// while parked, so speed stays 0 until the car is clearly moving (7 km/h or more on two fixes in a row
// with a decent fix) and goes back to 0 below 3 km/h.
const distM = (aLat, aLon, bLat, bLon) => {
  const r = Math.PI / 180, x = (bLon - aLon) * r * Math.cos((aLat + bLat) / 2 * r), y = (bLat - aLat) * r;
  return Math.hypot(x, y) * 6371000;
};
export function makeSpeedFilter() {
  let last = null; const gate = { still: true, hits: 0 };
  const fn = (c, t) => {
    let v = c.speed != null && c.speed >= 0 ? c.speed * 3.6 : null;
    const prev = last, acc = c.accuracy ?? 99;
    if ((v == null || v === 0) && prev && acc <= 25) {
      // No speed from the phone (or a stuck 0): use the distance moved, if it's more than the GPS error.
      const dt = (t - prev.t) / 1000, d = distM(prev.lat, prev.lon, c.latitude, c.longitude);
      if (dt >= 0.8 && dt <= 5) { const pv = d > Math.max(acc, 5) ? d / dt * 3.6 : 0; if (v == null || pv >= 7) v = pv; }
    }
    if (v != null && prev?.raw != null) {
      const dt = Math.max(0.5, (t - prev.t) / 1000);
      if (Math.abs(v - prev.raw) / dt > 25 && !prev.held) { last = { ...prev, t, lat: c.latitude, lon: c.longitude, held: true }; return prev.v; }
    }
    const raw = v;
    if (v != null) {
      if (gate.still) {
        if (v >= 7 && acc <= 30) { if (++gate.hits >= 2) { gate.still = false; gate.hits = 0; } else v = 0; }
        else { gate.hits = 0; v = 0; }
      } else if (v < 3) { gate.still = true; v = 0; }
    }
    last = { t, lat: c.latitude, lon: c.longitude, v, raw };
    return v;
  };
  fn.gate = gate;
  return fn;
}

// ---------- Live speed, acceleration and braking ----------
// GPS gives speed about once a second. The phone's accelerometer (60 times a second) fills the gaps:
// Speedo learns which way the car's "forward" points in the phone's frame by matching the sensor
// against GPS speed changes, then reads speeding up / braking straight from the sensor and nudges
// the shown speed between fixes. Until it has learned (a few speed changes), it falls back to GPS.
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
export const motion = {
  a: 0, aGps: 0, peakAccel: 0, peakBrake: 0, source: 'gps', stopped: true,
  fix: null,            // last accepted GPS speed sample { t, v (km/h) }
  win: [0, 0, 0], winN: 0, lp: [0, 0, 0], lastEv: 0, sensorAt: 0,
  learn: [0, 0, 0], learnN: 0, F: null, agree: 0, listening: false,
  /** Start the accelerometer. On iPhone the Motion & Orientation permission asked for tilt covers this too. */
  listen() {
    if (this.listening || !window.DeviceMotionEvent) return;
    window.addEventListener('devicemotion', (e) => this.onMotion(e));
    this.listening = true;
  },
  /** Horizontal part of the phone's acceleration (gravity removed), in the phone's own axes. */
  horizontal(acc) {
    const u = tilt.su;
    if (!u) return null;
    const n = Math.hypot(u[0], u[1], u[2]) || 1, un = [u[0] / n, u[1] / n, u[2] / n];
    const k = dot(acc, un);
    return [acc[0] - k * un[0], acc[1] - k * un[1], acc[2] - k * un[2]];
  },
  onMotion(e) {
    const a = e.acceleration;
    if (!a || !Number.isFinite(a.x) || !Number.isFinite(a.y) || !Number.isFinite(a.z)) return;
    const h = this.horizontal([a.x, a.y, a.z]);
    if (!h) return;
    const now = performance.now(), dt = this.lastEv ? Math.min(0.1, (now - this.lastEv) / 1000) : 0.016;
    this.lastEv = now; this.sensorAt = Date.now();
    const k = 1 - Math.exp(-dt / 0.25); // ~0.25 s smoothing: quick, but not jittery
    for (let i = 0; i < 3; i++) { this.lp[i] += k * (h[i] - this.lp[i]); this.win[i] += h[i]; }
    this.winN++;
    if (this.stopped) { this.a = 0; return; } // standing still: hand or engine shake is not speeding up
    if (this.F && this.agree >= 0) {
      const v = dot(this.lp, this.F);
      this.a = Math.abs(v) < 0.25 ? 0 : v;
      this.source = 'sensor';
      this.peaks();
    }
  },
  peaks() {
    if (this.stopped || Math.abs(this.a) > 9) return;
    if (this.a > this.peakAccel) this.peakAccel = this.a;
    if (-this.a > this.peakBrake) this.peakBrake = -this.a;
  },
  /** Each GPS fix: GPS acceleration, and teach the sensor which way is forward. */
  onFix(f, rawKmh) {
    if (rawKmh == null || !Number.isFinite(rawKmh)) return;
    const p = this.fix;
    this.stopped = rawKmh === 0;
    if (this.stopped) { this.fix = { t: f.time, v: 0 }; this.a = 0; this.aGps = 0; this.win = [0, 0, 0]; this.winN = 0; return; }
    this.fix = { t: f.time, v: rawKmh };
    const mean = this.winN ? this.win.map((x) => x / this.winN) : null;
    this.win = [0, 0, 0]; this.winN = 0;
    if (!p) return;
    const dt = (f.time - p.t) / 1000;
    if (dt <= 0.2 || dt > 3) return;
    const g = ((rawKmh - p.v) / 3.6) / dt;
    if (Math.abs(g) > 10) return; // GPS glitch
    this.aGps += 0.6 * (g - this.aGps);
    if (mean && Math.abs(g) >= 0.5 && rawKmh > 5 && (f.course == null || this.turnOk(f))) {
      // Sensor pointing the same way as the GPS speed change = the car's forward axis.
      for (let i = 0; i < 3; i++) this.learn[i] += mean[i] * Math.sign(g) * Math.min(Math.abs(g), 3);
      this.learnN++;
      const n = Math.hypot(...this.learn);
      if (this.learnN >= 6 && n > 0) {
        const F = this.learn.map((x) => x / n);
        const s = dot(mean, F);
        this.agree = Math.max(-3, Math.min(10, this.agree + (Math.sign(s) === Math.sign(g) ? 1 : -1)));
        this.F = F;
        if (this.agree < 0) { this.learn = [0, 0, 0]; this.learnN = 0; this.F = null; this.agree = 0; } // phone moved: learn again
      }
    }
    if (!this.F || this.agree < 0 || Date.now() - this.sensorAt > 1500) { this.a = Math.abs(this.aGps) < 0.25 ? 0 : this.aGps; this.source = 'gps'; this.peaks(); }
  },
  turnOk(f) { const prev = this.lastCourse; this.lastCourse = f.course; return prev == null || Math.abs(((f.course - prev + 540) % 360) - 180) < 8; },
  /** Speed to show: the last GPS speed, carried forward by the sensor for up to 1.5 s. */
  liveKmh(now = Date.now()) {
    if (!this.fix) return null;
    if (this.stopped) return 0;
    const age = (now - this.fix.t) / 1000;
    let v = this.fix.v;
    if (this.source === 'sensor' && age > 0 && age < 1.5) v += this.a * 3.6 * age;
    return Math.max(0, v);
  },
  reset() { this.peakAccel = 0; this.peakBrake = 0; },
};

// ---------- Tilt: pitch and roll from the motion sensor, referenced to GPS ----------
const screenAngle = () => {
  const a = screen.orientation && Number.isFinite(screen.orientation.angle) ? screen.orientation.angle : window.orientation;
  return Number.isFinite(a) ? ((a % 360) + 360) % 360 : 0;
};
export const tilt = {
  state: 'off', u: null, su: null, cal: null, gps: createGpsReference(null), auto: false, samples: [], t0: 0,
  p: 0, r: 0, pm: 0, rm: 0, demoAt: 0, saved: 0, prevHd: null, prevV: null, prevT: 0, listening: false,
  init() {
    const t = ls.get('tilt', null);
    if (t && t.cal) {
      const ref = Number.isFinite(t.cal.angle) ? t.cal : { ...t.cal, angle: screenAngle() };
      if (validTiltReference(ref)) { this.cal = ref; this.gps = createGpsReference(t.gps || { dP: 0, dR: 0, sg: 1, n: 30 }); }
    }
    setInterval(() => this.tick(), 100);
  },
  save() { ls.set('tilt', { cal: this.cal, gps: serialiseGpsReference(this.gps) }); },
  onOri(e) {
    if (!Number.isFinite(e.beta) || !Number.isFinite(e.gamma)) return;
    const b = e.beta * Math.PI / 180, g = e.gamma * Math.PI / 180;
    this.u = [-Math.cos(b) * Math.sin(g), Math.sin(b), Math.cos(b) * Math.cos(g)]; // world "up" in device axes
  },
  listen() {
    if (!this.listening) { window.addEventListener('deviceorientation', (e) => this.onOri(e)); this.listening = true; }
    motion.listen();
    if (this.state !== 'ok' && this.state !== 'cal') { this.state = 'wait'; this.t0 = Date.now(); }
  },
  /** Call from a tap: iPhone asks for Motion & Orientation access once. */
  ask(force = false) {
    if (this.state === 'ok' || this.state === 'cal' || this.asking) return;
    if (!force && this.state === 'wait' && Date.now() - this.t0 < 2500) return; // still starting
    const DO = window.DeviceOrientationEvent, DM = window.DeviceMotionEvent;
    if (!DO) { this.state = 'none'; return; }
    if (typeof DO.requestPermission === 'function') {
      // Orientation first (that's the one tilt needs); motion shares the same iPhone permission.
      this.asking = true;
      let p;
      try { p = DO.requestPermission(); } catch { this.asking = false; return; }
      p.then((r) => {
        this.asking = false; log.add('tilt', { perm: r });
        if (r === 'granted') { if (DM && typeof DM.requestPermission === 'function') DM.requestPermission().catch(() => {}); this.listen(); }
        else this.state = 'denied';
      }).catch(() => { this.asking = false; });
      return;
    }
    this.listen();
  },
  /** "The car is level now" (a tap while parked on flat ground). */
  level() { this.ask(); this.samples = []; this.t0 = Date.now(); this.state = 'cal'; this.auto = false; },
  demo() { this.demoAt = Date.now(); },
  finishCal() {
    const a = [0, 0, 0];
    for (const u of this.samples) { a[0] += u[0]; a[1] += u[1]; a[2] += u[2]; }
    const ref = createTiltReference(a, screenAngle());
    if (!ref) { this.state = 'none'; return; }
    this.cal = ref; this.state = 'ok';
    if (this.auto) this.gps = createGpsReference(null); else trustGpsReference(this.gps);
    this.save();
    log.add('tilt', { cal: this.auto ? 'auto' : 'level' });
  },
  tick() {
    if (this.u) this.su = this.su ? this.su.map((x, i) => x + 0.1 * (this.u[i] - x)) : this.u.slice();
    if (this.state === 'wait' && this.su) { if (this.cal) this.state = 'ok'; else { this.samples = []; this.t0 = Date.now(); this.state = 'cal'; this.auto = true; } }
    if (this.state === 'wait' && !this.u && Date.now() - this.t0 > 4000) this.state = 'none';
    if (this.state === 'cal') {
      if (this.su) this.samples.push(this.su.slice());
      const el = Date.now() - this.t0;
      if (el >= 1200 && this.samples.length >= 5) this.finishCal(); else if (el > 5000) this.state = 'none';
    }
    if (this.state === 'ok' && this.cal && this.su) {
      const ang = calculateTiltAngles(this.su, tiltReferenceAtAngle(this.cal, screenAngle()));
      this.pm = ang.pitch; this.rm = ang.roll;
      const adj = applyGpsReference(this.gps, ang.pitch, ang.roll);
      this.p = adj.pitch; this.r = adj.roll; // nose up and right side down are positive
      if (isGpsReferenceConfident(this.gps) && Date.now() - this.saved > 15000) { this.saved = Date.now(); this.save(); }
    }
  },
  /** Each GPS fix: on steady straight roads, compare the phone with the road grade GPS sees. */
  onFix(f, gradePct) {
    if (this.state !== 'ok') return;
    const v = (f.speedKmh ?? 0) / 3.6, hd = f.course != null && v >= 1.4 ? f.course : null;
    const el = (f.time - this.prevT) / 1000;
    let rate = 0, ac = 0;
    if (hd != null && this.prevHd != null && this.prevT && el > 0) {
      rate = Math.abs(((hd - this.prevHd + 540) % 360) - 180) / el; ac = (v - this.prevV) / el;
    }
    this.prevHd = hd; this.prevV = v; this.prevT = f.time;
    if (hd == null) return;
    const g = Number.isFinite(gradePct) ? Math.atan(gradePct / 100) * 180 / Math.PI : null;
    const res = updateGpsReference(this.gps, { pitch: this.pm, roll: this.rm, speed: v, yawRate: rate, accel: ac, dt: el, gradeDeg: g });
    if (res.flipped) { log.add('tilt', { signflip: this.gps.sg }); this.save(); }
  },
  read() {
    if (this.demoAt) {
      const t = (Date.now() - this.demoAt) / 1000;
      if (t <= 14) return { ok: true, pitch: 8 * Math.sin(t * 1.1), roll: 6 * Math.sin(t * 1.7 + 1), demo: true };
      this.demoAt = 0;
    }
    if (this.state !== 'ok') return { ok: false, state: this.state };
    return { ok: true, pitch: this.p, roll: this.r, est: !isGpsReferenceConfident(this.gps) };
  },
};

/** The two car line drawings: side view for pitch, rear view for roll (true angles). */
export function tiltCars(t, size = 'normal') {
  const c = (x) => Math.max(-60, Math.min(60, x));
  const g = 1, p = t.ok ? t.pitch : 0, r = t.ok ? t.roll : 0; // true angles, drawn as they are
  const deg = (v) => (Math.abs(v) < 0.5 ? '0°' : `${v > 0 ? '+' : '−'}${Math.round(Math.abs(v))}°`);
  const warn = t.ok && Math.max(Math.abs(p), Math.abs(r)) >= 20;
  const label = !t.ok ? ({ denied: 'Motion off: reopen Safari, tap', none: 'No tilt sensor', cal: 'Levelling…', wait: 'Starting…' }[t.state] || 'Tap to start tilt') : null;
  const h = size === 'big' ? 'clamp(60px,20vh,110px)' : size === 'strip' ? 'clamp(22px,7vh,34px)' : 'clamp(40px,12vh,70px)';
  return `<div class="tilt${warn ? ' warn' : ''}">
    <div class="tc"><svg viewBox="0 0 120 60" style="height:${h}"><line class="gl" x1="6" y1="52" x2="114" y2="52"/><g class="cg" style="transform-origin:60px 44px;transform:rotate(${(-c(p * g)).toFixed(1)}deg)"><path class="cb" d="M14 42V34Q14 30 20 29L38 27L48 17Q50 15 54 15H80Q84 15 87 18L96 28L104 30Q108 31 108 36V42Z"/><circle class="cw" cx="34" cy="44" r="8"/><circle class="cw" cx="88" cy="44" r="8"/></g></svg>
      <div class="tv">${t.ok ? deg(p) : '–'}</div><div class="tl">${t.ok ? (Math.abs(p) < 1.5 ? 'Level' : p > 0 ? 'Nose up' : 'Nose down') : 'Pitch'}</div></div>
    <div class="tc"><svg viewBox="0 0 120 60" style="height:${h}"><line class="gl" x1="6" y1="52" x2="114" y2="52"/><g class="cg" style="transform-origin:60px 45px;transform:rotate(${c(r * g).toFixed(1)}deg)"><path class="cb" d="M32 40V30Q32 26 36 25L42 14Q44 11 48 11H72Q76 11 78 14L84 25Q88 26 88 30V40Z"/><rect class="cw" x="30" y="38" width="10" height="14" rx="2"/><rect class="cw" x="80" y="38" width="10" height="14" rx="2"/></g></svg>
      <div class="tv">${t.ok ? deg(r) : '–'}</div><div class="tl">${t.ok ? (Math.abs(r) < 1.5 ? 'Level' : r > 0 ? 'Leans right' : 'Leans left') : 'Roll'}</div></div>
    ${label ? `<div class="tnote">${label}</div>` : t.est ? '<div class="tnote">Still learning from GPS</div>' : t.demo ? '<div class="tnote">Demo</div>' : ''}</div>`;
}

// ---------- Analog dial ----------
export function dial(v, line, max = 180) {
  const a0 = -225, sweep = 270, ang = (x) => a0 + sweep * Math.min(1, Math.max(0, x / max));
  const pt = (deg, r) => { const t = deg * Math.PI / 180; return [100 + r * Math.cos(t), 100 + r * Math.sin(t)]; };
  const arc = (from, to, r) => { const [x1, y1] = pt(ang(from), r), [x2, y2] = pt(ang(to), r); return `M${x1.toFixed(1)} ${y1.toFixed(1)}A${r} ${r} 0 ${ang(to) - ang(from) > 180 ? 1 : 0} 1 ${x2.toFixed(1)} ${y2.toFixed(1)}`; };
  let ticks = '';
  for (let s = 0; s <= max; s += 20) { const [x1, y1] = pt(ang(s), 84), [x2, y2] = pt(ang(s), 74), [tx, ty] = pt(ang(s), 60); ticks += `<line x1="${x1.toFixed(1)}" y1="${y1.toFixed(1)}" x2="${x2.toFixed(1)}" y2="${y2.toFixed(1)}" class="dt"/><text x="${tx.toFixed(1)}" y="${(ty + 4).toFixed(1)}" class="dn">${s}</text>`; }
  const [nx, ny] = pt(ang(v), 80);
  return `<svg viewBox="0 0 200 182" class="dial"><path d="${arc(0, max, 84)}" class="dtrack"/>${line > 0 ? `<path d="${arc(line, max, 84)}" class="dred"/>` : ''}
    <path d="${arc(0, Math.max(0.01, v), 84)}" class="dval"/>${ticks}<line x1="100" y1="100" x2="${nx.toFixed(1)}" y2="${ny.toFixed(1)}" class="dneedle"/><circle cx="100" cy="100" r="7" class="dhub"/>
    <text x="100" y="176" class="dv">${Math.round(v)}</text></svg>`;
}

// ---------- Old trips and places from the classic Speedo (same website, same phone) ----------
function openExisting(name) {
  return new Promise((resolve) => {
    let created = false;
    const rq = indexedDB.open(name);
    rq.onupgradeneeded = () => { created = true; rq.transaction.abort(); };
    rq.onsuccess = () => resolve(created ? null : rq.result);
    rq.onerror = () => resolve(null);
  });
}
const getAll = (db, store) => new Promise((resolve) => {
  try { const r = db.transaction(store).objectStore(store).getAll(); r.onsuccess = () => resolve(r.result || []); r.onerror = () => resolve([]); } catch { resolve([]); }
});
/** Returns { trips: [{ start, pts }], places: [{ name, sub, lat, lon }] } without changing the old data. */
export async function readClassic() {
  const out = [];
  try {
    const legacy = JSON.parse(localStorage.getItem('speedo.trips') || '[]');
    for (const t of Array.isArray(legacy) ? legacy : []) {
      if (t.sim || !Array.isArray(t.p) || t.p.length < 5) continue;
      out.push({ start: t.s, pts: t.p.map((r) => [r[0] * 1000, +r[1], +r[2], r[3] === '' ? null : +r[3], null, r[5] === '' ? null : +r[5], r[4] === '' || r[4] == null ? null : +r[4], null]) });
    }
  } catch {}
  const places = [];
  const db = await openExisting('speedo-ai');
  if (db) {
    const names = [...db.objectStoreNames];
    if (names.includes('trips') && names.includes('tripSamples')) {
      const [trips, samples] = await Promise.all([getAll(db, 'trips'), getAll(db, 'tripSamples')]);
      const by = new Map();
      for (const s of samples) { if (!by.has(s.tripId)) by.set(s.tripId, []); by.get(s.tripId).push(s); }
      for (const t of trips) {
        if (t.simulated) continue;
        const ss = (by.get(t.tripId) || []).sort((a, b) => a.timestamp - b.timestamp);
        if (ss.length < 5) continue;
        out.push({ start: t.startTime || ss[0].timestamp, pts: ss.map((s) => [s.timestamp, s.gps?.latitude, s.gps?.longitude, s.vehicle?.speed ?? null, s.vehicle?.heading ?? null, s.gps?.accuracy ?? null, s.vehicle?.altitude ?? null, s.road?.speedLimit ?? null]).filter((p) => Number.isFinite(p[1]) && Number.isFinite(p[2])) });
      }
    }
    if (names.includes('places')) for (const p of await getAll(db, 'places')) if (Number.isFinite(+p.latitude) && Number.isFinite(+p.longitude)) places.push({ name: p.name || 'Saved spot', sub: p.description || p.category || '', lat: +p.latitude, lon: +p.longitude });
    db.close();
  }
  // The same drive can be in both stores: keep the copy with more points.
  out.sort((a, b) => a.start - b.start);
  const trips = [];
  for (const t of out) {
    const prev = trips[trips.length - 1];
    if (prev && Math.abs(prev.start - t.start) < 120000) { if (t.pts.length > prev.pts.length) trips[trips.length - 1] = t; } else trips.push(t);
  }
  return { trips, places };
}

// ---------- Trip events (the classic app's event detector) ----------
const EVENT_NAMES = { possible_harsh_braking: 'Hard brake', possible_harsh_acceleration: 'Hard acceleration', possible_sharp_corner: 'Sharp corner', overspeed: 'Over the limit', prolonged_overspeed: 'Over the limit for a minute' };
// ---------- The Speedo AI grade (the classic app's scoring engine): live and after each trip ----------
export function aiGrade(pts) {
  const samples = toSamples(pts);
  const events = detectEvents(samples);
  const safety = calculateScore(samples, events), control = calculateControlScore(samples);
  const n = (t) => events.filter((e) => e.eventType === t).length;
  return { score: safety.score, label: safety.label, control: control.score, controlLabel: control.label,
    hardBrakes: n('possible_harsh_braking'), hardAccel: n('possible_harsh_acceleration'), corners: n('possible_sharp_corner'), overspeed: n('overspeed'),
    components: safety.components || null, maxima: safety.maxima || null, notes: safety.notes || [], speedAssessed: !!safety.speedAssessed };
}
function toSamples(pts) {
  return pts.map((p) => ({
    timestamp: p[0], gps: { latitude: p[1], longitude: p[2], accuracy: p[5] ?? null },
    vehicle: { speed: p[3] ?? null, heading: p[4] ?? null, altitude: p[6] ?? null, gradient: null },
    motion: {}, road: { speedLimit: p[7] ?? null, speedLimitSource: p[7] ? 'osm' : null },
    quality: { gpsValid: (p[5] ?? 99) <= 40 || p[5] == null, speedValid: p[3] != null && p[3] >= 0 && p[3] <= 250, motionValid: false },
  }));
}
export function tripEvents(pts) {
  const samples = toSamples(pts);
  return detectEvents(samples).filter((e) => EVENT_NAMES[e.eventType]).map((e) => ({ name: EVENT_NAMES[e.eventType], at: e.timestamp, high: e.severity === 'high', value: e.value, unit: e.unit }));
}

// ---------- Score by distance (the classic app's distance windows) ----------
export function scoreWindows(trips, windowKm) {
  const recs = trips.map((t) => ({ tripId: t.id, startTime: t.start, distanceKm: t.distanceKm, safetyScore: t.score >= 0 ? t.score : null, controlScore: t.control >= 0 ? t.control : null }));
  const w = buildDistanceWindows(recs, windowKm);
  return { windows: w, score: distanceWeightedScore(w, 'safetyScore'), control: distanceWeightedScore(w, 'controlScore') };
}

// ---------- Files and GitHub ----------
export async function saveFile(name, text, type) {
  const file = new File([text], name, { type });
  if (navigator.canShare && navigator.canShare({ files: [file] })) { try { await navigator.share({ files: [file], title: name }); return; } catch (e) { if (e.name === 'AbortError') return; } }
  const a = document.createElement('a'); a.href = URL.createObjectURL(file); a.download = name; document.body.appendChild(a); a.click(); a.remove();
}
export function tripsCsv(list) {
  const rows = ['trip_start,time_iso,lat,lon,speed_kmh,heading_deg,accuracy_m,altitude_m,limit_kmh'];
  for (const { meta, pts } of list) for (const p of pts) rows.push([new Date(meta.start).toISOString(), new Date(p[0]).toISOString(), p[1], p[2], p[3] ?? '', p[4] ?? '', p[5] ?? '', p[6] ?? '', p[7] ?? ''].join(','));
  return rows.join('\n');
}
function b64(text) {
  const bytes = new TextEncoder().encode(text); let bin = '';
  for (let i = 0; i < bytes.length; i += 8192) bin += String.fromCharCode(...bytes.subarray(i, i + 8192));
  return btoa(bin);
}
/** Creates a new file in the repository (never overwrites). The token is not saved. */
export async function sendToGitHub(repo, token, path, text, message) {
  repo = String(repo || '').trim(); token = String(token || '').trim();
  if (!/^[\w.-]+\/[\w.-]+$/.test(repo)) throw new Error('Enter the repository as owner/name');
  if (!token) throw new Error('Enter a token with Contents: read and write');
  const headers = { Accept: 'application/vnd.github+json', Authorization: `Bearer ${token}`, 'X-GitHub-Api-Version': '2022-11-28' };
  const url = `https://api.github.com/repos/${repo}/contents/${path}`;
  const r = await fetch(url, { method: 'PUT', headers: { ...headers, 'Content-Type': 'application/json' }, body: JSON.stringify({ message, content: b64(text) }) });
  if (!r.ok) { let m = `GitHub said ${r.status}`; try { m = (await r.json()).message || m; } catch {} throw new Error(m); }
  return r.json();
}
