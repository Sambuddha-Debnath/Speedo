import { getTrips, getSamples } from '../storage/trip-store.js';

// One local log of every trip, grouped by date, then by trip start time.
// It combines both on-phone stores: the analytics database (IndexedDB) and the older trip list
// (localStorage "speedo.trips"). A trip found in both is shown once.
// Each point has the time, coordinates and altitude (plus speed and GPS accuracy).
// Everything stays in this phone's IndexedDB; nothing is uploaded.

const $ = id => document.getElementById(id);
const pad = n => String(n).padStart(2, '0');
const dayKey = t => { const d = new Date(t); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`; };
const clock = t => { const d = new Date(t); return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`; };
const dayLabel = t => new Date(t).toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' });
const num = (v, digits) => (Number.isFinite(v) ? v.toFixed(digits) : '');

function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

function points(samples) {
  return samples
    .filter(s => Number.isFinite(s.gps?.latitude) && Number.isFinite(s.gps?.longitude))
    .map(s => ({
      t: s.timestamp,
      lat: s.gps.latitude,
      lon: s.gps.longitude,
      alt: s.vehicle?.altitude ?? null,
      kmh: s.vehicle?.speed ?? null,
      acc: s.gps?.accuracy ?? null
    }));
}

function distanceKm(pts) {
  let m = 0;
  const r = Math.PI / 180;
  for (let i = 1; i < pts.length; i++) {
    const a = pts[i - 1], b = pts[i];
    if (a.acc > 40 || b.acc > 40) continue;
    const x = (b.lat - a.lat) * r, y = (b.lon - a.lon) * r;
    const h = Math.sin(x / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin(y / 2) ** 2;
    m += 2 * 6371000 * Math.asin(Math.sqrt(h));
  }
  return m / 1000;
}

function altRange(pts) {
  const alts = pts.map(p => p.alt).filter(Number.isFinite);
  if (!alts.length) return 'altitude –';
  return `${Math.round(Math.min(...alts))}–${Math.round(Math.max(...alts))} m`;
}

function table(pts) {
  if (!pts.length) return '<p class="ai-muted" style="padding:8px 12px">No GPS points in this trip.</p>';
  const rows = pts.map(p => `<tr><td>${clock(p.t)}</td><td>${num(p.lat, 6)}</td><td>${num(p.lon, 6)}</td><td>${Number.isFinite(p.alt) ? Math.round(p.alt) : '–'}</td><td>${Number.isFinite(p.kmh) ? Math.round(p.kmh) : '–'}</td></tr>`).join('');
  return `<table><thead><tr><th>Time</th><th>Latitude</th><th>Longitude</th><th>Alt (m)</th><th>km/h</th></tr></thead><tbody>${rows}</tbody></table>`;
}

function legacyTrips() {
  try { return JSON.parse(localStorage.getItem('speedo.trips') || '[]'); } catch { return []; }
}

// Every trip on this phone, newest first, each listed once.
async function allTrips() {
  let dbTrips = [];
  try { dbTrips = await getTrips(); } catch (error) { console.error('Analytics trip store unavailable', error); }
  const list = dbTrips.map(t => ({ ...t, source: 'db' }));
  for (const t of legacyTrips()) {
    if (!t || !Array.isArray(t.p)) continue;
    const dup = list.some(x => x.tripId === `legacy-${t.id}` || Math.abs(x.startTime - t.s) < 3000);
    if (!dup) list.push({ tripId: `legacy-${t.id}`, startTime: t.s, endTime: t.e, status: 'completed', simulated: !!t.sim, totalSamples: t.p.length, source: 'legacy', legacy: t });
  }
  return list.sort((a, b) => b.startTime - a.startTime);
}

async function tripPoints(trip) {
  if (trip.source === 'legacy') {
    // rows: [unix seconds, lat, lon, km/h, altitude or '', accuracy]
    return trip.legacy.p.map(r => ({ t: Number(r[0]) * 1000, lat: Number(r[1]), lon: Number(r[2]), alt: r[4] === '' ? null : Number(r[4]), kmh: Number(r[3]), acc: Number(r[5]) }))
      .filter(p => Number.isFinite(p.lat) && Number.isFinite(p.lon));
  }
  const pts = points(await getSamples(trip.tripId));
  if (pts.length) return pts;
  // fall back to the older list if the analytics copy has no points
  const old = legacyTrips().find(t => Array.isArray(t.p) && Math.abs(t.s - trip.startTime) < 3000);
  return old ? tripPoints({ source: 'legacy', legacy: old }) : pts;
}

let cache = [];

async function render() {
  const list = $('logList');
  const stat = $('logStat');
  if (!list) return;
  const trips = await allTrips();
  cache = trips;
  const total = trips.reduce((n, t) => n + (t.totalSamples || 0), 0);
  stat.textContent = trips.length ? `One log, ${trips.length} trips · about ${total} points. Tap a trip to see its points.` : 'No trips yet. Tap Start on the dashboard to record one.';
  let html = '';
  let lastDay = '';
  for (const trip of trips) {
    const day = dayKey(trip.startTime);
    if (day !== lastDay) {
      html += `<div class="log-day">${escapeHtml(dayLabel(trip.startTime))}</div>`;
      lastDay = day;
    }
    const end = trip.endTime ? clock(trip.endTime) : (trip.status === 'recording' ? 'recording' : '…');
    const tags = [trip.simulated ? 'simulation' : '', trip.driver && trip.driver !== 'Me' ? trip.driver : ''].filter(Boolean).join(' · ');
    html += `<details class="log-trip" data-trip="${escapeHtml(trip.tripId)}"><summary><b>${clock(trip.startTime)} → ${escapeHtml(end)}</b><span>${trip.totalSamples || 0} points${tags ? ' · ' + escapeHtml(tags) : ''}</span></summary><div class="log-pts">Loading…</div></details>`;
  }
  list.innerHTML = html;
}

async function expand(details) {
  const box = details.querySelector('.log-pts');
  if (box.dataset.loaded) return;
  box.dataset.loaded = '1';
  try {
    const trip = cache.find(t => t.tripId === details.dataset.trip);
    const pts = trip ? await tripPoints(trip) : [];
    const span = details.querySelector('summary span');
    span.textContent = `${pts.length} points · ${distanceKm(pts).toFixed(2)} km · ${altRange(pts)}`;
    box.innerHTML = table(pts);
  } catch (error) {
    box.textContent = 'Could not load this trip.';
    console.error(error);
  }
}

async function collect() {
  const trips = (await allTrips()).sort((a, b) => a.startTime - b.startTime);
  const out = [];
  for (const trip of trips) out.push({ trip, pts: await tripPoints(trip) });
  return out;
}

function save(name, text, type) {
  const file = new File([text], name, { type });
  if (navigator.canShare && navigator.canShare({ files: [file] })) {
    navigator.share({ files: [file], title: name }).catch(() => {});
    return;
  }
  const a = document.createElement('a');
  a.href = URL.createObjectURL(file);
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
}

const stamp = () => new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-');

async function exportCsv() {
  const all = await collect();
  let csv = 'date,time,trip_start,latitude,longitude,altitude_m,speed_kmh,accuracy_m,simulated\n';
  for (const { trip, pts } of all) {
    const start = `${dayKey(trip.startTime)} ${clock(trip.startTime)}`;
    for (const p of pts) csv += `${dayKey(p.t)},${clock(p.t)},${start},${num(p.lat, 6)},${num(p.lon, 6)},${num(p.alt, 1)},${num(p.kmh, 1)},${num(p.acc, 0)},${trip.simulated ? 1 : 0}\n`;
  }
  save(`speedo-trip-log-${stamp()}.csv`, csv, 'text/csv');
}

async function exportJson() {
  const all = await collect();
  const days = {};
  for (const { trip, pts } of all) {
    const key = dayKey(trip.startTime);
    (days[key] ||= []).push({
      start: new Date(trip.startTime).toISOString(),
      end: trip.endTime ? new Date(trip.endTime).toISOString() : null,
      simulated: !!trip.simulated,
      driver: trip.driver || null,
      points: pts.map(p => ({ time: new Date(p.t).toISOString(), lat: p.lat, lon: p.lon, altitude_m: p.alt, speed_kmh: p.kmh, accuracy_m: p.acc }))
    });
  }
  save(`speedo-trip-log-${stamp()}.json`, JSON.stringify({ app: 'speedo', exported: new Date().toISOString(), days }, null, 1), 'application/json');
}

const report = error => {
  console.error('Trip log failed', error);
  window.dispatchEvent(new CustomEvent('speedo:notice', { detail: 'Trip log could not be read from this device.' }));
};

window.addEventListener('speedo:log-open', () => { render().catch(report); });
window.addEventListener('speedo-ai-trip-state', () => { if ($('scrLog')?.classList.contains('open')) render().catch(report); });
$('logList')?.addEventListener('toggle', event => { if (event.target.open) expand(event.target); }, true);
$('logCsv')?.addEventListener('click', () => exportCsv().catch(report));
$('logJson')?.addEventListener('click', () => exportJson().catch(report));
