// Speedo Car for iPhone (web). Ported from the SwiftUI app: same screens, same engine (the shared
// Kotlin core compiled to JavaScript in engine/), no map and no music controls.
// Test hooks (URL): ?screen=home|location|trips|places|settings &demo=drive|trips &theme=day|night
// &search=text &settings=Voice|Display|Trips|Alerts|Demo|About &nostart=1
import * as Engine from './engine/speedo-shared.js';
import { aiGrade, makeSpeedFilter, log, chime, speedAlert, alertLine, motion, tilt, tiltCars, dial, readClassic, tripEvents, scoreWindows, saveFile, tripsCsv, sendToGitHub } from './more.js';
import { FEATURE_DEFAULTS, fuelCost, rupees, makeSprint, bestSprint, makeBreaks, weekStats, records, mapsLink, driveSummary } from './features.js';

const { WebCar, WebRouteBuilder, WebPlaces, WebTrip, WebRoads } = Engine;
const Kit = Engine.Kit.getInstance ? Engine.Kit.getInstance() : Engine.Kit;
const UA = 'SpeedoCar-web/0.1 (personal car display)';
const params = new URLSearchParams(location.search);

// ---------- State ----------
const S = {
  screen: 'home', menuOpen: false, fix: null, car: null, road: null, nav: null, weather: null,
  altTrail: [], startAlt: null, demo: false, moving: false, recording: false, now: new Date(), locationDenied: false,
  tripRange: 1, selectedTrip: null, settingsSection: 'Voice', over: false, tripPane: 'speed', trendKm: 100, driverFilter: '', page: 0, gh: { repo: '', token: '' },
};
const store = {
  get(k, d) { try { const v = localStorage.getItem('speedocar.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem('speedocar.' + k, JSON.stringify(v)); } catch {} },
};
const settings = Object.assign({ voiceOn: true, accent: 'en-IN', theme: 'auto', colour: 'blue', autoRecord: false, cameraAlerts: true,
  alertMode: 'limit', alertTolerance: 3, alertKmh: 80, alertBeep: true, hud: false, speedShow: 'small', liveScoreMin: 10, idlePanel: 'clock', driver: 'Me', blur: true }, FEATURE_DEFAULTS, store.get('settings', {}));
const saveSettings = () => store.set('settings', settings);
// One-time move to the old Speedo look (lime at night, black by day).
if (!store.get('lookV2', false)) { settings.colour = 'classic'; saveSettings(); store.set('lookV2', true); }
// Recording is now only by the Start / Stop button (person's choice, Dec 8).
if (!store.get('recV2', false)) { settings.autoRecord = false; saveSettings(); store.set('recV2', true); }
S.gh.repo = store.get('ghRepo', '');
let places = Object.assign({ home: null, work: null, favourites: [], recents: [] }, store.get('places', {}));
let trips = store.get('trips', []);
const car = new WebCar();
const placeBook = new WebPlaces();
function syncPlaces() {
  store.set('places', places);
  placeBook.clear();
  if (places.home) placeBook.setHome(places.home.lat, places.home.lon, places.home.name);
  if (places.work) placeBook.setWork(places.work.lat, places.work.lon, places.work.name);
  for (const f of places.favourites) placeBook.addFavourite(f.lat, f.lon, f.name);
}
syncPlaces();

// ---------- Helpers ----------
const $ = (s) => document.querySelector(s);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const known = (v) => (v == null || Number.isNaN(v) ? null : v);
const pad = (n) => String(n).padStart(2, '0');
const clock = (d) => `${pad(d.getHours())}:${pad(d.getMinutes())}`;
const DAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const dayText = (d) => `${DAYS[d.getDay()]} ${d.getDate()} ${MONTHS[d.getMonth()]}`;
const whenShort = (d) => `${DAYS[d.getDay()]} ${clock(d)}`;
const km = (v) => (v >= 100 ? v.toFixed(0) : v.toFixed(1));
const mins = (s) => { const m = Math.round(s / 60); return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h ${m % 60} min`; };
const compass = (deg) => ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'][Math.floor((((deg % 360) + 360 + 22.5) % 360) / 45)];
const dist = (a, b) => Kit.distanceM(a.lat, a.lon, b.lat, b.lon);
const same = (a, b) => Math.abs(a.lat - b.lat) < 0.0002 && Math.abs(a.lon - b.lon) < 0.0002;
function show(text) {
  const n = $('#notice');
  n.textContent = text; n.hidden = false;
  clearTimeout(show.t); show.t = setTimeout(() => (n.hidden = true), 3500);
}
async function getJSON(url, timeoutMs = 15000) {
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), timeoutMs);
  try {
    const r = await fetch(url, { signal: ctl.signal });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return await r.json();
  } finally { clearTimeout(t); }
}

// ---------- Icons (inline SVG, stroke = currentColor) ----------
const P = {
  STRAIGHT: 'M12 21V4M5 11l7-7 7 7',
  LEFT: 'M17 21v-8a4 4 0 0 0-4-4H5M10 4L5 9l5 5',
  RIGHT: 'M7 21v-8a4 4 0 0 1 4-4h8M14 4l5 5-5 5',
  SLIGHT_LEFT: 'M15 21v-7L7 6M7 13V6h7',
  SLIGHT_RIGHT: 'M9 21v-7l8-8M17 13V6h-7',
  UTURN: 'M8 21V9a4 4 0 0 1 8 0v4M12 9l4 4 4-4',
  ROUNDABOUT: 'M12 21v-6M12 15a4 4 0 1 0-4-4M16 7l2-4M15 3h3v3',
  ARRIVE: 'M6 21V4M6 4h11l-2 4 2 4H6',
  search: 'M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM21 21l-5-5',
  home: 'M3 11l9-8 9 8M5 10v10h14V10',
  work: 'M4 8h16v12H4zM9 8V5h6v3',
  star: 'M12 3l2.8 5.7 6.2.9-4.5 4.4 1.1 6.2L12 17.3 6.4 20.2l1.1-6.2L3 9.6l6.2-.9z',
  clock: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7v5l3 3',
  pin: 'M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11zM12 7.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z',
  x: 'M6 6l12 12M18 6L6 18',
  speaker: 'M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M18.5 6.5a8 8 0 0 1 0 11',
  mute: 'M4 9h4l5-4v14l-5-4H4zM17 9l5 6M22 9l-5 6',
  sun: 'M12 7a5 5 0 1 0 0 10 5 5 0 0 0 0-10zM12 1v3M12 20v3M1 12h3M20 12h3M4.2 4.2l2.1 2.1M17.7 17.7l2.1 2.1M4.2 19.8l2.1-2.1M17.7 6.3l2.1-2.1',
  moon: 'M20 14.5A8.5 8.5 0 0 1 9.5 4a8.5 8.5 0 1 0 10.5 10.5z',
  share: 'M12 15V3M8 7l4-4 4 4M5 12v8h14v-8',
};
const KIND = { SHARP_LEFT: 'LEFT', SHARP_RIGHT: 'RIGHT', DEPART: 'STRAIGHT' };
const icon = (name, size = 24, sw = 2.2) => {
  const k = P[name] ? name : (P[KIND[name]] ? KIND[name] : 'STRAIGHT');
  const fill = name === 'star' || name === 'moon' ? 'currentColor' : 'none';
  return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="${fill}" stroke="currentColor" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round"><path d="${P[k]}"/></svg>`;
};

// ---------- Look ----------
const ACCENTS = { classic: ['#B8FF5A', '#111111'], blue: ['#4DA3FF', '#0A66D8'], teal: ['#2EC4B6', '#0E8F84'], orange: ['#FF8A3D', '#E0621B'], purple: ['#A78BFA', '#7C4DDB'], green: ['#3DDC84', '#15803D'] };
function isNight() {
  if (settings.theme === 'night') return true;
  if (settings.theme === 'day') return false;
  const now = S.now, h = now.getHours();
  if (S.fix) return Kit.isNight(now.getTime(), S.fix.lat, S.fix.lon, h);
  return h >= 19 || h < 6;
}
function applyLook() {
  const night = isNight();
  document.body.classList.toggle('night', night);
  document.body.classList.toggle('day', !night);
  document.documentElement.style.setProperty('--accent', (ACCENTS[settings.colour] || ACCENTS.blue)[night ? 0 : 1]);
  $('meta[name=theme-color]').setAttribute('content', night ? '#111416' : '#F3F5F6');
}

// ---------- GPS ----------
let watchId = null;
const gpsSpeed = makeSpeedFilter();
function startGps() {
  if (!('geolocation' in navigator) || watchId != null) return;
  watchId = navigator.geolocation.watchPosition((p) => {
    if (S.demo) return;
    const c = p.coords;
    onFix({
      lat: c.latitude, lon: c.longitude,
      speedKmh: gpsSpeed(c, Date.now()), // arrival time: some browsers repeat or skew GPS timestamps
      course: c.heading != null && c.heading >= 0 && !Number.isNaN(c.heading) ? c.heading : null,
      altitude: c.altitude ?? null, accuracy: c.accuracy ?? null, time: p.timestamp || Date.now(),
    });
  }, (e) => { log.add('gpsError', { code: e.code, msg: String(e.message || '') }); if (e.code === 1) { S.locationDenied = true; render(); } }, { enableHighAccuracy: true, maximumAge: 0, timeout: 20000 });
}

function onFix(f) {
  S.fix = f;
  S.now = new Date(); // the phone's clock (some GPS timestamps are off)
  if (!S.demo) store.set('lastFix', { lat: f.lat, lon: f.lon });
  S.car = car.feed(f.time, f.lat, f.lon, f.speedKmh ?? NaN, f.course ?? NaN, f.altitude ?? NaN, f.accuracy ?? NaN);
  roads.onFix(f);
  tripRec.onFix(f);
  liveScore.onFix(f);
  driving.onFix(f);
  motion.onFix(f, f.speedKmh);
  tilt.onFix(f, known(S.car.gradePct));
  extras.onFix(f);
  S.over = speedAlert.check(speedKmh(), S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null, settings);
  if (!S.demo && f.time - (S.loggedAt || 0) > 30000) { S.loggedAt = f.time; log.add('fix', { lat: f.lat, lon: f.lon, v: Math.round(f.speedKmh ?? 0), acc: Math.round(f.accuracy ?? 0) }); }
  weather.onFix(f);
  const alt = known(S.car.altitudeM);
  if (alt != null) {
    if (S.startAlt == null) S.startAlt = alt;
    const last = S.altTrail[S.altTrail.length - 1];
    if (!last || S.car.tripKm - last.km >= 0.03) {
      S.altTrail.push({ km: S.car.tripKm, alt });
      if (S.altTrail.length > 400) S.altTrail.shift();
    }
  }
  render();
}
// ---------- New features (features.js): 0-100 timer, take-a-break, spoken drive summary ----------
const PAGES = 4;
let sprints = store.get('sprints', []);
const extras = {
  sprint: makeSprint(), breaks: makeBreaks(), breakDue: false,
  onFix(f) {
    const v = f.speedKmh ?? 0;
    if (settings.sprintOn) {
      const r = this.sprint.feed(f.time, v);
      if (r) {
        const best = bestSprint(sprints), isBest = r.t100 != null ? (best.t100 == null || r.t100 < best.t100) : (best.t60 == null || r.t60 < best.t60);
        sprints = [{ ...r, demo: S.demo || undefined }, ...sprints].slice(0, 30); store.set('sprints', sprints);
        const txt = r.t100 != null ? `0 to 100 in ${r.t100.toFixed(1)} seconds` : `0 to 60 in ${r.t60.toFixed(1)} seconds`;
        show((isBest ? 'New best · ' : '') + txt.replace(' seconds', ' s').replace('0 to ', '0–'));
        voice.say((isBest ? 'New best. ' : '') + txt);
        log.add('sprint', r);
      }
    }
    const b = this.breaks.feed(f.time, v, +settings.breakMin || 120);
    this.breakDue = settings.breakOn && b.due;
    if (settings.breakOn && b.ask) { voice.say(`You have been driving for ${Math.floor(b.drivenMin / 60)} hours. Time for a break.`); log.add('break', { min: Math.round(b.drivenMin) }); }
  },
  /** When a drive is saved: say how it went. */
  onSaved(rec, pts, live) {
    if (!live) return;
    voice.say(driveSummary(rec, settings));
  },
};

// ---------- AI score for this drive: graded every 10 minutes while you drive, and once more when it ends ----------
const liveScore = {
  value: null, label: '', detail: null, next: 0, drive: null, final: false,
  every: () => Math.max(1, +settings.liveScoreMin || 10) * 60000,
  onFix(f) {
    if (!S.recording) { this.next = 0; return; }
    const id = tripRec.points[0]?.[0];
    if (this.drive !== id) { this.drive = id; this.value = null; this.label = ''; this.detail = null; this.final = false; this.next = 0; }
    const now = S.demo ? f.time : Date.now(); // the phone's clock decides when to score; demos run on their own clock
    if (!this.next) this.next = now + this.every();
    if (now >= this.next) { this.next = now + this.every(); this.grade(tripRec.points); }
  },
  grade(pts, final = false) {
    try {
      const g = pts.length >= 30 ? aiGrade(pts) : null;
      if (g && g.score != null) { this.value = Math.round(g.score); this.label = g.label || ''; this.detail = g; this.final = final; }
    } catch (e) { log.add('liveScore', { error: String(e) }); }
  },
  nextClock() { return this.next ? clock(new Date(this.next)) : null; },
};

// ---------- Hands-off while driving ----------
// Above 10 km/h (two GPS fixes in a row) every screen gives way to one big glance screen with nothing to tap.
// It returns to normal after 15 s below 3 km/h (traffic lights don't bring the buttons back).
// Timed by the phone's own clock, not GPS timestamps (iPhones can repeat or skew them), and also checked
// every second without a fix: parked iPhones often stop sending GPS updates, which used to leave the
// screen locked with nothing tappable and no swiping.
const driving = {
  slowSince: 0, fixAt: 0, fastFixes: 0,
  // Locks only on GPS speed (never the motion sensor, which a phone picked up in the hand can fool)
  // and only after two fixes in a row at 10 km/h or more, so a GPS jump while standing still doesn't lock.
  onFix(f) {
    this.fixAt = Date.now();
    const g = f.speedKmh ?? 0;
    this.fastFixes = g >= 10 ? this.fastFixes + 1 : 0;
    this.check(S.demo ? f.time : Date.now(), g);
  },
  tick() {
    if (!S.moving || S.demo) return;
    if (Date.now() - this.fixAt > 5000) { this.check(Date.now(), 0); if (!S.moving) render(); }
  },
  check(now, vOverride) {
    const v = vOverride ?? speedKmh();
    if (!S.moving && v >= 10 && this.fastFixes >= 2) {
      S.moving = true; S.menuOpen = false; this.slowSince = 0; log.add('lock', { on: true, v: Math.round(v) });
      closeSearch(); drawMenu();
    } else if (S.moving) {
      if (v >= 3) this.slowSince = 0;
      else if (!this.slowSince) this.slowSince = now;
      else if (now - this.slowSince > 15000) { S.moving = false; this.slowSince = 0; log.add('lock', { on: false }); }
    }
    document.body.classList.toggle('moving', !!S.moving);
  },
};
setInterval(() => driving.tick(), 1000);
function gMeter(big = true) {
  const a = motion.a, fs = big ? 'clamp(56px,20vh,92px)' : 'clamp(30px,9vh,40px)';
  const word = a > 0.3 ? 'Speeding up' : a < -0.3 ? 'Braking' : 'Steady';
  return `<div style="text-align:center"><div class="label">${word}</div><div class="big" style="font-size:${fs};color:${a < -3 ? 'var(--bad)' : 'var(--text)'}">${(a > -0.05 ? '+' : '−') + Math.abs(a).toFixed(1)}<span class="unit">m/s²</span></div>
    <div class="muted" style="font-size:${big ? 20 : 14}px">Peak speed-up ${motion.peakAccel.toFixed(1)} · peak brake ${motion.peakBrake.toFixed(1)}</div></div>`;
}
// Shown speed: the latest GPS speed, carried forward by the motion sensor between fixes.
const speedKmh = () => motion.liveKmh() ?? known(S.car?.speedKmh) ?? S.fix?.speedKmh ?? 0;
function here() {
  if (S.fix) return { lat: S.fix.lat, lon: S.fix.lon };
  return store.get('lastFix', null) || { lat: 12.9716, lon: 77.5946 };
}

// ---------- Voice ----------
const voice = {
  unlocked: false,
  unlock() {
    if (this.unlocked || !('speechSynthesis' in window)) return;
    this.unlocked = true;
    const u = new SpeechSynthesisUtterance(' ');
    u.volume = 0;
    speechSynthesis.speak(u);
  },
  say(text) { if (settings.voiceOn && text) this.speak(text); },
  speak(text) {
    if (!('speechSynthesis' in window)) return;
    speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(text);
    u.lang = settings.accent;
    const v = speechSynthesis.getVoices().find((x) => x.lang.replace('_', '-') === settings.accent);
    if (v) u.voice = v;
    speechSynthesis.speak(u);
  },
};

// ---------- Routing (OSRM, as on Android) and navigation ----------
const OSRM = ['https://routing.openstreetmap.de/routed-car/route/v1/driving/', 'https://router.project-osrm.org/route/v1/driving/'];
function buildRoute(r) {
  const b = new WebRouteBuilder();
  for (const leg of r.legs || []) for (const s of leg.steps || []) {
    const m = s.maneuver || {};
    const loc = m.location || [0, 0];
    b.addStep(m.type || '', m.modifier || '', s.name || s.ref || '', m.exit ?? -1, s.distance || 0, s.duration || 0, loc[1], loc[0]);
  }
  const g = b.build(r.geometry, r.distance || 0, r.duration || 0);
  const flat = g.line;
  const line = [];
  for (let i = 0; i + 1 < flat.length; i += 2) line.push({ lat: flat[i], lon: flat[i + 1] });
  // Where each turn sits along the route (0..1), for the journey ribbon's dots.
  const total = r.distance || 1, marks = [];
  let run = 0;
  for (const leg of r.legs || []) for (const st of leg.steps || []) { if (run > 0) marks.push(run / total); run += st.distance || 0; }
  return { guide: g, line, marks, totalM: r.distance || 0 };
}

// Built-in demo route (MG Road → Lalbagh) used only when the demo can't reach the router (offline tests).
function demoRoute() {
  const pts = [[12.9756, 77.606, 'depart', '', 'MG Road'], [12.9716, 77.6013, 'turn', 'left', 'Residency Road'], [12.9622, 77.5958, 'turn', 'right', 'Lalbagh Road'], [12.9555, 77.5886, 'turn', 'left', 'Lalbagh Main Gate Road'], [12.9507, 77.5848, 'arrive', '', '']];
  const enc = (v) => { v = v < 0 ? ~(v << 1) : v << 1; let o = ''; while (v >= 0x20) { o += String.fromCharCode((0x20 | (v & 0x1f)) + 63); v >>= 5; } return o + String.fromCharCode(v + 63); };
  let geo = '', pl = 0, pn = 0, total = 0;
  const line = [];
  for (let i = 0; i < pts.length - 1; i++) for (let k = 0; k < 10; k++) { const t = k / 10, a = pts[i], b = pts[i + 1]; line.push([a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t]); }
  line.push([pts[4][0], pts[4][1]]);
  for (const [la, lo] of line) { const a = Math.round(la * 1e6), o = Math.round(lo * 1e6); geo += enc(a - pl) + enc(o - pn); pl = a; pn = o; }
  const steps = pts.map((p, i) => { const d = i < pts.length - 1 ? dist({ lat: p[0], lon: p[1] }, { lat: pts[i + 1][0], lon: pts[i + 1][1] }) : 0; total += d; return { distance: d, duration: d / 8, name: p[4], maneuver: { type: p[2], modifier: p[3], location: [p[1], p[0]] } }; });
  return { geometry: geo, distance: total, duration: total / 8, legs: [{ steps }] };
}

// ---------- Speed limits and cameras (OpenStreetMap Overpass, as on Android) ----------
const roads = {
  book: new WebRoads(), center: null, busy: false, lastTry: 0, wait: 30000, preferred: 0, warned: false,
  servers: ['https://overpass-api.de/api/interpreter', 'https://lz4.overpass-api.de/api/interpreter', 'https://z.overpass-api.de/api/interpreter', 'https://overpass.kumi.systems/api/interpreter', 'https://overpass.private.coffee/api/interpreter'],
  onFix(f) {
    const far = !this.center || dist(this.center, f) > 600;
    if (far && !this.busy && Date.now() - this.lastTry > this.wait) this.fetch(f);
    const heading = (f.speedKmh ?? 0) > 5 && f.course != null ? f.course : NaN;
    S.road = this.book.lookup(f.lat, f.lon, heading);
    if (S.road.cameraAheadM >= 0) { if (!this.warned && settings.cameraAlerts) voice.say('Speed camera ahead'); this.warned = true; } else this.warned = false;
  },
  async fetch(at) {
    this.busy = true; this.lastTry = Date.now();
    const q = `[out:json][timeout:15];(way(around:900,${at.lat.toFixed(5)},${at.lon.toFixed(5)})[highway][highway!~"footway|path|cycleway|steps|pedestrian|track|bridleway|corridor"];node(around:1500,${at.lat.toFixed(5)},${at.lon.toFixed(5)})[highway=speed_camera];);out tags geom;`;
    const order = [this.preferred, ...this.servers.map((_, i) => i).filter((i) => i !== this.preferred)];
    for (const i of order) {
      try {
        const j = await getJSON(this.servers[i] + '?data=' + encodeURIComponent(q), 20000);
        const b = this.book;
        b.begin();
        for (const e of j.elements || []) {
          const t = e.tags || {};
          if (e.type === 'way' && e.geometry) {
            b.beginWay(e.id, t.maxspeed || '', t.highway || '', t.name || '');
            for (const p of e.geometry) b.point(p.lat, p.lon);
            b.endWay();
          } else if (e.type === 'node') b.camera(e.lat, e.lon, t.maxspeed || '');
        }
        b.commit();
        this.center = { lat: at.lat, lon: at.lon }; this.preferred = i; this.wait = 30000; this.busy = false;
        return;
      } catch {}
    }
    this.busy = false; this.wait = Math.min(this.wait * 2, 300000);
  },
};

// ---------- Weather (Open-Meteo) ----------
const weather = {
  last: null, busy: false,
  async onFix(f) {
    if (this.busy) return;
    if (this.last && Date.now() - this.last.at < 900000 && dist(this.last, f) < 5000) return;
    this.busy = true; this.last = { lat: f.lat, lon: f.lon, at: Date.now() };
    try {
      const j = await getJSON(`https://api.open-meteo.com/v1/forecast?latitude=${f.lat.toFixed(3)}&longitude=${f.lon.toFixed(3)}&current=temperature_2m,weather_code`);
      const code = j.current?.weather_code ?? 3;
      S.weather = { tempC: j.current?.temperature_2m, label: Kit.skyLabel(code), wet: Kit.skyWet(code) };
      render();
    } catch {} finally { this.busy = false; }
  },
};

// ---------- Trips (recorded like the Android app; scored by the shared engine) ----------
const db = {
  open() {
    return this.p || (this.p = new Promise((res, rej) => {
      const r = indexedDB.open('speedo-car', 1);
      r.onupgradeneeded = () => r.result.createObjectStore('tracks');
      r.onsuccess = () => res(r.result);
      r.onerror = () => rej(r.error);
    }));
  },
  async put(id, v) { const d = await this.open(); return new Promise((res) => { const t = d.transaction('tracks', 'readwrite'); t.objectStore('tracks').put(v, id); t.oncomplete = res; t.onerror = res; }); },
  async get(id) { const d = await this.open(); return new Promise((res) => { const r = d.transaction('tracks').objectStore('tracks').get(id); r.onsuccess = () => res(r.result || []); r.onerror = () => res([]); }); },
  async del(id) { const d = await this.open(); return new Promise((res) => { const t = d.transaction('tracks', 'readwrite'); t.objectStore('tracks').delete(id); t.oncomplete = res; t.onerror = res; }); },
};
const tripRec = {
  points: [], lastMoving: 0,
  onFix(f) {
    if (!settings.autoRecord && !S.recording) return;
    const v = f.speedKmh ?? 0;
    if (!S.recording) { if (v < 8) return; S.recording = true; this.points = []; car.resetTrip(); }
    if (v >= 3) this.lastMoving = f.time;
    const lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null;
    this.points.push([f.time, f.lat, f.lon, f.speedKmh, f.course, f.accuracy, f.altitude, lim]);
  },
  startNow() { if (S.recording) return; S.recording = true; this.points = []; this.lastMoving = Date.now(); car.resetTrip(); motion.reset(); },
  finish() {
    if (!S.recording) return;
    S.recording = false;
    const pts = this.points; this.points = [];
    liveScore.grade(pts, true);
    saveTrip(pts, undefined, { live: true });
  },
};
function toTrip(pts) {
  const t = new WebTrip();
  for (const p of pts) t.add(p[0], p[1], p[2], p[3] ?? NaN, p[4] ?? NaN, p[5] ?? NaN, p[6] ?? NaN, p[7] ?? NaN);
  return t;
}
async function saveTrip(pts, to, opts = {}) {
  if (pts.length < 30) return null;
  const s = toTrip(pts).summary(placeBook);
  if (s.sampleCount < 30 || s.distanceKm < 0.3) return null;
  const id = pts[0][0];
  let ai = null;
  try { ai = aiGrade(pts); } catch (e) { log.add('aiGrade', { error: String(e) }); }
  if (ai && ai.score != null) s.ai = { components: ai.components, maxima: ai.maxima, hardAccel: ai.hardAccel, corners: ai.corners, overspeed: ai.overspeed, speedAssessed: ai.speedAssessed, label: ai.label, control: ai.control };
  if (ai && ai.score != null) Object.assign(s, { score: Math.round(ai.score), scoreLabel: ai.label, control: ai.control != null ? Math.round(ai.control) : s.control, hardBrakes: ai.hardBrakes });
  const rec = { id, start: id, end: pts[pts.length - 1][0], distanceKm: s.distanceKm, totalMin: s.totalMin, movingMin: s.movingMin, trafficMin: s.trafficMin, avgKmh: s.avgKmh, topKmh: s.topKmh, score: s.score, scoreLabel: s.scoreLabel, control: s.control, hardBrakes: s.hardBrakes, headline: s.headline, from: s.startName, to: s.endName || to || '', driver: opts.driver || settings.driver || 'Me', ai: s.ai || null };
  await db.put(id, pts);
  log.add('trip', { km: +s.distanceKm.toFixed(1), score: s.score, imported: !!opts.imported });
  trips = [rec, ...trips.filter((t) => t.id !== id)].sort((a, b) => b.start - a.start);
  store.set('trips', trips);
  extras.onSaved(rec, pts, !!opts.live);
  if (!opts.quiet) render();
  return rec;
}
const tripTitle = (t) => (t.from && t.to ? `${t.from} → ${t.to}` : t.to ? `To ${t.to}` : t.from ? `From ${t.from}` : 'Drive');

// ---------- Demo drive (same route and profile as the Android and iOS apps) ----------
const demo = {
  timer: null, along: 0, v: 0, ticks: 0, sim: 0,
  origin: { lat: 12.9756, lon: 77.606 },
  end: { name: 'Lalbagh Botanical Garden', sub: 'Bengaluru', lat: 12.9507, lon: 77.5848 },
  start(fast = 4) {
    if (this.timer) return;
    this.practice('city', fast); // no routes in Speedo any more: the demo is a plain drive
  },
  /** Practice run: speed only along a fixed street loop, no route. city | highway | stopgo */
  practice(kind, fast = 4) {
    if (this.timer) this.stop();
    S.demo = true; this.profile = kind; this.sim = Date.now(); this.along = 0; this.v = 0; this.ticks = 0;
    this.path = buildRoute(demoRoute()).line;
    this.inject(this.path[0].lat, this.path[0].lon, 0, 200);
    this.timer = setInterval(() => this.step(), 1000 / fast);
    render();
  },
  practiceTarget() {
    const t = this.ticks;
    if (t > 222) return 0; // the run ends parked, so the speedometer doesn't stay stuck at the last speed
    if (this.profile === 'launch') return t < 4 ? 0 : t < 45 ? 115 : 0; // 0-100 timer demo
    if (this.profile === 'highway') return t < 15 ? 60 : 92 + 14 * Math.sin(t / 14);
    if (this.profile === 'stopgo') return (t % 40) < 12 ? 0 : 16 + 6 * Math.sin(t / 3);
    return (t % 70) > 58 ? 0 : 38 + 12 * Math.sin(t / 8); // city
  },
  stop() { clearInterval(this.timer); this.timer = null; this.profile = null; tripRec.finish(); S.demo = false; render(); },
  inject(lat, lon, kmh, bearing, alt = 905) { onFix({ lat, lon, speedKmh: kmh, course: bearing, altitude: alt, accuracy: 5, time: this.sim }); },
  step() {
    this.ticks++; this.sim += 1000;
    if (this.profile) {
      const target = this.practiceTarget();
      this.v = Math.max(0, target > this.v ? Math.min(target, this.v + 7.2) : Math.max(target, this.v - 10.8));
      this.along += this.v / 3.6;
      let [lat, lon, b, done] = this.pointAlong(this.path, this.along);
      if (done) { this.path = this.path.slice().reverse(); this.along = 0; }
      this.inject(lat, lon, this.v, b, 905 + 10 * Math.sin(this.along / 300));
      if (this.ticks > 240) { clearInterval(this.timer); this.timer = null; setTimeout(() => this.stop(), 1500); }
      return;
    }
  },
  pointAlong(path, d) {
    let left = d;
    for (let i = 0; i < path.length - 1; i++) {
      const a = path[i], b = path[i + 1], seg = dist(a, b);
      if (left <= seg && seg > 0) { const t = left / seg; return [a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t, this.bearing(a, b), false]; }
      left -= seg;
    }
    const n = path.length;
    return [path[n - 1].lat, path[n - 1].lon, this.bearing(path[n - 2], path[n - 1]), true];
  },
  bearing(a, b) { const y = (b.lon - a.lon) * Math.cos(a.lat * Math.PI / 180); return (Math.atan2(y, b.lat - a.lat) * 180 / Math.PI + 360) % 360; },
  async seedTrips() {
    const home = { name: 'Home', sub: 'Hebbal', lat: 13.09, lon: 77.601 };
    const work = { name: 'Work', sub: 'Whitefield', lat: 12.984, lon: 77.738 };
    places.home = home; places.work = work;
    if (!places.favourites.some((f) => f.name === 'Cubbon Park')) places.favourites.push({ name: 'Cubbon Park', sub: 'Kasturba Road', lat: 12.9763, lon: 77.5929 });
    syncPlaces();
    const day = 86400000, hour = 3600000, now = Date.now();
    const commute = (start, from, to, brakeAt, slow, n = 4200) => {
      const out = []; let v = 0;
      for (let i = 0; i < n; i++) {
        const f = i / (n - 1), wobble = Math.sin(f * 9 * Math.PI) * 0.004;
        const target = Math.sin(i / 300) < slow ? 8 : 55 + 20 * Math.sin(i / 90);
        v += (target - v) * 0.05;
        if (brakeAt != null && i >= brakeAt && i < brakeAt + 4) v = 64 - (i - brakeAt) * 12.5;
        out.push([start + i * 1000, from.lat + (to.lat - from.lat) * f + wobble, from.lon + (to.lon - from.lon) * f, Math.max(0, v), null, 6, 900 + 40 * Math.sin(f * Math.PI), null]);
      }
      return out;
    };
    const gym = { lat: 12.972, lon: 77.711 };
    await saveTrip(commute(now - 3 * day, home, work, null, 0.2), 'Work');
    await saveTrip(commute(now - 2 * day, work, home, 2000, 0), 'Home');
    await saveTrip(commute(now - day, home, work, null, -0.2), 'Work');
    await saveTrip(commute(now - 3 * day + 10 * hour, work, gym, null, -0.5, 900), null);
    await saveTrip(commute(now - day + 10 * hour, work, gym, null, -0.5, 900), null);
  },
};

// ---------- Place search (Photon, near the car first, as on Android) ----------
async function searchPlaces(text) {
  const c = here();
  const base = `https://photon.komoot.io/api/?limit=10&q=${encodeURIComponent(text)}&lat=${c.lat.toFixed(4)}&lon=${c.lon.toFixed(4)}`;
  const box = `&bbox=${(c.lon - 0.3).toFixed(4)},${(c.lat - 0.3).toFixed(4)},${(c.lon + 0.3).toFixed(4)},${(c.lat + 0.3).toFixed(4)}`;
  const parse = (j) => (j?.features || []).map((f) => {
    const p = f.properties || {}, g = f.geometry?.coordinates || [0, 0];
    const name = p.name || p.street || '';
    return name ? { name, sub: ['street', 'district', 'city', 'state'].map((k) => p[k]).filter((x) => x && x !== name).join(', '), lat: g[1], lon: g[0] } : null;
  }).filter(Boolean);
  const [near, wide] = await Promise.all([getJSON(base + box, 10000).catch(() => null), getJSON(base, 10000).catch(() => null)]);
  const all = [];
  for (const p of [...parse(near), ...parse(wide)]) if (!all.some((q) => same(q, p) || (q.name === p.name && dist(q, p) < 300))) all.push(p);
  if (all.some((p) => dist(c, p) < 150000)) all.splice(0, all.length, ...all.filter((p) => dist(c, p) < 150000));
  all.sort((a, b) => dist(c, a) - dist(c, b));
  return all.slice(0, 14);
}

// ---------- Rendering ----------
let renderQueued = false;
function render() {
  if (renderQueued) return;
  renderQueued = true;
  requestAnimationFrame(() => { renderQueued = false; draw(); });
}
// Update a page to new HTML by changing only what differs, keeping the same elements on screen.
const tpl = document.createElement('div');
function morph(a, b) {
  if (a.nodeType !== b.nodeType || a.nodeName !== b.nodeName) { a.replaceWith(b); return; }
  if (a.nodeType === 3) { if (a.data !== b.data) a.data = b.data; return; }
  if (a.nodeType !== 1) return;
  for (const at of [...a.attributes]) if (!b.hasAttribute(at.name)) a.removeAttribute(at.name);
  for (const at of [...b.attributes]) if (a.getAttribute(at.name) !== at.value) a.setAttribute(at.name, at.value);
  syncKids(a, b);
}
function syncKids(a, b) {
  const ak = [...a.childNodes], bk = [...b.childNodes];
  for (let i = 0; i < bk.length; i++) { if (ak[i]) morph(ak[i], bk[i]); else a.appendChild(bk[i]); }
  for (let i = bk.length; i < ak.length; i++) ak[i].remove();
}
function patch(el, html) { tpl.innerHTML = html; syncKids(el, tpl); }
function draw() {
  applyLook();
  $('#dot').style.background = S.demo ? 'var(--warn)' : S.fix ? 'var(--good)' : 'var(--muted)';
  document.body.classList.toggle('hud', !!settings.hud && !!S.moving);
  // Two pages side by side in a track; only their insides are redrawn, so a swipe in progress
  // (and the slide animation) isn't interrupted by the once-a-second refresh.
  if (!$('#pager')) $('#screen').innerHTML = `<div id="pager"><div id="track">${[...Array(PAGES)].map((_, i) => `<section class="pg" id="pg${i}"></section>`).join('')}</div></div>`;
  if (S.moving && S.page) S.page = 0; // driving: always the dashboard
  // Patched in place (not replaced) so the block under a finger stays the same element and taps land.
  patch($('#pg0'), dashView());
  patch($('#pg1'), S.moving ? '' : `<div class="dash">${topBar()}${todayView()}${pageDots()}</div>`);
  patch($('#pg2'), S.moving ? '' : `<div class="dash">${topBar()}${weekView()}${pageDots()}</div>`);
  patch($('#pg3'), S.moving ? '' : `<div class="dash">${topBar()}${carView()}${pageDots()}</div>`);
  if (!pager.dragging) pager.place(true);
}

// ---------- Page 1: the dashboard (the old Speedo layout, without the map) ----------
// Speed gauge with the limit sign, trip, altitude, tilt, speeding up, braking and the live AI score,
// plus one Start / Stop button. While moving, nothing reacts to taps.
const limitSign = (kmh) => `<div class="limit">${kmh}</div>`;
const hms = (s) => { s = Math.max(0, Math.round(s)); return `${pad(Math.floor(s / 3600))}:${pad(Math.floor(s / 60) % 60)}:${pad(s % 60)}`; };
function tripTile() {
  const c = S.car, t0 = tripRec.points[0]?.[0];
  const secs = S.recording && t0 ? ((S.fix?.time ?? Date.now()) - t0) / 1000 : (c?.movingSeconds ?? 0);
  return `<div class="tile"><div class="label">Trip</div><div class="big">${(c?.tripKm ?? 0).toFixed(2)}<span class="unit">km</span></div>
    <div class="sub">${hms(secs)} · avg ${(c?.averageKmh ?? 0).toFixed(0)} km/h</div></div>`;
}
function altTile() {
  const alt = known(S.car?.altitudeM) ?? S.fix?.altitude ?? null, gr = known(S.car?.gradePct);
  return `<div class="tile"><div class="label">Altitude</div><div class="big">${alt != null ? Math.round(alt) : '–'}<span class="unit">m</span></div>
    <div class="sub">${gr != null ? `${gr >= 0.5 ? '▲ ' : gr <= -0.5 ? '▼ ' : ''}${Math.abs(gr).toFixed(1)}% grade` : S.weather ? `${Math.round(S.weather.tempC)}° ${esc(S.weather.label)}` : '–'}</div></div>`;
}
function tiltTile() {
  const t = tilt.read();
  const note = ({ denied: 'tap to allow', none: 'no sensor', cal: 'hold still', wait: 'starting', off: 'tap to start' })[t.state];
  return `<div class="tile tiltT" role="button" data-act="tiltTap"><div class="label">Tilt${t.ok ? '' : ` · <span class="tnote2">${note || 'tap to start'}</span>`}</div><div data-tilt="strip">${tiltCars(t, 'strip')}</div></div>`;
}
function recButton() {
  if (S.recording) return S.moving
    ? '<div class="recbtn on locked"><i></i>Recording · tap Stop once parked</div>'
    : '<button class="recbtn on" data-act="recToggle"><i></i>Stop &amp; save</button>';
  return `<button class="recbtn" data-act="recToggle">Start</button>`;
}
function gauge() {
  const v = Math.round(gaugeAnim.shown), lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null, max = 240, L = 424.1, C = 565.5;
  const val = (Math.min(max, gaugeAnim.shown) / max) * L, rz = lim ? (Math.min(max, lim) / max) * L : null;
  return `<div class="tile gcard${S.over ? ' over' : ''}">
    <svg class="gs" viewBox="0 5 240 210" aria-hidden="true"><g transform="rotate(135 120 110)" fill="none" stroke-width="13">
      <circle class="g-trk" cx="120" cy="110" r="90" stroke-linecap="round" stroke-dasharray="${L} ${C}"/>
      ${rz != null ? `<circle class="g-rz" cx="120" cy="110" r="90" stroke-dasharray="0 ${rz.toFixed(1)} ${(L - rz).toFixed(1)} ${C}"/>` : ''}
      <circle class="g-val" cx="120" cy="110" r="90" stroke-linecap="round" stroke-dasharray="${Math.max(0.1, val).toFixed(1)} ${C}"/></g>
      <text class="g-v" x="120" y="128" text-anchor="middle">${v}</text><text class="g-u" x="120" y="150" text-anchor="middle">km/h</text>
      <text class="g-n" x="48" y="186" text-anchor="middle">0</text><text class="g-n" x="192" y="186" text-anchor="middle">${max}</text></svg>
    <div class="g-sign${lim ? '' : ' dim'}">${limitSign(lim ?? '––')}</div>
    ${S.over ? '<div class="g-warn">Slow down</div>' : S.road?.cameraAheadM >= 0 ? `<div class="g-warn">Camera ${Math.round(S.road.cameraAheadM)} m</div>` : extras.breakDue ? '<div class="g-warn brk">☕ Time for a break</div>' : ''}</div>`;
}
// Smooth speedometer: the needle and number glide to the latest speed 60 times a second
// instead of jumping once per GPS fix. Only the gauge's own elements are touched here.
const gaugeAnim = {
  shown: 0, last: 0,
  frame(t) {
    const target = speedKmh(), dt = this.last ? Math.min(0.1, (t - this.last) / 1000) : 0.016; this.last = t;
    this.shown += (target - this.shown) * (1 - Math.exp(-dt / 0.18));
    if (Math.abs(target - this.shown) < 0.05) this.shown = target;
    const g = document.querySelector('#pg0 .gcard');
    if (g) {
      const L = 424.1, C = 565.5, v = g.querySelector('.g-v'), a = g.querySelector('.g-val'), n = String(Math.round(this.shown));
      if (v && v.textContent !== n) v.textContent = n;
      if (a) a.setAttribute('stroke-dasharray', `${Math.max(0.1, Math.min(240, this.shown) / 240 * L).toFixed(1)} ${C}`);
    }
    requestAnimationFrame((x) => this.frame(x));
  },
};
requestAnimationFrame((x) => gaugeAnim.frame(x));
// One bar for speeding up and braking: green grows right from the middle, red grows left.
function gTile() {
  const a = motion.a, w = Math.min(50, Math.abs(a) / 4 * 50);
  const word = a > 0.3 ? 'Speeding up' : a < -0.3 ? 'Braking' : 'Steady';
  return `<div class="tile gx2${a <= -3 ? ' hot' : ''}"><div class="gx-top"><span class="label">Accel · Brake</span><span class="gx-word">${word}</span></div>
    <div class="gx-row"><span class="gx-pk">brake<b>${motion.peakBrake.toFixed(1)}</b></span>
      <div class="gbar2"><i class="gb-mid"></i><i class="${a >= 0 ? 'gb-acc' : 'gb-brk'}" style="left:${a >= 0 ? 50 : 50 - w}%;width:${w.toFixed(1)}%"></i></div>
      <span class="gx-pk r">accel<b>${motion.peakAccel.toFixed(1)}</b></span></div>
    <div class="big gx-v ${a <= -3 ? 'bad' : ''}">${a > -0.05 ? '+' : '−'}${Math.abs(a).toFixed(1)}<span class="unit">m/s²</span></div></div>`;
}
function scoreTile() {
  const live = S.recording, last = trips[0];
  const v = live ? liveScore.value : liveScore.final ? liveScore.value : last?.score >= 0 ? Math.round(last.score) : null;
  const label = live ? 'This drive' : 'Last drive';
  const col = v == null ? '' : v >= 85 ? 'good' : v >= 65 ? '' : 'bad';
  const nxt = liveScore.nextClock();
  const sub = live ? (v == null ? (nxt ? `first at ${nxt}` : 'starting') : `${esc(liveScore.label)}${nxt ? ` · next ${nxt}` : ''}`) : v == null ? 'none yet' : 'details →';
  return `<div class="tile sc"${!S.moving && v != null ? ' role="button" data-act="page" data-p="1"' : ''}><div class="label">AI score</div><div class="big ${col}">${v ?? '–'}</div><div class="sub ellip">${label.toLowerCase()} · ${sub}</div></div>`;
}
function dashView() {
  return `<div class="dash">${topBar()}<div class="dgrid2">
    <div class="d-g">${gauge()}</div>
    <div class="d-rec">${recButton()}</div>
    <div class="d-trip">${tripTile()}</div><div class="d-alt">${altTile()}</div>
    <div class="d-tilt">${tiltTile()}</div><div class="d-sc">${scoreTile()}</div>
    <div class="d-gx">${gTile()}</div></div>
    <div class="dmsg">${S.locationDenied ? 'Location is off for Safari: Settings → Privacy → Location Services → Safari Websites → While Using.' : !S.fix ? 'Waiting for GPS…' : S.recording ? 'Recording. Saves by itself after 3 min stopped.' : 'Press Start, or just drive: it records by itself.'}</div>
    ${S.moving ? '' : pageDots()}</div>`;
}
// Page 2: how the score was made (this drive, or the last one), then today's drives.
function scoreDetail() {
  const live = S.recording && liveScore.detail, last = trips[0];
  const d = live ? liveScore.detail : liveScore.final && liveScore.detail ? liveScore.detail : last?.ai ? { ...last.ai, score: last.score, hardBrakes: last.hardBrakes } : null;
  const title = live ? 'This drive so far' : 'Last drive';
  if (!d || d.score == null) return `<div class="tile sd"><div class="label">AI score · ${title}</div><div class="sd-empty">${S.recording ? `The first grade comes ${liveScore.nextClock() ? `at ${liveScore.nextClock()}` : 'after 10 minutes of driving'}.` : 'Drive for a few minutes and the AI grades how you drove: speed, braking, speeding up, cornering and smoothness.'}</div></div>`;
  const names = { speedDiscipline: 'Speed', braking: 'Braking', acceleration: 'Speeding up', cornering: 'Cornering', consistency: 'Smoothness' };
  const bars = Object.entries(names).map(([k, n]) => {
    const got = d.components?.[k], max = d.maxima?.[k];
    if (got == null || !max) return `<div class="sd-row"><span>${n}</span><div class="sd-bar"><i style="width:0"></i></div><b class="muted">n/a</b></div>`;
    const p = Math.max(0, Math.min(1, got / max));
    return `<div class="sd-row"><span>${n}</span><div class="sd-bar"><i style="width:${(p * 100).toFixed(0)}%;background:${p >= .85 ? 'var(--good)' : p >= .6 ? 'var(--warn)' : 'var(--bad)'}"></i></div><b>${Math.round(got)}/${max}</b></div>`;
  }).join('');
  const col = d.score >= 85 ? 'good' : d.score >= 65 ? '' : 'bad';
  return `<div class="tile sd"><div class="sd-head"><div><div class="label">AI score · ${title}</div><div class="big ${col}">${Math.round(d.score)}<span class="unit">${esc(d.label || '')}</span></div></div>
    <div class="sd-ev"><span>${d.hardBrakes ?? 0} hard brakes</span><span>${d.hardAccel ?? 0} hard starts</span><span>${d.corners ?? 0} sharp turns</span>${d.control != null ? `<span>control ${Math.round(d.control)}</span>` : ''}</div></div>
    <div class="sd-bars">${bars}</div>${d.speedAssessed === false ? '<div class="sub">No speed limits on this road, so Speed isn\'t graded.</div>' : ''}</div>`;
}
function todayView() {
  const from = new Date(new Date(S.now).setHours(0, 0, 0, 0)).getTime();
  const list = trips.filter((t) => t.start >= from);
  const kmT = list.reduce((a, t) => a + t.distanceKm, 0), minT = list.reduce((a, t) => a + t.totalMin, 0);
  const ok = list.filter((t) => t.score >= 0), dk = ok.reduce((a, t) => a + t.distanceKm, 0);
  const score = dk ? Math.round(ok.reduce((a, t) => a + t.score * t.distanceKm, 0) / dk) : null;
  const MAXD = 3, more = Math.max(0, list.length - MAXD);
  const rows = list.length ? list.slice(0, MAXD).map((t) => `<div class="drv"><span class="drv-t">${clock(new Date(t.start))}</span><div class="drv-m"><div class="ellip drv-ft">${esc(t.from || 'Start')} <span class="muted">→</span> ${esc(t.to || 'End')}</div>
      <div class="muted ellip">${km(t.distanceKm)} km · ${Math.round(t.totalMin)} min · ${rupees(fuelCost(t, settings).rupees)}${t.hardBrakes ? ` · ${t.hardBrakes} hard brake${t.hardBrakes === 1 ? '' : 's'}` : ''}</div></div>
      <span class="drv-s">${t.score >= 0 ? Math.round(t.score) : '–'}</span></div>`).join('') + (more ? `<div class="muted drv-more">+ ${more} earlier drive${more === 1 ? '' : 's'} today</div>` : '')
    : '<div class="muted drv-more">No drives saved today yet.</div>';
  return `<div class="today2"><div class="t-sd">${scoreDetail()}</div>
    <div class="t-day"><div class="label">Today · ${dayText(S.now)} · ${list.length} drive${list.length === 1 ? '' : 's'}</div>
      <div class="t-sum"><span><b>${score ?? '–'}</b> score</span><span><b>${km(kmT)}</b> km</span><span><b>${Math.round(minT)}</b> min</span><span><b>${list.length ? rupees(fuelCost(list, settings).rupees) : '–'}</b> fuel</span></div>
      <div class="drvs">${rows}</div>
      <button class="secondary" style="margin-top:10px;padding:8px 12px" data-act="driveReport">Send drive report</button></div></div>`;
}
// ---------- Page 3: this week and records (recaps in Odo / Aximote style) ----------
const fmtS = (v) => (v == null ? '–' : v.toFixed(1));
function weekView() {
  const w = weekStats(trips, S.now.getTime(), settings), r = records(trips, sprints.filter((x) => !x.demo || S.demo));
  const max = Math.max(1, ...w.days.map((d) => d.km)), L = ['M', 'T', 'W', 'T', 'F', 'S', 'S'], todayI = (new Date(S.now).getDay() + 6) % 7;
  const barsSvg = `<svg class="wk-bars" viewBox="0 0 140 64" preserveAspectRatio="none" aria-hidden="true">${w.days.map((d, i) => {
    const h = d.km ? Math.max(3, d.km / max * 52) : 1.5;
    return `<rect x="${i * 20 + 3}" y="${56 - h}" width="14" height="${h}" rx="2" fill="${d.future ? 'var(--panel2)' : i === todayI ? 'var(--accent)' : 'var(--muted)'}"${!d.future && i !== todayI ? ' opacity=".55"' : ''}/>`;
  }).join('')}</svg>`;
  const labels = `<div class="wk-lbl">${w.days.map((d, i) => `<span class="${i === todayI ? 'on' : ''}">${L[i]}<i>${d.km ? km(d.km) : ''}</i></span>`).join('')}</div>`;
  const recRow = (lbl, val, sub) => `<div class="rc"><div class="label">${lbl}</div><b class="rc-v">${val}</b><div class="sub ellip">${sub}</div></div>`;
  const d0 = new Date(w.from);
  const last = sprints.find((x) => !x.demo || S.demo);
  return `<div class="today2 wk2">
    <div class="wk-l"><div class="label">This week · from Mon ${d0.getDate()} ${MONTHS[d0.getMonth()]}</div>
      <div class="t-sum"><span><b>${km(w.km)}</b> km</span><span><b>${w.drives ? rupees(w.cost.rupees) : '–'}</b> fuel</span><span><b>${w.drives}</b> drive${w.drives === 1 ? '' : 's'}</span><span><b>${w.score ?? '–'}</b> score</span></div>
      <div class="tile wk"><div class="wk-chart">${barsSvg}${labels}</div></div></div>
    <div class="wk-r">
      <div class="tile recs"><div class="label">Your records</div><div class="rc-grid">
        ${recRow('Top speed', r.top ? `${Math.round(r.top.topKmh)}<span class="unit">km/h</span>` : '–', r.top ? dayText(new Date(r.top.start)) : 'no drives yet')}
        ${recRow('Longest drive', r.long ? `${km(r.long.distanceKm)}<span class="unit">km</span>` : '–', r.long ? dayText(new Date(r.long.start)) : '–')}
        ${recRow('Best score', r.score ? Math.round(r.score.score) : '–', r.score ? dayText(new Date(r.score.start)) : 'drives over 2 km')}
        ${recRow('Best 0–100', r.sprint.t100 != null ? `${fmtS(r.sprint.t100)}<span class="unit">s</span>` : r.sprint.t60 != null ? `${fmtS(r.sprint.t60)}<span class="unit">s 0–60</span>` : '–', r.sprint.t100 != null && r.sprint.t60 != null ? `0–60 in ${fmtS(r.sprint.t60)} s` : 'timed by itself')}
      </div></div>
      <div class="tile spr"><div class="label">0–100 km/h timer${S.demo ? ' · <span class="demo">DEMO</span>' : ''}</div>
        <div class="sub">${last ? `Last run: 0–60 in ${fmtS(last.t60)} s${last.t100 != null ? ` · 0–100 in ${fmtS(last.t100)} s` : ''}` : 'Stop fully, then pull away hard where it is safe and legal. Speedo times it from GPS by itself.'}</div></div>
    </div></div>`;
}

// ---------- Page 4: the car (running costs, share my location) ----------
function carView() {
  const step = (key, label, val, unit, d) => `<div class="stp"><div class="stp-t"><div class="label">${label}</div><b>${val}<span class="unit">${unit}</span></b></div>
    <button class="stp-b" data-act="step" data-key="${key}" data-v="${-d}" aria-label="Less">−</button><button class="stp-b" data-act="step" data-key="${key}" data-v="${d}" aria-label="More">+</button></div>`;
  const w = weekStats(trips, S.now.getTime(), settings), c = w.cost;
  const f = S.fix;
  return `<div class="today2 car2">
    <div class="tile cf"><div class="label">Fuel · this week ${w.drives ? rupees(c.rupees) : '₹0'}</div>
      ${step('fuelPrice', 'Petrol', '₹' + (+settings.fuelPrice).toFixed(1), '/litre', 0.5)}${step('kmpl', 'Mileage', (+settings.kmpl).toFixed(1), 'km/l', 0.5)}</div>
    <div class="tile cw"><div class="label">This week's running</div>
      <div class="cw-st"><span><b>${c.litres.toFixed(1)}</b> litres</span><span><b>${c.co2Kg.toFixed(0)}</b> kg CO₂</span><span><b>${Math.round(c.idleMin)}</b> min idling · ${rupees(c.idleRupees)}</span></div>
      <div class="cw-row"><span class="sub ellip">${f ? `${f.lat.toFixed(4)}, ${f.lon.toFixed(4)}` : 'Waiting for GPS…'}</span><button class="mini acc" data-act="shareLoc">Share my location</button></div></div>
  </div>`;
}
function driveView() { return dashView(); }
function topBar() {
  const t = tilt.read();
  const li = (on, warn, txt) => `<span class="li${on ? ' ok' : warn ? ' warn' : ''}"><i></i>${txt}</span>`;
  return `<div class="topbar"><b class="brand">SPEEDO</b><div class="lights">${li(!!S.fix && !S.demo, S.demo, 'GPS')}${li(t.ok, t.state === 'cal', 'TILT')}${li(S.recording, false, 'REC')}</div>
    <span class="tb-r">${S.demo ? '<span class="demo">DEMO DATA</span>' : S.fix ? `±${Math.round(S.fix.accuracy ?? 0)} m` : 'GPS off'}</span></div>`;
}
const PAGE_NAMES = ['Main page', "Today's drives", 'This week', 'Car'];
const pageDots = () => `<div class="dots">${PAGE_NAMES.map((n, i) => `<button class="${S.page === i ? 'on' : ''}" data-act="page" data-p="${i}" aria-label="${n}"></button>`).join('')}</div>`;
// ---------- Swiping between the two pages: the page follows the finger, then glides into place ----------
const pager = {
  dragging: false, x0: 0, y0: 0, t0: 0, dx: 0, decided: false, shown: -1,
  place(animate) {
    const t = $('#track'); if (!t) return;
    if (this.shown === S.page && !animate) return;
    t.style.transition = animate && this.shown !== -1 ? 'transform .38s cubic-bezier(.22,.9,.3,1)' : 'none';
    t.style.transform = `translate3d(${-S.page * 100 / PAGES}%,0,0)`;
    this.shown = S.page;
  },
  down(e) {
    if (S.moving || !e.isPrimary) return;
    this.x0 = e.clientX; this.y0 = e.clientY; this.t0 = performance.now(); this.dx = 0; this.decided = false; this.active = true;
  },
  move(e) {
    if (!this.active) return;
    const dx = e.clientX - this.x0, dy = e.clientY - this.y0;
    if (!this.decided) {
      if (Math.abs(dx) < 8 && Math.abs(dy) < 8) return;
      this.decided = true; this.dragging = Math.abs(dx) > Math.abs(dy);
      if (!this.dragging) { this.active = false; return; }
    }
    const w = $('#pager').clientWidth || 1;
    let d = dx;
    if ((S.page === 0 && d > 0) || (S.page === PAGES - 1 && d < 0)) d /= 3; // gentle stretch at the ends
    this.dx = dx;
    const t = $('#track'); t.style.transition = 'none';
    t.style.transform = `translate3d(${(-S.page * w + d) / (PAGES * w) * 100}%,0,0)`;
  },
  up() {
    if (!this.active) return;
    this.active = false;
    if (!this.dragging) return;
    this.dragging = false; this.suppressClick = true; setTimeout(() => { this.suppressClick = false; }, 50);
    const w = $('#pager').clientWidth || 1, v = this.dx / Math.max(1, performance.now() - this.t0);
    if ((this.dx < -w * 0.22 || v < -0.4) && S.page < PAGES - 1) S.page++;
    else if ((this.dx > w * 0.22 || v > 0.4) && S.page > 0) S.page--;
    this.shown = -2; this.place(true); render();
  },
};
$('#screen').addEventListener('pointerdown', (e) => pager.down(e));
window.addEventListener('pointermove', (e) => pager.move(e), { passive: true });
window.addEventListener('pointerup', () => pager.up());
window.addEventListener('pointercancel', () => pager.up());
function homeView() { return dashView(); }
const tile = (l, v, u) => `<div class="tile"><div class="label">${l}</div><div class="big">${v}${u ? `<span class="unit">${u}</span>` : ''}</div></div>`;
function shortcut(ic, label, place, purpose, key) {
  return `<button class="short" data-act="${place ? 'goSaved' : 'searchFor'}" data-key="${key || ic}" data-purpose="${purpose}">${icon(ic, 20)}<span class="ellip">${place ? esc(label) : 'Set ' + esc(label)}</span></button>`;
}

function lineChart(pts, color, xUnit, yUnit) {
  const W = 600, H = 160, L = 34, B = 18;
  const xs = pts.map((p) => p[0]), ys = pts.map((p) => p[1]);
  const x0 = Math.min(...xs), x1 = Math.max(...xs) || 1;
  let y0 = Math.min(...ys), y1 = Math.max(...ys);
  if (y1 - y0 < 20) { const m = (y0 + y1) / 2; y0 = m - 10; y1 = m + 10; }
  y0 = Math.floor(y0); y1 = Math.ceil(y1);
  const X = (x) => L + ((x - x0) / (x1 - x0 || 1)) * (W - L - 6);
  const Y = (y) => 6 + (1 - (y - y0) / (y1 - y0)) * (H - B - 6);
  const d = pts.map((p, i) => `${i ? 'L' : 'M'}${X(p[0]).toFixed(1)},${Y(p[1]).toFixed(1)}`).join('');
  const area = `${d}L${X(x1).toFixed(1)},${H - B}L${X(x0).toFixed(1)},${H - B}Z`;
  const lbl = (v) => (Math.abs(v) >= 100 ? Math.round(v) : Math.round(v * 10) / 10);
  return `<svg class="chart" viewBox="0 0 ${W} ${H}" preserveAspectRatio="none">
    <line x1="${L}" x2="${W}" y1="${Y(y1)}" y2="${Y(y1)}" stroke="var(--line)"/><line x1="${L}" x2="${W}" y1="${Y((y0 + y1) / 2)}" y2="${Y((y0 + y1) / 2)}" stroke="var(--line)"/><line x1="${L}" x2="${W}" y1="${Y(y0)}" y2="${Y(y0)}" stroke="var(--line)"/>
    <path d="${area}" fill="${color}" opacity="0.18"/><path d="${d}" fill="none" stroke="${color}" stroke-width="4" stroke-linecap="round" stroke-linejoin="round" vector-effect="non-scaling-stroke"/>
    <text x="0" y="${Y(y1) + 5}" fill="var(--muted)" font-size="13">${lbl(y1)}</text><text x="0" y="${Y(y0) + 5}" fill="var(--muted)" font-size="13">${lbl(y0)}</text>
    <text x="${L}" y="${H - 2}" fill="var(--muted)" font-size="13">${lbl(x0)} ${xUnit}</text><text x="${W - 4}" y="${H - 2}" fill="var(--muted)" font-size="13" text-anchor="end">${lbl(x1)} ${xUnit}</text>
  </svg>`;
}

const RANGES = [['Today', 1], ['Week', 7], ['Month', 31], ['Year', 366], ['All', Infinity]];
function shownTrips() {
  const now = Date.now(), r = RANGES[S.tripRange] || RANGES[1];
  const from = r[1] === 1 ? new Date(new Date().setHours(0, 0, 0, 0)).getTime() : now - r[1] * 86400000;
  return trips.filter((t) => t.start >= from && (!S.driverFilter || (t.driver || 'Me') === S.driverFilter));
}
function tripsView() {
  const list = shownTrips();
  const cur = list.find((t) => t.id === S.selectedTrip) || list[0];
  const total = list.reduce((a, t) => a + t.distanceKm, 0), tm = list.reduce((a, t) => a + t.totalMin, 0);
  const drivers = [...new Set(trips.map((t) => t.driver || 'Me'))];
  const rows = list.map((t) => `<button class="item${cur && t.id === cur.id ? ' sel' : ''}" data-act="pickTrip" data-id="${t.id}">
    <div class="score">${t.score >= 0 ? t.score : '–'}</div>
    <div class="main"><div class="n ellip">${esc(tripTitle(t))}</div><div class="s ellip">${whenShort(new Date(t.start))} · ${Math.round(t.totalMin)} min${drivers.length > 1 ? ' · ' + esc(t.driver || 'Me') : ''} · ${t.hardBrakes > 0 ? `${t.hardBrakes} hard brake${t.hardBrakes === 1 ? '' : 's'}` : `${Math.round(t.trafficMin)} in traffic`}</div></div>
    <div><span class="big" style="font-size:24px">${km(t.distanceKm)}</span><span class="unit">km</span></div></button>`).join('');
  const left = `<div class="row" style="justify-content:space-between"><div class="title">Trips</div>
      <button class="${S.recording ? 'primary' : 'secondary'}" style="padding:8px 12px" data-act="recToggle">${S.recording ? 'Stop & save' : 'Record now'}</button></div>
    <div class="seg">${RANGES.map(([l], i) => `<button class="${S.tripRange === i ? 'on' : ''}" data-act="range" data-i="${i}">${l}</button>`).join('')}</div>
    ${drivers.length > 1 ? `<div class="seg">${['', ...drivers].map((d) => `<button class="${S.driverFilter === d ? 'on' : ''}" data-act="driverFilter" data-d="${esc(d)}">${d ? esc(d) : 'Everyone'}</button>`).join('')}</div>` : ''}
    <div class="card"><div class="row" style="align-items:baseline;gap:6px"><span class="big" style="font-size:clamp(30px,10vh,40px)">${km(total)}</span><span class="muted">km ·</span>
      <span class="big" style="font-size:clamp(30px,10vh,40px)">${Math.floor(Math.round(tm) / 60)}:${pad(Math.round(tm) % 60)}</span><span class="muted">h</span></div>
      <div style="color:var(--good);font-weight:600;margin-top:6px">${list.length} drive${list.length === 1 ? '' : 's'}</div></div>
    ${list.length ? `<div class="list">${rows}</div>` : `<div class="card"><b style="font-size:20px">No drives here</b><p class="muted">Drives record themselves above 8 km/h and save after 3 minutes parked. Try another range, or Settings → Demo for sample trips.</p></div>`}`;
  const tabs = `<div class="seg">${[['speed', 'Speed'], ['height', 'Height'], ['events', 'Events'], ['trend', 'Trend']].map(([k, l]) => `<button class="${S.tripPane === k ? 'on' : ''}" data-act="tripPane" data-k="${k}">${l}</button>`).join('')}</div>`;
  let right = '';
  if (S.tripPane === 'trend') {
    const w = list.length ? scoreWindows(list, S.trendKm) : { windows: [] };
    right = `${tabs}<div class="card col grow" style="min-height:0;padding:14px"><div class="row" style="justify-content:space-between"><b style="font-size:18px">Driver score by distance</b>
        <div class="seg" style="width:220px">${[10, 100, 1000].map((k) => `<button class="${S.trendKm === k ? 'on' : ''}" data-act="trendKm" data-k="${k}">${k} km</button>`).join('')}</div></div>
      <div class="grow" style="min-height:0;margin-top:8px">${w.windows.length ? bars(w.windows) : '<div class="muted" style="padding:20px">No drives in this range.</div>'}</div></div>
      <div class="row">${stat('Score', w.score != null ? Math.round(w.score) : '–', '')}${stat('Smoothness', w.control != null ? Math.round(w.control) : '–', '')}</div>`;
  } else if (cur) {
    right = `${tabs}<div class="card col grow" style="min-height:0;padding:14px"><div class="ellip" style="font-size:18px;font-weight:600">${esc(tripTitle(cur))} · ${whenShort(new Date(cur.start))}</div>
      <div class="grow" id="tripchart" style="min-height:0;overflow:auto"></div></div>
    <div class="row">${stat('Distance', km(cur.distanceKm), 'km')}${stat('Time', Math.round(cur.totalMin), 'min')}${stat('Top', Math.round(cur.topKmh), 'km/h')}</div>
    <div class="row" style="padding:0 6px"><span class="muted ellip grow" style="font-size:15px">${esc(cur.headline)}${cur.control >= 0 ? ` · smoothness ${cur.control}` : ''}</span>
      <button style="color:var(--accent);font-weight:600" data-act="gpx" data-id="${cur.id}">${icon('share', 18)} GPX</button></div>`;
  }
  return `<div class="col trips-left" style="width:min(370px,45%)">${left}</div><div class="col grow">${right}</div>`;
}
/** Bars for the distance windows: score per window, coloured by band. */
function bars(ws) {
  const n = ws.length, w = 100 / n;
  const col = (v) => (v == null ? 'var(--panel2)' : v >= 85 ? 'var(--good)' : v >= 70 ? '#F5B400' : 'var(--bad)');
  return `<svg viewBox="0 0 100 60" preserveAspectRatio="none" style="width:100%;height:100%">${ws.map((x, i) => {
    const v = x.safetyScore, h = v == null ? 2 : Math.max(2, (v / 100) * 52);
    return `<rect x="${(i * w + w * 0.12).toFixed(2)}" y="${(56 - h).toFixed(2)}" width="${(w * 0.76).toFixed(2)}" height="${h.toFixed(2)}" rx="0.8" fill="${col(v)}"><title>${x.fromKm}–${x.toKm} km: ${v ?? 'no score'}</title></rect>`;
  }).join('')}</svg>`;
}
const stat = (l, v, u) => `<div class="stat"><div class="l">${l}</div><div class="big">${v}<span class="unit">${u}</span></div></div>`;
let chartFor = null;
async function drawTripChart() {
  if (S.tripPane === 'trend') return;
  const list = shownTrips(), cur = list.find((t) => t.id === S.selectedTrip) || list[0];
  if (!cur || !$('#tripchart')) return;
  const id = cur.id, pane = S.tripPane;
  chartFor = id + pane;
  const pts = await db.get(id);
  if (chartFor !== id + pane || !pts.length) return;
  const el = $('#tripchart');
  if (!el) return;
  if (pane === 'events') {
    const ev = tripEvents(pts);
    el.innerHTML = ev.length ? `<div class="list" style="margin-top:8px">${ev.map((e) => `<div class="item" style="padding:8px 12px"><span style="color:${e.high ? 'var(--bad)' : 'var(--warn)'}">●</span>
      <div class="main"><div class="n">${esc(e.name)}</div><div class="s">${clock(new Date(e.at))} · ${typeof e.value === 'number' ? e.value.toFixed(1) : esc(e.value)} ${esc(e.unit)}</div></div></div>`).join('')}</div>`
      : '<div class="muted" style="padding:20px 6px">No hard braking, hard acceleration, sharp corners or speeding found on this drive.</div>';
    return;
  }
  const k = pane === 'height' ? 6 : 3;
  const step = Math.max(1, Math.floor(pts.length / 300)), t0 = pts[0][0], out = [];
  for (let i = 0; i < pts.length; i += step) {
    const chunk = pts.slice(i, i + step).map((p) => p[k]).filter((v) => v != null && Number.isFinite(v));
    if (chunk.length) out.push([(pts[i][0] - t0) / 60000, chunk.reduce((a, b) => a + b, 0) / chunk.length]);
  }
  el.innerHTML = out.length > 1 ? lineChart(out, pane === 'height' ? 'var(--good)' : 'var(--accent)', 'min', pane === 'height' ? 'm' : 'km/h') : '<div class="muted" style="padding:20px 6px">No data for this chart.</div>';
}

function placesView() {
  const row = (p, ic, key, removeKey) => `<div class="item">${`<span style="color:var(--accent)">${icon(ic, 22)}</span>`}
    <div class="main"><div class="n ellip">${esc(p.name)}</div>${p.sub ? `<div class="s ellip">${esc(p.sub)}</div>` : ''}</div>
    ${removeKey ? `<button class="muted" style="padding:6px" data-act="remove" data-key="${removeKey}" aria-label="Remove">${icon('x', 18)}</button>` : ''}
    <button class="gobtn" data-act="goSaved" data-key="${key}">Go</button></div>`;
  const setRow = (ic, label, purpose) => `<button class="item" data-act="searchFor" data-purpose="${purpose}"><span class="muted">${icon(ic, 22)}</span><div class="main n">Set ${label}</div><span style="color:var(--accent);font-size:24px">+</span></button>`;
  const left = `<div class="row" style="justify-content:space-between"><div class="title">Places</div><button class="gobtn" data-act="searchFor" data-purpose="fav">+ Add</button></div>
    <div class="list">${places.home ? row({ name: 'Home', sub: places.home.sub || places.home.name }, 'home', 'home', 'home') : setRow('home', 'Home', 'setHome')}
    ${places.work ? row({ name: 'Work', sub: places.work.sub || places.work.name }, 'work', 'work', 'work') : setRow('work', 'Work', 'setWork')}
    ${places.favourites.length ? '<div class="hdr">Favourites</div>' : ''}${places.favourites.map((f, i) => row(f, 'star', 'fav' + i, 'fav' + i)).join('')}</div>`;
  const f = S.fix;
  const hereCard = `<div class="card" style="padding:14px"><div class="row" style="justify-content:space-between"><b style="font-size:18px">You are here</b>
      ${f ? `<a class="gobtn" style="text-decoration:none" href="https://www.google.com/maps/search/?api=1&query=${f.lat.toFixed(6)},${f.lon.toFixed(6)}" target="_blank" rel="noopener">Open in Google Maps</a>` : ''}</div>
      <div class="muted" style="margin-top:6px;font-size:15px">${f ? `${f.lat.toFixed(5)}, ${f.lon.toFixed(5)} · GPS ±${Math.round(f.accuracy ?? 0)} m${f.altitude != null ? ` · ${Math.round(f.altitude)} m up` : ''}` : 'Waiting for GPS…'}</div>
      ${f ? '<div style="margin-top:10px"><button class="secondary" data-act="saveHere">Save this spot</button></div>' : ''}</div>`;
  const right = `${hereCard}<div class="hdr" style="padding-top:14px">Recent</div><div class="list">${places.recents.length ? places.recents.map((r, i) => row(r, 'clock', 'rec' + i, 'rec' + i)).join('') : '<div class="muted" style="padding:8px">Places you drive to show up here.</div>'}</div>`;
  return `<div class="col grow">${left}</div><div class="col grow">${right}</div>`;
}
function placeByKey(k) {
  if (k === 'home') return places.home;
  if (k === 'work') return places.work;
  if (k.startsWith('fav')) return places.favourites[+k.slice(3)];
  if (k.startsWith('rec')) return places.recents[+k.slice(3)];
  return null;
}

const SECTIONS = ['Voice', 'Display', 'Alerts', 'Trips', 'Tilt', 'Demo', 'GitHub', 'About'];
function settingsView() {
  const sw = (key, label, note) => `<div class="card set"><button class="toggle" style="width:100%" data-act="toggle" data-key="${key}"><span>${label}</span><span class="sw${settings[key] ? ' on' : ''}"></span></button>${note ? `<p>${note}</p>` : ''}</div>`;
  const seg = (key, opts) => `<div class="seg">${opts.map(([v, l]) => `<button class="${String(settings[key]) === String(v) ? 'on' : ''}" data-act="set" data-key="${key}" data-v="${v}">${l}</button>`).join('')}</div>`;
  const s = S.settingsSection;
  let body = '';
  if (s === 'Voice') body = sw('voiceOn', 'Spoken directions', 'Turn prompts play through the iPhone speaker or the car when it is connected over Bluetooth.')
    + `<div class="card set"><h3>Accent</h3>${seg('accent', [['en-IN', 'English (India)'], ['en-GB', 'English (UK)'], ['en-US', 'English (US)']])}<div style="margin-top:10px"><button class="secondary" data-act="testVoice">Test the voice</button></div></div>`;
  else if (s === 'Display') body = `<div class="card set"><h3>Day and night</h3>${seg('theme', [['auto', 'Automatic (sunset)'], ['night', 'Night'], ['day', 'Day']])}</div>
    <div class="card set"><h3>Your speed while driving</h3>${seg('speedShow', [['small', 'Small, next to the limit'], ['over', 'Only when too fast']])}<p>Your car's dash already shows your speed, so Speedo keeps it small. When you go over, it turns big and orange.</p></div>

    ${sw('hud', 'HUD mirror', 'Flips the drive screen so it reads correctly as a reflection in the windscreen. Lay the phone flat under the glass. It only flips while you drive.')}
    <div class="card set"><h3>Accent colour</h3><div class="row" style="gap:16px;padding:6px 4px">${Object.keys(ACCENTS).map((k) => `<button class="swatch${settings.colour === k ? ' on' : ''}" style="background:${ACCENTS[k][isNight() ? 0 : 1]}" data-act="set" data-key="colour" data-v="${k}" aria-label="${k}"></button>`).join('')}</div></div>`;
  else if (s === 'Alerts') body = `<div class="card set"><h3>Warn me</h3>${seg('alertMode', [['limit', 'Above the speed limit'], ['fixed', 'Above a speed I pick'], ['off', 'Never']])}
      ${settings.alertMode === 'limit' ? `<p>How far over the limit before it warns:</p>${seg('alertTolerance', [[0, 'At the limit'], [3, '+3 km/h'], [5, '+5'], [10, '+10']])}` : ''}
      ${settings.alertMode === 'fixed' ? `<p>Warn above:</p>${seg('alertKmh', [[40, '40'], [60, '60'], [80, '80'], [100, '100'], [120, '120']])}` : ''}</div>`
    + sw('alertBeep', 'Chime when I go over', 'Two short chimes, repeated every 12 seconds while you stay over. The speed also turns red. Turn the phone\'s silent switch off to hear it.')
    + sw('cameraAlerts', 'Speed camera warnings', 'Speed limits and cameras come from OpenStreetMap.');
  else if (s === 'Trips') body = sw('autoRecord', 'Record drives automatically', 'A drive starts above 8 km/h and is saved after 3 minutes parked. Drives stay on this iPhone.')
    + `<div class="card set"><h3>Who's driving</h3><input class="field" data-key="driver" value="${esc(settings.driver)}" maxlength="16" placeholder="Me"><p>Each drive is saved under this name, and Trips can show one driver at a time.</p></div>
    <div class="card set"><div class="row" style="flex-wrap:wrap"><button class="primary" data-act="recToggle">${S.recording ? 'Stop & save this drive' : 'Start recording now'}</button><button class="secondary" data-act="resetMeter">Reset trip meter</button></div></div>
    <div class="card set"><h3>Export</h3><div class="row" style="flex-wrap:wrap"><button class="secondary" data-act="exportCsv">All drives as CSV</button><button class="secondary" data-act="exportJson">All drives as JSON</button></div><p>${trips.length} drives saved</p></div>
    <div class="card set"><h3>Drives from the old Speedo</h3><p>Brings in drives and saved spots from the earlier Speedo web app on this phone. The old copies stay as they are.</p><div class="row"><button class="secondary" data-act="importClassic">Bring them in</button><a class="secondary" style="text-decoration:none;padding:10px 14px" href="classic/">Open the old Speedo</a></div></div>
    <div class="card set"><button class="secondary danger" data-act="deleteTrips">Delete all drives</button></div>`;
  else if (s === 'Tilt') {
    const t = tilt.read();
    body = `<div class="card set" style="text-align:center"><div data-tilt="big">${tiltCars(t, 'big')}</div></div>
    <div class="card set"><h3>Set level</h3><p>Park on flat ground, then tap. Without this, Speedo learns level from GPS as you drive (it shows "Still learning" until then).</p><div class="row"><button class="primary" data-act="tiltLevel">The car is level now</button><button class="secondary" data-act="tiltDemo">Show the tilt demo</button></div></div>`;
  } else if (s === 'Demo') body = `<div class="card set"><h3>Demo drive</h3><p>A simulated drive from MG Road to Lalbagh, Bengaluru, through Speedo's real routing, turn-by-turn, car logic and trip scoring. Marked DEMO DATA.</p>
    <div class="row" style="margin-top:10px"><button class="primary" data-act="demo">${S.demo ? 'Stop demo' : 'Start demo drive'}</button><button class="secondary" data-act="seed">Add sample trips</button></div></div>
    <div class="card set"><h3>Practice runs (no route)</h3><p>Simulated speed only, to try the drive screen, alerts and dial.</p><div class="row" style="flex-wrap:wrap">${[['city', 'City drive'], ['highway', 'Highway'], ['stopgo', 'Stop and go']].map(([k, l]) => `<button class="secondary" data-act="practice" data-k="${k}">${l}</button>`).join('')}</div></div>`;
  else if (s === 'GitHub') body = `<div class="card set"><h3>Send to GitHub</h3><p>Sends the app log or the selected drive's report to a repository you own, as a new file. The token is only kept until you close Speedo. Use a fine-grained token with Contents: read and write for that one repository.</p>
      <input class="field" data-gh="repo" value="${esc(S.gh.repo)}" placeholder="owner/repository"><input class="field" data-gh="token" type="password" value="${esc(S.gh.token)}" placeholder="Token" style="margin-top:8px"></div>
    ${sw('blur', 'Blur locations (about 1 km)', 'Rounds coordinates in the log and leaves the route out of trip reports.')}
    <div class="card set"><div class="row" style="flex-wrap:wrap"><button class="primary" data-act="ghLog">Send the app log</button><button class="secondary" data-act="ghTrip">Send the selected drive</button><button class="secondary" data-act="saveLog">Save the log as a file</button><button class="secondary danger" data-act="clearLog">Clear the log</button></div><p>${log.items.length} log lines</p></div>`;
  else body = `<div class="card set"><h3>Speedo Car for iPhone (web) 0.3</h3><p>Same engine as the Android head unit and the iOS app: routing guidance, car logic, driver score and trip insights are the shared Kotlin core, compiled to JavaScript. Routes by OSRM and places by Photon on OpenStreetMap; speed limits from OpenStreetMap; weather from Open-Meteo. Tilt, events and distance windows come from the earlier Speedo web app. GPL-3.0-or-later.</p></div>
    <div class="card set"><h3>Good to know</h3><p>No map and no music controls, by design. While you drive there is nothing to tap; menus come back after 15 seconds stopped. As a web app, Speedo only tracks while it's open on screen. Add it to the Home Screen (Share → Add to Home Screen) so it opens full screen like an app.</p></div>`;
  return `<div class="col set-nav" style="width:min(230px,30%)"><div class="title">Settings</div><div class="list" style="gap:6px">${SECTIONS.map((x) => `<button class="navbtn${x === s ? ' on' : ''}" data-act="section" data-s="${x}">${x}</button>`).join('')}</div></div>
    <div class="col grow list" style="gap:12px">${body}</div>`;
}

// ---------- Search panel ----------
function closeSearch() {} // no search: Speedo has no navigation
// ---------- Menu ----------
const SCREENS = [['home', 'Home'], ['location', 'Location'], ['trips', 'Trips'], ['places', 'Places'], ['settings', 'Settings']];
function drawMenu() {
  const m = $('#menu');
  if (!S.menuOpen) { m.hidden = true; return; }
  m.innerHTML = `<div class="rail"><div style="text-align:center;font-size:22px;font-weight:700;padding:4px 0">${clock(S.now)}</div>${S.demo ? '<div class="demo" style="text-align:center">DEMO DATA</div>' : ''}
    ${SCREENS.map(([k, l]) => `<button class="navbtn${S.screen === k ? ' on' : ''}" data-act="screen" data-s="${k}">${l}</button>`).join('')}</div><div class="shade" data-act="closeMenu"></div>`;
  m.hidden = false;
}

// ---------- Taps ----------
// Taps: the screen redraws every second (and the tilt cars 4 times a second), which can replace the
// element under a finger mid-tap so the browser drops the click. So a tap is matched by what was
// pressed (the action), not by the exact element: press and lift on the same action = a tap.
const tap = { sig: null, x: 0, y: 0 };
const sigOf = (b) => (b ? `${b.dataset.act}|${b.dataset.key || ''}|${b.dataset.p || ''}|${b.dataset.v || ''}` : null);
document.addEventListener('pointerdown', (e) => { const b = e.target.closest('[data-act]'); tap.sig = sigOf(b); tap.x = e.clientX; tap.y = e.clientY; });
document.addEventListener('pointerup', (e) => {
  const sig = tap.sig; tap.sig = null;
  wake.request(); // every touch is a chance to keep the screen on
  if (!sig || Math.hypot(e.clientX - tap.x, e.clientY - tap.y) > 12) return;
  const under = document.elementFromPoint(e.clientX, e.clientY)?.closest('[data-act]');
  if (sigOf(under) !== sig) return;
  onAct(under, e);
});
document.addEventListener('click', (e) => { if (e.target.closest('[data-act]') && e.detail === 0) onAct(e.target.closest('[data-act]'), e); }); // keyboard
// iPhone only shows the Motion & Orientation prompt from a real touch, so the tilt block asks
// straight from touchend / click as well (ask() ignores repeats).
const askTilt = (e) => { if (!S.moving && e.target.closest('[data-act="tiltTap"]') && !tilt.read().ok) tilt.ask(true); };
document.addEventListener('touchend', askTilt, { passive: true });
document.addEventListener('click', askTilt);
async function onAct(b, e) {
  if (S.moving) return; // nothing to operate while driving
  if (pager.suppressClick) return; // the end of a swipe is not a tap
  voice.unlock(); wake.request(); chime.unlock();
  const a = b.dataset.act;
  switch (a) {
    case 'step': {
      const k = b.dataset.key, lim = { fuelPrice: [50, 200], kmpl: [5, 40] }[k] || [0, 1e9];
      settings[k] = Math.round(Math.min(lim[1], Math.max(lim[0], (+settings[k] || 0) + +b.dataset.v)) * 10) / 10; saveSettings(); render(); break;
    }
    case 'shareLoc': {
      const f = S.fix || store.get('lastFix', null);
      if (!f) { show('Waiting for GPS…'); break; }
      const url = mapsLink(f, 'My location');
      if (navigator.share) { try { await navigator.share({ title: 'My location', text: 'Here is where I am:', url }); } catch {} }
      else { try { await navigator.clipboard.writeText(url); show('Location link copied'); } catch { show(url); } }
      break;
    }
    case 'remove': { const k = b.dataset.key; if (k === 'home') places.home = null; else if (k === 'work') places.work = null; else if (k.startsWith('fav')) places.favourites.splice(+k.slice(3), 1); else places.recents.splice(+k.slice(3), 1); syncPlaces(); render(); break; }
    case 'voice': settings.voiceOn = !settings.voiceOn; saveSettings(); render(); break;
    case 'page': if (pager.suppressClick) break; S.page = +b.dataset.p; pager.place(true); render(); break;
    case 'screen': S.screen = b.dataset.s; S.menuOpen = false; drawMenu(); render(); break;
    case 'closeMenu': S.menuOpen = false; drawMenu(); break;
    case 'range': S.tripRange = +b.dataset.i; S.selectedTrip = null; render(); break;
    case 'pickTrip': S.selectedTrip = +b.dataset.id; render(); break;
    case 'gpx': await shareGpx(+b.dataset.id); break;
    case 'section': S.settingsSection = b.dataset.s; render(); break;
    case 'toggle': settings[b.dataset.key] = !settings[b.dataset.key]; saveSettings(); render(); break;
    case 'set': { const v = b.dataset.v; settings[b.dataset.key] = /^-?\d+$/.test(v) ? +v : v; saveSettings(); render(); break; }
    case 'testVoice': voice.speak("In 200 metres, turn right onto Queen's Road."); break;
    case 'endTrip': tripRec.finish(); show('Drive saved'); break;
    case 'deleteTrips': if (confirm('Delete all saved drives?')) { for (const t of trips) await db.del(t.id); trips = []; store.set('trips', trips); render(); } break;
    case 'demo': if (S.demo) demo.stop(); else { S.screen = 'home'; demo.start(); } break;
    case 'seed': await demo.seedTrips(); show('Sample trips added'); break;
    case 'practice': S.screen = 'home'; demo.practice(b.dataset.k); break;
    case 'tiltTap': if (tilt.read().ok) { tilt.level(); show('Hold still: setting level'); } else tilt.ask(); render(); break;
    case 'tiltLevel': tilt.level(); show('Hold still… levelling'); setTimeout(render, 1600); break;
    case 'tiltDemo': tilt.demo(); S.screen = 'location'; render(); break;
    case 'recToggle': if (S.recording) { const n = tripRec.points.length; tripRec.finish(); show(n >= 30 ? 'Drive saved' : 'Stopped: too short to save'); } else { tripRec.startNow(); show('Recording'); } render(); break;
    case 'resetMeter': car.resetTrip(); motion.reset(); S.altTrail = []; S.startAlt = null; show('Trip meter reset'); render(); break;
    case 'driverFilter': S.driverFilter = b.dataset.d; S.selectedTrip = null; render(); break;
    case 'tripPane': S.tripPane = b.dataset.k; render(); break;
    case 'trendKm': S.trendKm = +b.dataset.k; render(); break;
    case 'saveHere': { const f = S.fix; if (f) { places.favourites.push({ name: 'Spot ' + whenShort(new Date()), sub: `${f.lat.toFixed(5)}, ${f.lon.toFixed(5)}`, lat: f.lat, lon: f.lon }); syncPlaces(); show('Saved to Favourites'); render(); } break; }
    case 'exportCsv': case 'exportJson': {
      const all = [];
      for (const t of trips) all.push({ meta: t, pts: await db.get(t.id) });
      const day = new Date().toISOString().slice(0, 10);
      if (a === 'exportCsv') await saveFile(`speedo-drives-${day}.csv`, tripsCsv(all), 'text/csv');
      else await saveFile(`speedo-drives-${day}.json`, JSON.stringify(all.map(({ meta, pts }) => ({ ...meta, points: pts })), null, 1), 'application/json');
      break;
    }
    case 'importClassic': await importClassic(true); break;
    case 'driveReport': {
      const since = Date.now() - 48 * 3600e3, drives = [];
      for (const t of trips.filter((x) => x.start >= since)) drives.push({ ...t, points: await db.get(t.id) });
      const report = {
        app: 'Speedo Car web 0.3', kind: 'drive-report', exportedAt: new Date().toISOString(), userAgent: navigator.userAgent,
        screen: { w: innerWidth, h: innerHeight, dpr: devicePixelRatio, standalone: !!navigator.standalone || matchMedia('(display-mode: standalone)').matches },
        settings, pointFields: ['time', 'lat', 'lon', 'speedKmh', 'courseDeg', 'accuracyM', 'altitudeM', 'limitKmh'],
        drives, unsaved: S.recording ? tripRec.points : [], log: log.items.filter((e) => e.t >= since),
      };
      await saveFile(`speedo-drive-report-${new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-')}.json`, JSON.stringify(report), 'application/json');
      break;
    }
    case 'saveLog': await saveFile(`speedo-log-${new Date().toISOString().slice(0, 10)}.txt`, log.text(settings.blur), 'text/plain'); break;
    case 'clearLog': log.clear(); render(); break;
    case 'ghLog': case 'ghTrip': {
      try {
        const stamp = new Date().toISOString().replace(/[:.]/g, '-');
        if (a === 'ghLog') await sendToGitHub(S.gh.repo, S.gh.token, `logs/speedo-log-${stamp}.txt`, log.text(settings.blur), 'Speedo app log');
        else {
          const t = trips.find((x) => x.id === S.selectedTrip) || shownTrips()[0];
          if (!t) throw new Error('No drive selected');
          const pts = await db.get(t.id);
          const report = { app: 'Speedo Car web 0.3', exportedAt: new Date().toISOString(), trip: t, events: tripEvents(pts), route: settings.blur ? undefined : pts.map((p) => ({ t: new Date(p[0]).toISOString(), lat: p[1], lon: p[2], kmh: p[3] })) };
          await sendToGitHub(S.gh.repo, S.gh.token, `reports/speedo-trip-${new Date(t.start).toISOString().replace(/[:.]/g, '-')}.json`, JSON.stringify(report, null, 1), 'Speedo trip report');
        }
        show('Sent to GitHub');
      } catch (err) { show(String(err.message || err)); }
      break;
    }
  }
}
document.addEventListener('input', (e) => {
  const el = e.target;
  if (el.dataset.key === 'driver') { settings.driver = el.value.trim().slice(0, 16) || 'Me'; saveSettings(); }
  if (el.dataset.gh) { S.gh[el.dataset.gh] = el.value.trim(); if (el.dataset.gh === 'repo') store.set('ghRepo', S.gh.repo); }
});
$('#edge').addEventListener('click', () => { return; if (S.moving) return; S.menuOpen = true; drawMenu(); });
async function shareGpx(id) {
  const t = trips.find((x) => x.id === id);
  if (!t) return;
  const gpx = toTrip(await db.get(id)).gpx(tripTitle(t));
  const file = new File([gpx], `Speedo-${id}.gpx`, { type: 'application/gpx+xml' });
  if (navigator.canShare?.({ files: [file] })) { try { await navigator.share({ files: [file], title: tripTitle(t) }); } catch {} return; }
  const a = document.createElement('a');
  a.href = URL.createObjectURL(file); a.download = file.name; a.click();
}

// ---------- Screen on (Wake Lock) ----------
// Keep the screen on. The Screen Wake Lock is the proper way; on iPhones where it isn't available or
// fails (older iOS, Home Screen apps before iOS 18.4) a tiny silent looping video does the same job.
const wake = {
  lock: null, video: null,
  async request() {
    if (document.visibilityState !== 'visible') return;
    if ('wakeLock' in navigator && !this.lock) {
      try { this.lock = await navigator.wakeLock.request('screen'); this.lock.addEventListener('release', () => (this.lock = null)); return; } catch (e) { log.add('wake', { error: String(e.message || e) }); }
    }
    if (this.lock) return;
    if (!this.video) {
      const v = document.createElement('video');
      v.setAttribute('playsinline', ''); v.setAttribute('muted', ''); v.muted = true; v.loop = true; v.src = 'nosleep.mp4';
      v.style.cssText = 'position:fixed;width:1px;height:1px;opacity:0;pointer-events:none;left:0;top:0';
      document.body.appendChild(v); this.video = v;
    }
    if (this.video.paused) this.video.play().catch(() => {});
  },
};
setInterval(() => wake.request(), 15000);
document.addEventListener('visibilitychange', () => { log.add('visible', { on: document.visibilityState === 'visible', rec: !!S.recording }); if (document.visibilityState === 'visible') wake.request(); });

// ---------- Start ----------
setInterval(() => { if (!S.fix || S.demo === false) { S.now = new Date(); render(); } }, 10000);
/** Brings drives and saved spots over from the classic Speedo on this phone (once by itself, or from Settings). */
async function importClassic(manual) {
  try {
    const { trips: old, places: spots } = await readClassic();
    let n = 0;
    for (const t of old) {
      if (trips.some((x) => Math.abs(x.start - t.pts[0][0]) < 120000)) continue;
      if (await saveTrip(t.pts, '', { imported: true, quiet: true, driver: localStorage.getItem('speedo.driver') || 'Me' })) n++;
    }
    let m = 0;
    for (const p of spots) if (!places.favourites.some((f) => same(f, p))) { places.favourites.push(p); m++; }
    if (m) syncPlaces();
    store.set('classicImported', true);
    log.add('import', { drives: n, spots: m });
    if (n || m || manual) show(n || m ? `Brought in ${n} drive${n === 1 ? '' : 's'}${m ? ` and ${m} saved spot${m === 1 ? '' : 's'}` : ''} from the old Speedo` : 'No drives to bring in from the old Speedo');
    render();
  } catch (e) { log.add('error', { import: String(e) }); if (manual) show('Could not read the old Speedo data'); }
}
function begin() {
  $('#start').hidden = true;
  store.set('started', true);
  voice.unlock(); wake.request(); chime.unlock(); tilt.ask();
  startGps();
}
// Size the app to exactly the area the browser shows (never taller, so nothing is cut off at the bottom).
// In a Home Screen app that is the whole screen; in Safari it is the screen minus Safari's own bars.
function fitScreen() {
  const h = Math.round(window.visualViewport?.height || innerHeight);
  document.documentElement.style.setProperty('--app-h', h + 'px');
  document.body.classList.toggle('standalone', !!(navigator.standalone || matchMedia('(display-mode: standalone)').matches));
}
window.visualViewport?.addEventListener('resize', fitScreen);
addEventListener('resize', fitScreen); addEventListener('orientationchange', () => setTimeout(fitScreen, 300));
function boot() {
  fitScreen();
  const p = (k) => params.get(k);
  if (p('theme')) settings.theme = p('theme');
  if (p('set')) for (const kv of p('set').split(',')) { const [k, v] = kv.split(':'); settings[k] = v === 'true' ? true : v === 'false' ? false : /^-?\d+$/.test(v) ? +v : v; }

  if (p('screen')) S.screen = p('screen');
  if (p('page')) S.page = Math.min(PAGES - 1, +p('page') || 0);
  if (p('settings')) S.settingsSection = p('settings');
  tilt.init();
  setInterval(() => {
    if (S.moving) { render(); return; } // the drive screen has nothing to tap, so redraw freely
    document.querySelectorAll('[data-tilt]').forEach((el) => patch(el, tiltCars(tilt.read(), el.dataset.tilt)));
  }, 250);
  render();
  if (!store.get('classicImported', false)) importClassic(false);
  const auto = store.get('started', false) || params.has('nostart') || p('demo');
  if (auto) begin(); else { $('#start').hidden = false; $('#go').onclick = begin; }
  (async () => {
    if (p('demo') === 'trips' || p('demo') === 'all') await demo.seedTrips();
    if (p('demo') === 'drive' || p('demo') === 'all') demo.start();
    if (p('practice')) demo.practice(p('practice'));
    if (p('tiltdemo')) tilt.demo();
    render();
  })();
  if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js', { scope: './' }).catch(() => {});
}
boot();
