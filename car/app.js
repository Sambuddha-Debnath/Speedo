// Speedo Car for iPhone (web). Ported from the SwiftUI app: same screens, same engine (the shared
// Kotlin core compiled to JavaScript in engine/), no map and no music controls.
// Test hooks (URL): ?screen=home|location|trips|places|settings &demo=drive|trips &theme=day|night
// &search=text &settings=Voice|Display|Trips|Alerts|Demo|About &nostart=1
import * as Engine from './engine/speedo-shared.js';

const { WebCar, WebRouteBuilder, WebPlaces, WebTrip, WebRoads } = Engine;
const Kit = Engine.Kit.getInstance ? Engine.Kit.getInstance() : Engine.Kit;
const UA = 'SpeedoCar-web/0.1 (personal car display)';
const params = new URLSearchParams(location.search);

// ---------- State ----------
const S = {
  screen: 'home', menuOpen: false, fix: null, car: null, road: null, nav: null, weather: null,
  altTrail: [], startAlt: null, demo: false, moving: false, recording: false, now: new Date(), locationDenied: false,
  tripRange: 0, selectedTrip: null, settingsSection: 'Voice',
};
const store = {
  get(k, d) { try { const v = localStorage.getItem('speedo.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem('speedo.' + k, JSON.stringify(v)); } catch {} },
};
const settings = Object.assign({ voiceOn: true, accent: 'en-IN', theme: 'auto', colour: 'blue', autoRecord: true, cameraAlerts: true }, store.get('settings', {}));
const saveSettings = () => store.set('settings', settings);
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
const ACCENTS = { blue: ['#4DA3FF', '#0A66D8'], teal: ['#2EC4B6', '#0E8F84'], orange: ['#FF8A3D', '#E0621B'], purple: ['#A78BFA', '#7C4DDB'], green: ['#3DDC84', '#15803D'] };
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
function startGps() {
  if (!('geolocation' in navigator) || watchId != null) return;
  watchId = navigator.geolocation.watchPosition((p) => {
    if (S.demo) return;
    const c = p.coords;
    onFix({
      lat: c.latitude, lon: c.longitude,
      speedKmh: c.speed != null && c.speed >= 0 ? c.speed * 3.6 : null,
      course: c.heading != null && c.heading >= 0 && !Number.isNaN(c.heading) ? c.heading : null,
      altitude: c.altitude ?? null, accuracy: c.accuracy ?? null, time: p.timestamp || Date.now(),
    });
  }, (e) => { if (e.code === 1) { S.locationDenied = true; render(); } }, { enableHighAccuracy: true, maximumAge: 0, timeout: 20000 });
}

function onFix(f) {
  S.fix = f;
  S.now = new Date(f.time);
  if (!S.demo) store.set('lastFix', { lat: f.lat, lon: f.lon });
  S.car = car.feed(f.time, f.lat, f.lon, f.speedKmh ?? NaN, f.course ?? NaN, f.altitude ?? NaN, f.accuracy ?? NaN);
  roads.onFix(f);
  nav.onFix(f);
  tripRec.onFix(f);
  driving.onFix(f);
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
function driveView() {
  const n = S.nav, lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null, v = Math.round(speedKmh());
  const over = lim && v > lim + 3;
  const left = `<div class="dv-speed${over ? ' over' : ''}"><div class="dv-v">${v}</div><div class="dv-u">km/h</div>
    ${lim ? `<div class="row" style="justify-content:center;gap:12px;margin-top:6px">${limitSign(lim)}<span class="dv-note">${over ? 'Slow down' : 'Speed limit'}</span></div>` : ''}</div>`;
  let right;
  const st = n?.state;
  if (n && st && (n.phase === 'guiding' || n.phase === 'arrived')) {
    const arrived = n.phase === 'arrived';
    right = `<div class="dv-turn">${icon(arrived ? 'ARRIVE' : st.nextKind, 110, 2.6)}
      <div class="dv-dist">${arrived ? 'Arrived' : esc(st.distanceText)}</div>
      <div class="dv-road">${esc(arrived ? n.dest.name : st.nextInstruction)}</div></div>
      ${!arrived && n.arrival ? `<div class="dv-eta">Arrive <b>${clock(n.arrival)}</b> · ${mins(st.remainingS)}</div>` : ''}`;
  } else if (n) {
    right = `<div class="dv-turn"><div class="dv-road">${esc(n.message || 'Finding a route…')}</div></div>`;
  } else {
    right = `<div class="dv-turn"><div class="dv-dist">${clock(S.now)}</div><div class="dv-road">${esc(S.road?.roadName || '')}</div></div>
      <div class="dv-eta">Trip ${km(S.car?.tripKm ?? 0)} km</div>`;
  }
  return `<div class="drive">${left}<div class="dv-right">${right}</div></div>`;
}
const speedKmh = () => known(S.car?.speedKmh) ?? S.fix?.speedKmh ?? 0;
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
  return { guide: g, line };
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
      Object.assign(S.nav, { phase: 'guiding', guide: best.guide, line: best.line, message: null, state: null });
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
    if (!settings.autoRecord) return;
    const v = f.speedKmh ?? 0;
    if (!S.recording) { if (v < 8) return; S.recording = true; this.points = []; car.resetTrip(); }
    if (v >= 3) this.lastMoving = f.time;
    const lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null;
    this.points.push([f.time, f.lat, f.lon, f.speedKmh, f.course, f.accuracy, f.altitude, lim]);
    if (f.time - this.lastMoving > 180000) this.finish();
  },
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
async function saveTrip(pts, to) {
  if (pts.length < 30) return null;
  const s = toTrip(pts).summary(placeBook);
  if (s.sampleCount < 30 || s.distanceKm < 0.3) return null;
  const id = pts[0][0];
  const rec = { id, start: id, end: pts[pts.length - 1][0], distanceKm: s.distanceKm, totalMin: s.totalMin, movingMin: s.movingMin, trafficMin: s.trafficMin, avgKmh: s.avgKmh, topKmh: s.topKmh, score: s.score, scoreLabel: s.scoreLabel, control: s.control, hardBrakes: s.hardBrakes, headline: s.headline, from: s.startName, to: s.endName || to || '' };
  await db.put(id, pts);
  trips = [rec, ...trips.filter((t) => t.id !== id)].sort((a, b) => b.start - a.start);
  store.set('trips', trips);
  render();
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
  stop() { clearInterval(this.timer); this.timer = null; tripRec.finish(); S.demo = false; render(); },
  inject(lat, lon, kmh, bearing, alt = 905) { onFix({ lat, lon, speedKmh: kmh, course: bearing, altitude: alt, accuracy: 5, time: this.sim }); },
  step() {
    this.ticks++; this.sim += 1000;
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
  const views = { home: homeView, location: locationView, trips: tripsView, places: placesView, settings: settingsView };
  if (S.moving) { $('#screen').innerHTML = driveView(); return; }
  $('#screen').innerHTML = (views[S.screen] || homeView)();
  if (S.screen === 'trips') drawTripChart();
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
function homeView() {
  const n = S.nav, c = S.car, lim = S.road && S.road.limitKmh > 0 ? S.road.limitKmh : null, v = Math.round(speedKmh());
  const over = lim && v > lim + 3;
  let left = `<div class="clock"><span class="t">${clock(S.now)}</span><span class="d">${dayText(S.now)}</span>
    ${S.demo ? '<span class="demo">DEMO DATA</span>' : ''}
    ${n ? `<button class="iconbtn" data-act="voice">${icon(settings.voiceOn ? 'speaker' : 'mute', 22)}</button>` : ''}</div>`;
  if (n) {
    left += turnCard(true);
    left += `<div class="row" style="align-items:stretch">${n.state && n.arrival ? `<div class="card grow" style="padding:14px"><div class="arrive ellip">Arrive ${clock(n.arrival)}</div>
      <div class="muted ellip" style="font-size:17px;margin-top:6px">${mins(n.state.remainingS)} · ${km(n.state.remainingM / 1000)} km</div></div>` : '<div class="grow"></div>'}
      <button class="end" data-act="end">${icon('x', 26, 3)}End</button></div>`;
  } else {
    const road = S.road?.roadName || (S.fix ? 'Ready to drive' : 'Waiting for GPS…');
    left += `<div class="card" style="min-height:110px"><div class="ellip" style="font-size:24px;font-weight:700">${esc(road)}</div>
      <div class="row muted" style="font-size:16px;margin-top:8px">${S.weather ? `${icon(S.weather.wet ? 'clock' : isNight() ? 'moon' : 'sun', 18)}<span>${Math.round(S.weather.tempC)}° ${esc(S.weather.label)}</span>` : ''}
      ${S.fix?.course != null && (S.fix.speedKmh ?? 0) > 3 ? `<span>${compass(S.fix.course)} ${Math.round(S.fix.course)}°</span>` : ''}</div>
      ${S.locationDenied ? '<div style="color:var(--warn);font-size:14px;margin-top:6px">Location is off for Safari. Settings → Privacy → Location Services → Safari Websites → While Using.</div>' : ''}</div>
      <button class="where" data-act="search">${icon('search', 22)}<span>Where to?</span></button>`;
  }
  let right = `<div class="row" style="justify-content:center;gap:14px"><div class="speed${over ? ' over' : ''}"><div class="big v">${v}</div><div class="muted" style="font-size:15px">km/h</div></div>${lim ? limitSign(lim) : ''}</div>
    <div class="row">${tile('Trip', km(c?.tripKm ?? 0), 'km')}${tile('Average', (c?.averageKmh ?? 0).toFixed(0), 'km/h')}</div>`;
  right += n
    ? `<div class="row">${tile('Top', (c?.maxKmh ?? 0).toFixed(0), 'km/h')}${tile('Hard brakes', c?.harshBraking ?? 0, '')}</div>`
    : `<div class="row">${shortcut('home', 'Home', places.home, 'setHome')}${shortcut('work', 'Work', places.work, 'setWork')}${places.favourites[0] ? shortcut('star', places.favourites[0].name, places.favourites[0], 'fav', 'fav0') : ''}</div>`;
  return `<div class="col grow">${left}</div><div class="col" style="width:min(350px,42%)">${right}</div>`;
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
        <div class="row" style="gap:10px;margin-top:4px"><span class="muted">km/h</span>${f?.course != null ? `<b>${compass(f.course)} ${Math.round(f.course)}°</b>` : ''}</div></div>${lim ? limitSign(lim) : ''}</div>
      <div class="row" style="align-items:flex-start;gap:16px"><span style="color:${night ? '#D8DEE6' : '#FFC93C'}">${icon(night ? 'moon' : 'sun', 44, 1.6)}</span>
        <div style="text-align:right"><div><span class="muted">Altitude </span><span class="big" style="font-size:clamp(36px,12vh,50px)">${alt != null ? Math.round(alt) : '–'}</span><span class="unit" style="font-size:22px">m</span></div>
        ${alt != null && S.startAlt != null ? `<div style="font-size:15px;margin:4px 0 6px">${(alt - S.startAlt >= 0 ? '+' : '') + Math.round(alt - S.startAlt)} m since you set off</div>` : ''}${gradeHtml}</div></div>
    </div>
    <div class="grow" style="display:flex;align-items:center;justify-content:center">${S.nav?.state ? `<div style="width:min(560px,100%)">${turnCard(false)}</div>` : ''}</div>
    <div class="row" style="align-items:stretch">
      <div class="glass" style="width:270px;flex:none">${S.weather ? `<div class="row" style="align-items:baseline"><span class="big" style="font-size:34px">${Math.round(S.weather.tempC)}°</span><b style="font-size:19px">${esc(S.weather.label)}</b></div>${S.weather.wet ? '<div style="color:var(--warn);font-weight:600;font-size:15px">Wet roads: leave more room</div>' : ''}` : '<b class="muted" style="font-size:19px">Weather</b>'}
        ${sun ? `<div class="muted" style="font-size:15px;margin-top:4px">${sun}</div>` : ''}${S.road?.roadName ? `<div class="ellip" style="font-weight:600;margin-top:4px">${esc(S.road.roadName)}</div>` : ''}</div>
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

function shownTrips() {
  const now = Date.now(), lim = [7, 31, Infinity][S.tripRange] * 86400000;
  return trips.filter((t) => now - t.start < lim);
}
function tripsView() {
  const list = shownTrips();
  const cur = list.find((t) => t.id === S.selectedTrip) || list[0];
  const total = list.reduce((a, t) => a + t.distanceKm, 0), tm = list.reduce((a, t) => a + t.totalMin, 0);
  const rows = list.map((t) => `<button class="item${cur && t.id === cur.id ? ' sel' : ''}" data-act="pickTrip" data-id="${t.id}">
    <div class="score">${t.score >= 0 ? t.score : '–'}</div>
    <div class="main"><div class="n ellip">${esc(tripTitle(t))}</div><div class="s ellip">${whenShort(new Date(t.start))} · ${Math.round(t.totalMin)} min · ${t.hardBrakes > 0 ? `${t.hardBrakes} hard brake${t.hardBrakes === 1 ? '' : 's'}` : `${Math.round(t.trafficMin)} in traffic`}</div></div>
    <div><span class="big" style="font-size:24px">${km(t.distanceKm)}</span><span class="unit">km</span></div></button>`).join('');
  const left = `<div class="row" style="justify-content:space-between"><div class="title">Trips</div>
      <div class="seg" style="width:230px">${['Week', 'Month', 'All'].map((l, i) => `<button class="${S.tripRange === i ? 'on' : ''}" data-act="range" data-i="${i}">${l}</button>`).join('')}</div></div>
    <div class="card"><div class="row" style="align-items:baseline;gap:6px"><span class="big" style="font-size:clamp(30px,10vh,40px)">${km(total)}</span><span class="muted">km ·</span>
      <span class="big" style="font-size:clamp(30px,10vh,40px)">${Math.floor(Math.round(tm) / 60)}:${pad(Math.round(tm) % 60)}</span><span class="muted">h</span></div>
      <div style="color:var(--good);font-weight:600;margin-top:6px">${list.length} drive${list.length === 1 ? '' : 's'}</div></div>
    ${list.length ? `<div class="list">${rows}</div>` : `<div class="card"><b style="font-size:20px">No drives yet</b><p class="muted">Drives record themselves above 8 km/h and save after 3 minutes parked. Settings → Demo adds sample trips.</p></div>`}`;
  const right = cur ? `<div class="card col grow" style="min-height:0;padding:14px"><div class="ellip" style="font-size:18px;font-weight:600">${esc(tripTitle(cur))} · ${whenShort(new Date(cur.start))}</div>
      <div class="grow" id="tripchart" style="min-height:0"></div></div>
    <div class="row">${stat('Distance', km(cur.distanceKm), 'km')}${stat('Time', Math.round(cur.totalMin), 'min')}</div>
    <div class="row">${stat('In traffic', Math.round(cur.trafficMin), 'min')}${stat('Top', Math.round(cur.topKmh), 'km/h')}</div>
    <div class="row" style="padding:0 6px"><span class="muted ellip grow" style="font-size:15px">${esc(cur.headline)}${cur.control >= 0 ? ` · smoothness ${cur.control}` : ''}</span>
      <button style="color:var(--accent);font-weight:600" data-act="gpx" data-id="${cur.id}">${icon('share', 18)} GPX</button></div>` : '';
  return `<div class="col" style="width:min(360px,45%)">${left}</div><div class="col grow">${right}</div>`;
}
const stat = (l, v, u) => `<div class="stat"><div class="l">${l}</div><div class="big">${v}<span class="unit">${u}</span></div></div>`;
let chartFor = null;
async function drawTripChart() {
  const list = shownTrips(), cur = list.find((t) => t.id === S.selectedTrip) || list[0];
  const box = $('#tripchart');
  if (!cur || !box) return;
  const id = cur.id;
  chartFor = id;
  const pts = await db.get(id);
  if (chartFor !== id || !pts.length) return;
  const step = Math.max(1, Math.floor(pts.length / 300)), t0 = pts[0][0], out = [];
  for (let i = 0; i < pts.length; i += step) {
    const chunk = pts.slice(i, i + step).map((p) => p[3]).filter((v) => v != null);
    out.push([(pts[i][0] - t0) / 60000, chunk.length ? chunk.reduce((a, b) => a + b, 0) / chunk.length : 0]);
  }
  const el = $('#tripchart');
  if (el) el.innerHTML = lineChart(out, 'var(--accent)', 'min', 'km/h');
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
  const right = `<div class="hdr" style="padding-top:14px">Recent</div><div class="list">${places.recents.length ? places.recents.map((r, i) => row(r, 'clock', 'rec' + i, 'rec' + i)).join('') : '<div class="muted" style="padding:8px">Places you drive to show up here.</div>'}</div>`;
  return `<div class="col grow">${left}</div><div class="col grow">${right}</div>`;
}
function placeByKey(k) {
  if (k === 'home') return places.home;
  if (k === 'work') return places.work;
  if (k.startsWith('fav')) return places.favourites[+k.slice(3)];
  if (k.startsWith('rec')) return places.recents[+k.slice(3)];
  return null;
}

const SECTIONS = ['Voice', 'Display', 'Trips', 'Alerts', 'Demo', 'About'];
function settingsView() {
  const sw = (key, label, note) => `<div class="card set"><button class="toggle" style="width:100%" data-act="toggle" data-key="${key}"><span>${label}</span><span class="sw${settings[key] ? ' on' : ''}"></span></button>${note ? `<p>${note}</p>` : ''}</div>`;
  const seg = (key, opts) => `<div class="seg">${opts.map(([v, l]) => `<button class="${settings[key] === v ? 'on' : ''}" data-act="set" data-key="${key}" data-v="${v}">${l}</button>`).join('')}</div>`;
  const s = S.settingsSection;
  let body = '';
  if (s === 'Voice') body = sw('voiceOn', 'Spoken directions', 'Turn prompts play through the iPhone speaker or the car when it is connected over Bluetooth.')
    + `<div class="card set"><h3>Accent</h3>${seg('accent', [['en-IN', 'English (India)'], ['en-GB', 'English (UK)'], ['en-US', 'English (US)']])}<div style="margin-top:10px"><button class="secondary" data-act="testVoice">Test the voice</button></div></div>`;
  else if (s === 'Display') body = `<div class="card set"><h3>Day and night</h3>${seg('theme', [['auto', 'Automatic (sunset)'], ['night', 'Night'], ['day', 'Day']])}</div>
    <div class="card set"><h3>Accent colour</h3><div class="row" style="gap:16px;padding:6px 4px">${Object.keys(ACCENTS).map((k) => `<button class="swatch${settings.colour === k ? ' on' : ''}" style="background:${ACCENTS[k][isNight() ? 0 : 1]}" data-act="set" data-key="colour" data-v="${k}" aria-label="${k}"></button>`).join('')}</div></div>
    <div class="card set"><h3>Screen</h3><p>Speedo keeps the screen on while it's open. Keep the iPhone on a charger in the car.</p></div>`;
  else if (s === 'Trips') body = sw('autoRecord', 'Record drives automatically', 'A drive starts above 8 km/h and is saved after 3 minutes parked. Drives stay on this iPhone (in Safari\'s storage).')
    + `<div class="card set"><div class="row"><button class="primary" data-act="endTrip" ${S.recording ? '' : 'disabled style="opacity:.5"'}>End this drive now</button><button class="secondary danger" data-act="deleteTrips">Delete all drives</button></div><p>${trips.length} drives saved</p></div>`;
  else if (s === 'Alerts') body = sw('cameraAlerts', 'Speed camera warnings', 'Speed limits and cameras come from OpenStreetMap. The speed turns red above the limit.');
  else if (s === 'Demo') body = `<div class="card set"><h3>Demo drive</h3><p>A simulated drive from MG Road to Lalbagh, Bengaluru, through Speedo's real routing, turn-by-turn, car logic and trip scoring. Marked DEMO DATA.</p>
    <div class="row" style="margin-top:10px"><button class="primary" data-act="demo">${S.demo ? 'Stop demo' : 'Start demo drive'}</button><button class="secondary" data-act="seed">Add sample trips</button></div></div>`;
  else body = `<div class="card set"><h3>Speedo Car for iPhone (web) 0.1</h3><p>Same engine as the Android head unit and the iOS app: routing guidance, car logic, driver score and trip insights are the shared Kotlin core, compiled to JavaScript. Routes by OSRM and places by Photon on OpenStreetMap; speed limits from OpenStreetMap; weather from Open-Meteo. GPL-3.0-or-later.</p></div>
    <div class="card set"><h3>Good to know</h3><p>No map and no music controls, by design. As a web app, Speedo only tracks while it's open on screen: if you lock the phone or switch apps, GPS pauses until you come back. Add it to the Home Screen (Share → Add to Home Screen) so it opens full screen like an app.</p></div>`;
  return `<div class="col" style="width:min(250px,32%)"><div class="title">Settings</div>${SECTIONS.map((x) => `<button class="navbtn${x === s ? ' on' : ''}" data-act="section" data-s="${x}">${x}</button>`).join('')}</div>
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
    <div class="cols"><div class="list" id="results"></div><div class="list" style="width:min(320px,40%);flex:none" id="saved"></div></div>`;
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
  voice.unlock(); wake.request();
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
    case 'screen': S.screen = b.dataset.s; S.menuOpen = false; drawMenu(); render(); break;
    case 'closeMenu': S.menuOpen = false; drawMenu(); break;
    case 'range': S.tripRange = +b.dataset.i; S.selectedTrip = null; render(); break;
    case 'pickTrip': S.selectedTrip = +b.dataset.id; render(); break;
    case 'gpx': await shareGpx(+b.dataset.id); break;
    case 'section': S.settingsSection = b.dataset.s; render(); break;
    case 'toggle': settings[b.dataset.key] = !settings[b.dataset.key]; saveSettings(); render(); break;
    case 'set': settings[b.dataset.key] = b.dataset.v; saveSettings(); render(); break;
    case 'testVoice': voice.speak("In 200 metres, turn right onto Queen's Road."); break;
    case 'endTrip': tripRec.finish(); show('Drive saved'); break;
    case 'deleteTrips': if (confirm('Delete all saved drives?')) { for (const t of trips) await db.del(t.id); trips = []; store.set('trips', trips); render(); } break;
    case 'demo': if (S.demo) demo.stop(); else { S.screen = 'home'; demo.start(); } break;
    case 'seed': await demo.seedTrips(); show('Sample trips added'); break;
  }
});
$('#edge').addEventListener('click', () => { if (S.moving) return; S.menuOpen = true; drawMenu(); });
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
function begin() {
  $('#start').hidden = true;
  store.set('started', true);
  voice.unlock(); wake.request();
  startGps();
}
function boot() {
  const p = (k) => params.get(k);
  if (p('theme')) settings.theme = p('theme');
  if (p('screen')) S.screen = p('screen');
  if (p('settings')) S.settingsSection = p('settings');
  render();
  const auto = store.get('started', false) || p('nostart') || p('demo');
  if (auto) begin(); else { $('#start').hidden = false; $('#go').onclick = begin; }
  (async () => {
    if (p('demo') === 'trips' || p('demo') === 'all') await demo.seedTrips();
    if (p('demo') === 'drive' || p('demo') === 'all') demo.start();
    if (p('search')) openSearch(p('search'));
    render();
  })();
  if ('serviceWorker' in navigator && location.protocol === 'https:') navigator.serviceWorker.register('sw.js', { scope: './' }).catch(() => {});
}
boot();
