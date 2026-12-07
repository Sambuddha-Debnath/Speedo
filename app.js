// Speedo Car for iPhone (web). Ported from the SwiftUI app: same screens, same engine (the shared
// Kotlin core compiled to JavaScript in engine/), no map and no music controls.
// Test hooks (URL): ?screen=home|location|trips|places|settings &demo=drive|trips &theme=day|night
// &search=text &settings=Voice|Display|Trips|Alerts|Demo|About &nostart=1
import * as Engine from './engine/speedo-shared.js';
import { aiGrade, log, chime, speedAlert, alertLine, motion, tilt, tiltCars, dial, readClassic, tripEvents, scoreWindows, saveFile, tripsCsv, sendToGitHub } from './more.js';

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
const settings = Object.assign({ voiceOn: true, accent: 'en-IN', theme: 'auto', colour: 'blue', autoRecord: true, cameraAlerts: true,
  alertMode: 'limit', alertTolerance: 3, alertKmh: 80, alertBeep: true, hud: false, speedShow: 'small', liveScoreMin: 10, idlePanel: 'clock', driver: 'Me', blur: true }, store.get('settings', {}));
const saveSettings = () => store.set('settings', settings);
// One-time move to the old Speedo look (lime at night, black by day).
if (!store.get('lookV2', false)) { settings.colour = 'classic'; saveSettings(); store.set('lookV2', true); }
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
// GPS speed as the phone reports it, with two fixes: when Safari gives no speed, work it out from
// the distance moved; and drop one-off jumps no car can make (over ~25 km/h in a second).
let lastRaw = null;
function gpsSpeed(c, t) {
  let v = c.speed != null && c.speed >= 0 ? c.speed * 3.6 : null;
  const prev = lastRaw;
  if (v == null && prev && (c.accuracy ?? 99) <= 25) {
    const dt = (t - prev.t) / 1000;
    if (dt >= 0.8 && dt <= 5) v = Kit.distanceM(prev.lat, prev.lon, c.latitude, c.longitude) / dt * 3.6;
  }
  if (v != null && prev?.v != null) {
    const dt = Math.max(0.5, (t - prev.t) / 1000);
    if (Math.abs(v - prev.v) / dt > 25 && !prev.held) { lastRaw = { ...prev, t, lat: c.latitude, lon: c.longitude, held: true }; return prev.v; }
  }
  if (v != null && v < 1) v = 0; // parked: no creeping 1 km/h
  lastRaw = { t, lat: c.latitude, lon: c.longitude, v };
  return v;
}
function startGps() {
  if (!('geolocation' in navigator) || watchId != null) return;
  watchId = navigator.geolocation.watchPosition((p) => {
    if (S.demo) return;
    const c = p.coords;
    onFix({
      lat: c.latitude, lon: c.longitude,
      speedKmh: gpsSpeed(c, p.timestamp || Date.now()),
      course: c.heading != null && c.heading >= 0 && !Number.isNaN(c.heading) ? c.heading : null,
      altitude: c.altitude ?? null, accuracy: c.accuracy ?? null, time: p.timestamp || Date.now(),
    });
  }, (e) => { if (e.code === 1) { S.locationDenied = true; render(); } }, { enableHighAccuracy: true, maximumAge: 0, timeout: 20000 });
}

function onFix(f) {
  S.fix = f;
  S.now = new Date(); // the phone's clock (some GPS timestamps are off)
  if (!S.demo) store.set('lastFix', { lat: f.lat, lon: f.lon });
  S.car = car.feed(f.time, f.lat, f.lon, f.speedKmh ?? NaN, f.course ?? NaN, f.altitude ?? NaN, f.accuracy ?? NaN);
  roads.onFix(f);
  nav.onFix(f);
  tripRec.onFix(f);
  liveScore.onFix(f);
  driving.onFix(f);
  motion.onFix(f, f.speedKmh);
  tilt.onFix(f, known(S.car.gradePct));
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
// ---------- Live driving score: worked out every 10 minutes from the last 10 minutes of driving ----------
const liveScore = {
  pts: [], value: null, label: '', at: 0, next: 0,
  every: () => Math.max(1, +settings.liveScoreMin || 10) * 60000,
  onFix(f) {
    const lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null;
    this.pts.push([f.time, f.lat, f.lon, f.speedKmh, f.course, f.accuracy, f.altitude, lim]);
    const keep = f.time - this.every();
    while (this.pts.length && this.pts[0][0] < keep) this.pts.shift();
    const now = S.demo ? f.time : Date.now(); // the phone's clock decides when to score (GPS times can be off); demos run on their own clock
    if (!this.next) this.next = now + this.every();
    if (now >= this.next) {
      this.next = now + this.every();
      try {
        const g = this.pts.length >= 30 ? aiGrade(this.pts) : null;
        if (g && g.score != null) { this.value = Math.round(g.score); this.label = g.label || ''; this.at = Date.now(); }
      } catch (e) { log.add('liveScore', { error: String(e) }); }
    }
  },
  nextClock() { return this.next ? clock(new Date(this.next)) : null; },
};

// ---------- Hands-off while driving ----------
// Above 10 km/h every screen gives way to one big glance screen with nothing to tap.
// It returns to normal after 15 s below 3 km/h (traffic lights don't bring the buttons back).
const driving = {
  slowSince: 0,
  onFix(f) {
    const v = speedKmh();
    if (!S.moving && v >= 10) {
      S.moving = true; S.menuOpen = false; this.slowSince = 0;
      closeSearch(); drawMenu();
    } else if (S.moving) {
      if (v >= 3) this.slowSince = 0;
      else if (!this.slowSince) this.slowSince = f.time;
      else if (f.time - this.slowSince > 15000) { S.moving = false; this.slowSince = 0; }
    }
    document.body.classList.toggle('moving', !!S.moving);
  },
};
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
async function fetchRoute(from, to, bearing, alternatives) {
  let last;
  for (const base of OSRM) {
    try {
      let url = `${base}${from.lon.toFixed(6)},${from.lat.toFixed(6)};${to.lon.toFixed(6)},${to.lat.toFixed(6)}?overview=full&geometries=polyline6&steps=true&alternatives=${alternatives ? 3 : 'false'}`;
      if (bearing != null) url += `&bearings=${((Math.round(bearing) % 360) + 360) % 360},45;`;
      const j = await getJSON(url);
      if (j.code !== 'Ok' || !j.routes?.length) throw new Error(j.message || 'No route found');
      return j.routes.slice(0, 3).map(buildRoute);
    } catch (e) { last = e; }
  }
  throw last || new Error('No route');
}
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

const nav = {
  gen: 0, lastRoute: 0,
  start(dest) {
    this.gen++;
    S.nav = { dest, phase: 'routing', message: 'Finding a route…', guide: null, line: null, state: null, arrival: null };
    places.recents = [dest, ...places.recents.filter((p) => !same(p, dest))].slice(0, 12);
    syncPlaces();
    if (!S.fix) { S.nav.phase = 'waiting'; S.nav.message = 'Waiting for GPS…'; render(); return; }
    this.route(S.fix, dest, false);
  },
  stop() { this.gen++; S.nav = null; if ('speechSynthesis' in window) speechSynthesis.cancel(); render(); },
  onFix(f) {
    if (!S.nav) return;
    if (S.nav.phase === 'waiting') this.route(f, S.nav.dest, false);
    else if (S.nav.phase === 'guiding') this.follow(f);
  },
  async route(f, dest, reroute) {
    if (reroute && Date.now() - this.lastRoute < 15000) return;
    this.lastRoute = Date.now();
    const gen = this.gen;
    S.nav.phase = reroute ? 'rerouting' : 'routing';
    S.nav.message = reroute ? 'Rerouting…' : 'Finding a route…';
    if (reroute) voice.say('Rerouting');
    render();
    try {
      const all = await fetchRoute(f, dest, f.course, !reroute).catch((e) => { if (S.demo) return [buildRoute(demoRoute())]; throw e; });
      if (gen !== this.gen || !S.nav) return;
      const best = all[0];
      if (reroute) best.guide.markJoined();
      Object.assign(S.nav, { phase: 'guiding', guide: best.guide, line: best.line, marks: best.marks, totalM: best.totalM, message: null, state: null });
      if (!reroute) { const first = best.guide.firstInstruction(); voice.say(first ? `Starting route. ${first}.` : 'Starting route.'); }
      if (S.fix) this.follow(S.fix);
      render();
    } catch (e) {
      if (gen !== this.gen || !S.nav) return;
      S.nav.phase = reroute ? 'guiding' : 'failed';
      S.nav.message = 'No route: ' + (e.message || 'check the internet');
      render();
    }
  },
  follow(f) {
    const g = S.nav?.guide;
    if (!g) return;
    const st = g.update(f.lat, f.lon, f.accuracy ?? NaN, f.speedKmh ?? NaN, f.course ?? NaN, f.time);
    S.nav.state = st;
    S.nav.arrival = new Date(Date.now() + st.remainingS * 1000);
    if (st.say) voice.say(st.say);
    if (st.arrived) {
      S.nav.phase = 'arrived';
      const gen = this.gen;
      setTimeout(() => { if (gen === this.gen && S.nav?.phase === 'arrived') this.stop(); }, 20000);
      return;
    }
    if (st.offRoute) this.route(f, S.nav.dest, true);
  },
};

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
    if (f.time - this.lastMoving > 180000) this.finish();
  },
  startNow() { if (S.recording) return; S.recording = true; this.points = []; this.lastMoving = Date.now(); car.resetTrip(); motion.reset(); },
  finish() {
    if (!S.recording) return;
    S.recording = false;
    const pts = this.points; this.points = [];
    saveTrip(pts, S.nav?.dest?.name);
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
  if (ai && ai.score != null) Object.assign(s, { score: Math.round(ai.score), scoreLabel: ai.label, control: ai.control != null ? Math.round(ai.control) : s.control, hardBrakes: ai.hardBrakes });
  const rec = { id, start: id, end: pts[pts.length - 1][0], distanceKm: s.distanceKm, totalMin: s.totalMin, movingMin: s.movingMin, trafficMin: s.trafficMin, avgKmh: s.avgKmh, topKmh: s.topKmh, score: s.score, scoreLabel: s.scoreLabel, control: s.control, hardBrakes: s.hardBrakes, headline: s.headline, from: s.startName, to: s.endName || to || '', driver: opts.driver || settings.driver || 'Me' };
  await db.put(id, pts);
  log.add('trip', { km: +s.distanceKm.toFixed(1), score: s.score, imported: !!opts.imported });
  trips = [rec, ...trips.filter((t) => t.id !== id)].sort((a, b) => b.start - a.start);
  store.set('trips', trips);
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
    S.demo = true; this.sim = Date.now(); this.along = 0; this.v = 0; this.ticks = 0;
    this.inject(this.origin.lat, this.origin.lon, 0, 200);
    setTimeout(() => nav.start(this.end), 500);
    setTimeout(() => { if (S.demo) this.timer = setInterval(() => this.step(), 1000 / fast); }, 2500);
    render();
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
    const line = S.nav?.line;
    if (!line || line.length < 2) { this.inject(this.origin.lat, this.origin.lon, 0, 200); return; }
    const toTurn = S.nav.state?.distanceToNextM ?? 500;
    const brake = this.ticks >= 60 && this.ticks <= 62;
    const target = brake ? 0 : toTurn < 60 ? 22 : toTurn < 150 ? 32 : 46 + 6 * Math.sin(this.ticks / 9);
    const up = 7.2, down = brake ? 18 : 10.08;
    this.v = Math.max(0, target > this.v ? Math.min(target, this.v + up) : Math.max(target, this.v - down));
    this.along += this.v / 3.6;
    const [lat, lon, b, done] = this.pointAlong(line, this.along);
    this.inject(lat, lon, this.v, b, 905 + 14 * Math.sin(this.along / 450) + 6 * Math.sin(this.along / 130));
    if (done || !S.nav) { clearInterval(this.timer); this.timer = null; setTimeout(() => this.stop(), 1500); }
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
function draw() {
  applyLook();
  $('#dot').style.background = S.demo ? 'var(--warn)' : S.fix ? 'var(--good)' : 'var(--muted)';
  document.body.classList.toggle('hud', !!settings.hud && !!S.moving);
  if (S.moving) { $('#screen').innerHTML = driveView(); return; }
  $('#screen').innerHTML = homeView(); // two pages only: the main screen and today's drives
}

const limitSign = (kmh) => `<div class="limit">${kmh}</div>`;
function turnCard(large = true) {
  const n = S.nav, st = n.state;
  if (st && (n.phase === 'guiding' || n.phase === 'arrived')) {
    const arrived = n.phase === 'arrived';
    return `<div class="card"><div class="turn">${icon(arrived ? 'ARRIVE' : st.nextKind, large ? 64 : 52, 2.6)}
      <div style="min-width:0"><div class="big dist ellip">${arrived ? 'Arrived' : esc(st.distanceText)}</div>
      <div class="instr">${esc(arrived ? n.dest.name : st.nextInstruction)}</div></div></div>
      ${st.thenInstruction && !arrived ? `<div class="then"><span>Then</span>${icon(st.thenKind, 16)}<span class="ellip">${esc(st.thenInstruction)}</span></div>` : ''}</div>`;
  }
  return `<div class="card"><div class="row" style="min-height:90px">${n.phase === 'failed' ? `<span style="color:var(--warn);font-size:30px">⚠︎</span>` : '<div class="spin"></div>'}
    <div style="min-width:0"><div style="font-size:20px;font-weight:600">${esc(n.message || 'Finding a route…')}</div><div class="muted ellip">${esc(n.dest.name)}</div></div></div></div>`;
}
// ---------- Speedo Calm: the drive and home screens ----------
// The car's own dash already shows speed, so Speedo keeps it small, next to the limit sign, and only
// makes it big (orange) when you're over. The turn is the hero; a journey ribbon shows progress.
function calmSide(withClock) {
  const lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null, v = Math.round(speedKmh());
  if (S.over) return `<div class="calm-side calm-over"><div class="co-word">Slow down</div><div class="co-v">${v}</div><div class="co-lim">${lim ? `limit ${lim}` : `your alert ${settings.alertKmh}`}</div></div>`;
  const you = settings.speedShow === 'over' ? '' : `<div class="cs-you">${lim ? 'you ' : ''}${v}${lim ? '' : ' km/h'}</div>`;
  return `<div class="calm-side">${withClock ? `<div class="cs-clock">${clock(S.now)}</div>` : '<div></div>'}
    <div class="cs-mid">${lim ? limitSign(lim) : ''}${you}</div>
    <div class="cs-wx">${S.weather ? `${Math.round(S.weather.tempC)}° ${esc(S.weather.label)}` : ''}</div></div>`;
}
function ribbon(n) {
  const st = n.state, total = n.totalM || st.remainingM || 1;
  const p = Math.max(0, Math.min(1, 1 - st.remainingM / total));
  let lastM = -1;
  const dots = (n.marks || []).filter((m) => { const ok = m > p + 0.01 && m < 0.97 && m - lastM > 0.06; if (ok) lastM = m; return ok; }).map((m) => `<i class="rb-dot" style="left:${(m * 100).toFixed(1)}%"></i>`).join('');
  return `<div class="ribbon"><i class="rb-line"></i><i class="rb-done" style="width:${(p * 100).toFixed(1)}%"></i>${dots}<i class="rb-end"></i><i class="rb-car" style="left:${(p * 100).toFixed(1)}%"></i></div>`;
}
function calmRoute(parked) {
  const n = S.nav, st = n.state;
  let hero, foot = '';
  if (st && (n.phase === 'guiding' || n.phase === 'arrived')) {
    const arrived = n.phase === 'arrived';
    const d = arrived ? 'Arrived' : esc(st.distanceText).replace(/^([\d.,]+)\s*(\S+)$/, '$1<span class="ch-u">$2</span>');
    hero = `<div class="calm-hero"><span class="ch-ic">${icon(arrived ? 'ARRIVE' : st.nextKind, 118, 2.4)}</span><div class="ch-txt">
      <div class="ch-dist">${d}</div><div class="ch-road">${esc(arrived ? n.dest.name : st.nextInstruction)}</div>
      ${st.thenInstruction && !arrived ? `<div class="ch-then">then ${esc(st.thenInstruction.charAt(0).toLowerCase() + st.thenInstruction.slice(1))}</div>` : ''}</div></div>`;
    if (!arrived) foot = `<div class="calm-foot"><div class="cf-row"><span class="cf-road ellip">${esc(S.road?.roadName || n.dest.name)}</span>
      <span class="cf-eta">Arrive <b>${n.arrival ? clock(n.arrival) : '–'}</b> <small>· ${mins(st.remainingS)} · ${km(st.remainingM / 1000)} km</small></span></div>${ribbon(n)}</div>`;
  } else {
    hero = `<div class="calm-hero"><span class="ch-ic">${n.phase === 'failed' ? `<span style="color:var(--warn);font-size:80px">⚠︎</span>` : '<div class="spin"></div>'}</span>
      <div class="ch-txt"><div class="ch-road">${esc(n.message || 'Finding a route…')}</div><div class="ch-then">${esc(n.dest.name)}</div></div></div>`;
  }
  const controls = parked ? `<div class="calm-ctl"><button class="iconbtn" data-act="voice">${icon(settings.voiceOn ? 'speaker' : 'mute', 22)}</button><button class="end" data-act="end">${icon('x', 24, 3)}End</button></div>` : '';
  return `<div class="calm${S.over ? ' is-over' : ''}">${topBar()}<div class="calm-main">${hero}${calmSide(true)}</div>${strip()}${foot}${controls}</div>`;
}
function calmFree() {
  const panel = settings.idlePanel, c = S.car;
  let hero;
  hero = `<div class="calm-hero cf-free"><div class="ch-txt"><div class="ch-clock">${clock(S.now)}</div><div class="ch-road">${esc(S.road?.roadName || 'Driving')}</div></div></div>`;
  const brakes = c?.harshBraking ?? 0;
  const foot = `<div class="calm-foot"><div class="cf-row"><span class="cf-road">${km(c?.tripKm ?? 0)} km · ${Math.round((c?.movingSeconds ?? 0) / 60) || '–'} min · average ${(c?.averageKmh ?? 0).toFixed(0)} km/h</span>
    <span class="cf-road">${brakes ? `${brakes} hard brake${brakes === 1 ? '' : 's'}` : 'Smooth so far'}</span></div></div>`;
  return `<div class="calm${S.over ? ' is-over' : ''}">${topBar()}<div class="calm-main">${hero}${calmSide(false)}</div>${strip()}${foot}</div>`;
}
function driveView() {
  return S.nav ? calmRoute(false) : calmFree();
}
// The instrument row (old Speedo style): tilt and roll, a speeding-up / braking bar, the live score.
function gBar() {
  const a = motion.a, w = Math.min(50, Math.abs(a) / 4 * 50);
  const word = a > 0.3 ? 'Speeding up' : a < -0.3 ? 'Braking' : 'Steady';
  return `<div class="gb"><div class="gb-top"><span class="label">Accel · Brake</span><b class="${a < -3 ? 'bad' : ''}">${(a > -0.05 ? '+' : '−') + Math.abs(a).toFixed(1)}<small> m/s²</small></b></div>
    <div class="gbar2"><i class="gb-mid"></i><i class="${a >= 0 ? 'gb-acc' : 'gb-brk'}" style="${a >= 0 ? 'left:50%' : `left:${50 - w}%`};width:${w.toFixed(1)}%"></i></div>
    <div class="gb-sub"><span>brake peak ${motion.peakBrake.toFixed(1)}</span><span>${word}</span><span>peak ${motion.peakAccel.toFixed(1)}</span></div></div>`;
}
function scoreTile() {
  const v = liveScore.value, nxt = liveScore.nextClock();
  const col = v == null ? '' : v >= 85 ? 'good' : v >= 65 ? '' : 'bad';
  return `<div class="ls"><span class="label">Score · ${Math.round(liveScore.every() / 60000)} min</span>
    <div class="ls-v ${col}">${v ?? '–'}</div><div class="ls-sub">${v == null ? (nxt ? `first at ${nxt}` : 'starts when you drive') : `${esc(liveScore.label)}${nxt ? ` · next ${nxt}` : ''}`}</div></div>`;
}
function strip() {
  return `<div class="strip"><button class="stile st-tilt" data-act="tiltTap"><span class="label">Tilt${({ denied: ' · motion off', none: ' · no sensor', cal: ' · levelling' })[tilt.read().state] || ''}</span><div data-tilt="strip">${tiltCars(tilt.read(), 'strip')}</div></button>
    <div class="stile">${gBar()}</div><div class="stile">${scoreTile()}</div></div>`;
}
function topBar() {
  const t = tilt.read();
  const li = (on, warn, txt) => `<span class="li${on ? ' ok' : warn ? ' warn' : ''}"><i></i>${txt}</span>`;
  return `<div class="topbar"><b class="brand">SPEEDO</b><div class="lights">${li(!!S.fix && !S.demo, S.demo, 'GPS')}${li(t.ok, t.state === 'cal', 'TILT')}${li(S.recording, false, 'REC')}</div>
    <span class="tb-r">${S.demo ? '<span class="demo">DEMO DATA</span>' : S.fix ? `±${Math.round(S.fix.accuracy ?? 0)} m` : 'GPS off'}</span></div>`;
}
// Second page: today's driving performance and today's drives (from → to). Swipe or tap the dots.
function todayView() {
  const from = new Date(new Date(S.now).setHours(0, 0, 0, 0)).getTime();
  const list = trips.filter((t) => t.start >= from);
  const kmT = list.reduce((a, t) => a + t.distanceKm, 0), minT = list.reduce((a, t) => a + t.totalMin, 0);
  const wavg = (k) => { const ok = list.filter((t) => t[k] >= 0); const d = ok.reduce((a, t) => a + t.distanceKm, 0); return d ? Math.round(ok.reduce((a, t) => a + t[k] * t.distanceKm, 0) / d) : null; };
  const score = wavg('score'), control = wavg('control');
  const brakes = list.reduce((a, t) => a + (t.hardBrakes || 0), 0), top = list.reduce((a, t) => Math.max(a, t.topKmh || 0), 0);
  const traffic = list.reduce((a, t) => a + (t.trafficMin || 0), 0), moving = list.reduce((a, t) => a + (t.movingMin || 0), 0);
  const st = (l, v, u = '') => `<div class="tile"><div class="label">${l}</div><div class="big">${v}${u ? `<span class="unit">${u}</span>` : ''}</div></div>`;
  const rows = list.length ? list.map((t) => `<div class="drv"><span class="drv-t">${clock(new Date(t.start))}</span><div class="drv-m"><div class="ellip drv-ft">${esc(t.from || 'Start')} <span class="muted">→</span> ${esc(t.to || 'End')}</div>
      <div class="muted ellip">${km(t.distanceKm)} km · ${Math.round(t.totalMin)} min · ${Math.round(t.avgKmh || 0)} km/h average${t.hardBrakes ? ` · ${t.hardBrakes} hard brake${t.hardBrakes === 1 ? '' : 's'}` : ''}</div></div>
      <span class="drv-s">${t.score >= 0 ? Math.round(t.score) : '–'}</span></div>`).join('') : '<div class="muted" style="padding:18px 4px">No drives saved today yet. Each drive is saved by itself when you stop for 3 minutes.</div>';
  return `<div class="today"><div class="col td-left"><div class="label">Today · ${dayText(S.now)}</div>
      <div class="row">${st('Score', score ?? '–')}${st('Control', control ?? '–')}</div>
      <div class="row">${st('Distance', km(kmT), 'km')}${st('Driving', Math.round(minT), 'min')}</div>
      <div class="row">${st('Hard brakes', brakes)}${st('Top', Math.round(top), 'km/h')}</div>
      <div class="muted" style="font-size:14px">${list.length} drive${list.length === 1 ? '' : 's'} · ${Math.round(moving)} min moving · ${Math.round(traffic)} min in traffic</div></div>
    <div class="col grow td-right"><div class="label">Drives today</div><div class="drvs">${rows}</div></div></div>`;
}
const pageDots = () => `<div class="dots"><button class="${S.page ? '' : 'on'}" data-act="page" data-p="0" aria-label="Main page"></button><button class="${S.page ? 'on' : ''}" data-act="page" data-p="1" aria-label="Today's drives"></button></div>`;
function placeTile(ic, label, place, purpose, key) {
  if (!place) return `<button class="ptile empty" data-act="searchFor" data-key="${key || ic}" data-purpose="${purpose}">${icon(ic, 26)}<span class="pt-n">Set ${esc(label)}</span><span class="pt-s">Tap to choose</span></button>`;
  const away = S.fix ? dist(S.fix, place) / 1000 : null;
  return `<button class="ptile" data-act="goSaved" data-key="${key || ic}" data-purpose="${purpose}">${icon(ic, 26)}<span class="pt-n ellip">${esc(label)}</span>
    <span class="pt-d">${away != null ? `${km(away)} km away` : '&nbsp;'}</span><span class="pt-s ellip">${esc(place.sub || place.name || '')}</span></button>`;
}
function homeView() {
  if (S.page) return `<div class="calm">${topBar()}${todayView()}${pageDots()}</div>`;
  if (S.nav) return calmRoute(true).replace(/<\/div>$/, `${pageDots()}</div>`);
  const last = trips[0];
  const head = `${topBar()}<div class="ph-head"><div class="ph-clock">${clock(S.now)} <span>${dayText(S.now)}${S.weather ? ` · ${Math.round(S.weather.tempC)}° ${esc(S.weather.label)}` : ''}</span></div>
    <div class="ph-last">${last ? `Last drive: score ${Math.round(last.score)} · ${km(last.distanceKm)} km` : esc(S.road?.roadName || (S.fix ? 'Ready to drive' : 'Waiting for GPS…'))}</div></div>`;
  const extra = places.favourites[0] ? placeTile('star', places.favourites[0].name, places.favourites[0], 'fav', 'fav0') : '';
  return `<div class="calm parked">${head}
    <button class="where" data-act="search">${icon('search', 24)}<span>Where to?</span></button>
    <div class="ptiles">${placeTile('home', 'Home', places.home, 'setHome')}${placeTile('work', 'Work', places.work, 'setWork')}${extra}</div>
    ${S.locationDenied ? '<div class="ph-note" style="color:var(--warn)">Location is off for Safari. Settings → Privacy → Location Services → Safari Websites → While Using.</div>' : ''}${strip()}${pageDots()}</div>`;
}
const tile = (l, v, u) => `<div class="tile"><div class="label">${l}</div><div class="big">${v}${u ? `<span class="unit">${u}</span>` : ''}</div></div>`;
function shortcut(ic, label, place, purpose, key) {
  return `<button class="short" data-act="${place ? 'goSaved' : 'searchFor'}" data-key="${key || ic}" data-purpose="${purpose}">${icon(ic, 20)}<span class="ellip">${place ? esc(label) : 'Set ' + esc(label)}</span></button>`;
}

function locationView() {
  const c = S.car, f = S.fix, lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null;
  const alt = known(c?.altitudeM) ?? f?.altitude ?? null, grade = known(c?.gradePct);
  let gradeHtml = '';
  if (grade != null) {
    const band = Kit.gradeBand(grade), pct = Math.round(grade);
    const bg = band === 'STEEP' ? 'var(--bad)' : band === 'MODERATE' ? '#F5B400' : 'var(--panel2)';
    gradeHtml = `<span class="pill" style="background:${bg};color:${band === 'FLAT' ? 'var(--text)' : '#000'}">${band === 'FLAT' ? 'Flat road' : pct > 0 ? `+${pct}% climbing` : `${pct}% descending`}</span>`;
  }
  let sun = '';
  if (f) { const t = Kit.sunTimes(Date.now(), f.lat, f.lon); if (t.length === 2) sun = `Sunrise ${clock(new Date(t[0]))} · Sunset ${clock(new Date(t[1]))}`; }
  const night = isNight();
  return `<div class="sky">
    <div class="row" style="align-items:flex-start;justify-content:space-between">
      <div class="glass row" style="gap:14px"><div><div class="big" style="font-size:clamp(44px,15vh,60px)">${Math.round(speedKmh())}</div>
        <div class="row" style="gap:10px;margin-top:4px"><span class="muted">km/h</span>${f?.course != null ? `<b>${compass(f.course)} ${Math.round(f.course)}°</b>` : ''}</div>
        <div class="muted" style="font-size:14px;margin-top:4px">${motion.a > -0.05 ? '+' : '−'}${Math.abs(motion.a).toFixed(1)} m/s² · brake peak ${motion.peakBrake.toFixed(1)}</div></div>${lim ? limitSign(lim) : ''}</div>
      <div class="row" style="align-items:flex-start;gap:16px"><span style="color:${night ? '#D8DEE6' : '#FFC93C'}">${icon(night ? 'moon' : 'sun', 44, 1.6)}</span>
        <div style="text-align:right"><div><span class="muted">Altitude </span><span class="big" style="font-size:clamp(36px,12vh,50px)">${alt != null ? Math.round(alt) : '–'}</span><span class="unit" style="font-size:22px">m</span></div>
        ${alt != null && S.startAlt != null ? `<div style="font-size:15px;margin:4px 0 6px">${(alt - S.startAlt >= 0 ? '+' : '') + Math.round(alt - S.startAlt)} m since you set off</div>` : ''}${gradeHtml}</div></div>
    </div>
    <div class="grow" style="display:flex;align-items:center;justify-content:center">${S.nav?.state ? `<div style="width:min(560px,100%)">${turnCard(false)}</div>` : ''}</div>
    <div class="row loc-bottom" style="align-items:stretch">
      <div class="glass" style="width:clamp(180px,26%,250px);flex:none">${S.weather ? `<div class="row" style="align-items:baseline"><span class="big" style="font-size:34px">${Math.round(S.weather.tempC)}°</span><b style="font-size:19px">${esc(S.weather.label)}</b></div>${S.weather.wet ? '<div style="color:var(--warn);font-weight:600;font-size:15px">Wet roads: leave more room</div>' : ''}` : '<b class="muted" style="font-size:19px">Weather</b>'}
        ${sun ? `<div class="muted" style="font-size:15px;margin-top:4px">${sun}</div>` : ''}${S.road?.roadName ? `<div class="ellip" style="font-weight:600;margin-top:4px">${esc(S.road.roadName)}</div>` : ''}</div>
      <button class="glass" style="width:clamp(200px,30%,260px);flex:none;text-align:center" data-act="tiltTap"><div data-tilt="normal">${tiltCars(tilt.read())}</div></button>
      <div class="glass grow" style="height:clamp(110px,34vh,140px);display:flex;flex-direction:column;min-width:0"><div class="label">Height on this drive</div>
        <div class="grow" style="min-height:0;margin-top:6px">${S.altTrail.length > 1 ? lineChart(S.altTrail.map((p) => [p.km, p.alt]), 'var(--good)', 'km', 'm') : '<div class="muted" style="padding-top:20px;text-align:center">The height profile draws as you drive.</div>'}</div></div>
    </div></div>`;
}

/** A simple filled line chart as SVG; viewBox scales to the box. */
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
  else body = `<div class="card set"><h3>Speedo Car for iPhone (web) 0.2</h3><p>Same engine as the Android head unit and the iOS app: routing guidance, car logic, driver score and trip insights are the shared Kotlin core, compiled to JavaScript. Routes by OSRM and places by Photon on OpenStreetMap; speed limits from OpenStreetMap; weather from Open-Meteo. Tilt, events and distance windows come from the earlier Speedo web app. GPL-3.0-or-later.</p></div>
    <div class="card set"><h3>Good to know</h3><p>No map and no music controls, by design. While you drive there is nothing to tap; menus come back after 15 seconds stopped. As a web app, Speedo only tracks while it's open on screen. Add it to the Home Screen (Share → Add to Home Screen) so it opens full screen like an app.</p></div>`;
  return `<div class="col set-nav" style="width:min(230px,30%)"><div class="title">Settings</div><div class="list" style="gap:6px">${SECTIONS.map((x) => `<button class="navbtn${x === s ? ' on' : ''}" data-act="section" data-s="${x}">${x}</button>`).join('')}</div></div>
    <div class="col grow list" style="gap:12px">${body}</div>`;
}

// ---------- Search panel ----------
let searchPurpose = 'go';
function openSearch(q = '', purpose = 'go') {
  searchPurpose = purpose;
  S.menuOpen = false; drawMenu();
  const el = $('#search');
  const title = { go: 'Where to?', setHome: 'Find your home address', setWork: 'Find your work address', fav: 'Find a place to save' }[purpose];
  el.innerHTML = `<div class="bar"><button class="back" data-act="closeSearch" aria-label="Back">‹</button>
    <form class="field" id="sform">${icon('search', 20)}<input id="q" type="search" enterkeyhint="search" autocomplete="off" placeholder="${title}" value="${esc(q)}"></form></div>
    <div id="lock" style="color:var(--warn)" hidden>Typing is locked while driving. Pick a saved place.</div>
    <div class="cols"><div class="list" id="results"></div><div class="list saved-col" style="width:min(320px,40%);flex:none" id="saved"></div></div>`;
  el.hidden = false;
  const saved = [];
  if (places.home) saved.push(['home', { ...places.home, name: 'Home', sub: places.home.sub || places.home.name }]);
  if (places.work) saved.push(['work', { ...places.work, name: 'Work', sub: places.work.sub || places.work.name }]);
  places.favourites.forEach((f) => saved.push(['star', f]));
  places.recents.slice(0, 6).forEach((r) => saved.push(['clock', r]));
  const rowHtml = (p, ic) => {
    const d = S.fix ? dist(S.fix, p) : null;
    return `<button class="item" data-act="pick" data-p='${esc(JSON.stringify({ name: p.name, sub: p.sub || '', lat: p.lat, lon: p.lon }))}'><span style="color:var(--accent)">${icon(ic, 22)}</span>
      <div class="main"><div class="n ellip">${esc(p.name)}</div>${p.sub ? `<div class="s ellip">${esc(p.sub)}</div>` : ''}</div>
      <span class="muted" style="font-size:15px">${d == null ? '' : d < 1000 ? Math.round(d) + ' m' : km(d / 1000) + ' km'}</span></button>`;
  };
  $('#saved').innerHTML = saved.map(([ic, p]) => rowHtml(p, ic)).join('');
  const locked = speedKmh() > 10 && !S.demo;
  const input = $('#q');
  input.disabled = locked; $('#lock').hidden = !locked;
  const results = $('#results');
  const run = async () => {
    const t = input.value.trim();
    if (!t) return;
    const lower = t.toLowerCase();
    if (purpose === 'go' && (lower === 'home' || lower === 'work') && places[lower]) { pick(places[lower]); return; }
    results.innerHTML = '<div class="row muted" style="padding:8px"><div class="spin"></div>Searching…</div>';
    try {
      const found = await searchPlaces(t);
      results.innerHTML = found.length ? found.map((p) => rowHtml(p, 'pin')).join('') : '<div class="muted" style="padding:8px">No places found.</div>';
    } catch { results.innerHTML = '<div class="muted" style="padding:8px">Search needs the internet.</div>'; }
  };
  $('#sform').onsubmit = (e) => { e.preventDefault(); input.blur(); run(); };
  results.innerHTML = '<div class="muted" style="padding:8px">Type a place, an address or a business.</div>';
  if (q) run(); else if (!locked) setTimeout(() => input.focus(), 50);
}
function closeSearch() { $('#search').hidden = true; $('#search').innerHTML = ''; searchPurpose = 'go'; }
function pick(p) {
  const purpose = searchPurpose;
  closeSearch();
  if (purpose === 'setHome') { places.home = { name: 'Home', sub: p.name, lat: p.lat, lon: p.lon }; syncPlaces(); show('Home saved'); render(); return; }
  if (purpose === 'setWork') { places.work = { name: 'Work', sub: p.name, lat: p.lat, lon: p.lon }; syncPlaces(); show('Work saved'); render(); return; }
  if (purpose === 'fav') { if (!places.favourites.some((f) => same(f, p))) places.favourites.push(p); syncPlaces(); show('Saved to favourites'); render(); return; }
  if (S.screen !== 'location') S.screen = 'home';
  nav.start(p);
}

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
document.addEventListener('click', async (e) => {
  if (S.moving) return; // nothing to operate while driving
  voice.unlock(); wake.request(); chime.unlock();
  const b = e.target.closest('[data-act]');
  if (!b) return;
  const a = b.dataset.act;
  switch (a) {
    case 'search': openSearch(); break;
    case 'searchFor': openSearch('', b.dataset.purpose); break;
    case 'closeSearch': closeSearch(); break;
    case 'pick': pick(JSON.parse(b.dataset.p)); break;
    case 'goSaved': { const p = placeByKey(b.dataset.key); if (p) { if (S.screen !== 'location') S.screen = 'home'; nav.start(p); } break; }
    case 'remove': { const k = b.dataset.key; if (k === 'home') places.home = null; else if (k === 'work') places.work = null; else if (k.startsWith('fav')) places.favourites.splice(+k.slice(3), 1); else places.recents.splice(+k.slice(3), 1); syncPlaces(); render(); break; }
    case 'end': nav.stop(); break;
    case 'voice': settings.voiceOn = !settings.voiceOn; saveSettings(); render(); break;
    case 'page': S.page = +b.dataset.p; render(); break;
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
    case 'recToggle': if (S.recording) { tripRec.finish(); show('Drive saved'); } else { tripRec.startNow(); show('Recording'); } render(); break;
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
          const report = { app: 'Speedo Car web 0.2', exportedAt: new Date().toISOString(), trip: t, events: tripEvents(pts), route: settings.blur ? undefined : pts.map((p) => ({ t: new Date(p[0]).toISOString(), lat: p[1], lon: p[2], kmh: p[3] })) };
          await sendToGitHub(S.gh.repo, S.gh.token, `reports/speedo-trip-${new Date(t.start).toISOString().replace(/[:.]/g, '-')}.json`, JSON.stringify(report, null, 1), 'Speedo trip report');
        }
        show('Sent to GitHub');
      } catch (err) { show(String(err.message || err)); }
      break;
    }
  }
});
document.addEventListener('input', (e) => {
  const el = e.target;
  if (el.dataset.key === 'driver') { settings.driver = el.value.trim().slice(0, 16) || 'Me'; saveSettings(); }
  if (el.dataset.gh) { S.gh[el.dataset.gh] = el.value.trim(); if (el.dataset.gh === 'repo') store.set('ghRepo', S.gh.repo); }
});
// Swipe left / right on the home screen for the second page (not while driving).
let swipeX = null;
$('#screen').addEventListener('touchstart', (e) => { swipeX = e.touches.length === 1 ? e.touches[0].clientX : null; }, { passive: true });
$('#screen').addEventListener('touchend', (e) => {
  if (swipeX == null || S.moving) return;
  const dx = e.changedTouches[0].clientX - swipeX; swipeX = null;
  if (Math.abs(dx) > 70) { S.page = dx < 0 ? 1 : 0; render(); }
}, { passive: true });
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
const wake = {
  lock: null,
  async request() {
    if (!('wakeLock' in navigator) || this.lock || document.visibilityState !== 'visible') return;
    try { this.lock = await navigator.wakeLock.request('screen'); this.lock.addEventListener('release', () => (this.lock = null)); } catch {}
  },
};
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') wake.request(); });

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
function boot() {
  const p = (k) => params.get(k);
  if (p('theme')) settings.theme = p('theme');
  if (p('set')) for (const kv of p('set').split(',')) { const [k, v] = kv.split(':'); settings[k] = v === 'true' ? true : v === 'false' ? false : /^-?\d+$/.test(v) ? +v : v; }

  if (p('screen')) S.screen = p('screen');
  if (p('page')) S.page = +p('page') || 0;
  if (p('settings')) S.settingsSection = p('settings');
  tilt.init();
  setInterval(() => {
    if (S.moving) { render(); return; } // the drive screen has nothing to tap, so redraw freely
    document.querySelectorAll('[data-tilt]').forEach((el) => { el.innerHTML = tiltCars(tilt.read(), el.dataset.tilt); });
  }, 250);
  render();
  if (!store.get('classicImported', false)) importClassic(false);
  const auto = store.get('started', false) || params.has('nostart') || p('demo');
  if (auto) begin(); else { $('#start').hidden = false; $('#go').onclick = begin; }
  (async () => {
    if (p('demo') === 'trips' || p('demo') === 'all') await demo.seedTrips();
    if (p('demo') === 'drive' || p('demo') === 'all') demo.start();
    if (p('search')) openSearch(p('search'));
    if (p('practice')) demo.practice(p('practice'));
    if (p('tiltdemo')) tilt.demo();
    render();
  })();
  if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js', { scope: './' }).catch(() => {});
}
boot();
