import { getPlaces } from '../places/places.js';
import { getSamples } from '../storage/trip-store.js';

// Live map on the dashboard (CarPlay-style). Leaflet is bundled in vendor/leaflet.
// Tiles: CARTO "Voyager" (day) and "Dark Matter" (night), built on OpenStreetMap data.
// They look close to Google Maps and need no API key. The G button opens the real Google Maps app.

const $ = id => document.getElementById(id);
const TILES = {
  day: 'https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}{r}.png',
  night: 'https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png'
};
const ATTRIBUTION = '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> &copy; <a href="https://carto.com/attributions">CARTO</a>';
const MAX_ROUTE_POINTS = 5000;

let map = null;
let tiles = null;
let puck = null;
let route = null;
let routeHalo = null;
let followVehicle = true;
let currentFix = null;
let lastHeading = 0;
let tileTheme = null;
const placeMarkers = new Map();

function setStatus(message) {
  const status = $('mapStatus');
  if (status) status.textContent = message;
}

function theme() {
  return document.documentElement.dataset.theme === 'day' ? 'day' : 'night';
}

function puckIcon(heading) {
  return window.L.divIcon({
    className: 'puck-wrap',
    html: `<div class="puck" style="transform:rotate(${Number.isFinite(heading) ? heading : 0}deg)"><svg viewBox="0 0 30 30"><circle cx="15" cy="15" r="13" fill="#fff"/><circle cx="15" cy="15" r="10.5" fill="var(--route)"/><path d="M15 7.5l5 12-5-3-5 3z" fill="#fff"/></svg></div>`,
    iconSize: [30, 30],
    iconAnchor: [15, 15]
  });
}

function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, char => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  })[char]);
}

function setTiles() {
  if (!map) return;
  const wanted = theme();
  if (wanted === tileTheme) return;
  tileTheme = wanted;
  if (tiles) tiles.remove();
  tiles = window.L.tileLayer(TILES[wanted], { maxZoom: 19, subdomains: 'abcd', attribution: ATTRIBUTION, detectRetina: true });
  tiles.on('tileerror', () => setStatus(navigator.onLine ? 'Some map tiles could not load.' : 'Offline: map tiles unavailable. Your route is still recorded.'));
  tiles.addTo(map);
  tiles.bringToBack();
}

function setFollow(on) {
  followVehicle = on;
  $('mapRecenter')?.classList.toggle('on', on);
}

async function drawPlaces() {
  if (!map) return;
  const places = await getPlaces();
  const activeIds = new Set(places.map(place => place.placeId));
  for (const [id, marker] of placeMarkers) {
    if (!activeIds.has(id)) {
      marker.remove();
      placeMarkers.delete(id);
    }
  }
  places.forEach(place => {
    const point = [place.latitude, place.longitude];
    const existing = placeMarkers.get(place.placeId);
    if (existing) existing.setLatLng(point);
    else placeMarkers.set(place.placeId, window.L.circleMarker(point, { radius: 7, color: '#fff', weight: 2, fillColor: '#ea4335', fillOpacity: 1 }).addTo(map).bindPopup(escapeHtml(place.name)));
  });
}

function initializeMap() {
  if (map) return true;
  if (!window.L) {
    setStatus('Map library could not load.');
    return false;
  }
  const L = window.L;
  map = L.map('liveMap', { zoomControl: false, attributionControl: true, preferCanvas: true })
    .setView(currentFix ? [currentFix.latitude, currentFix.longitude] : [20.6, 78.9], currentFix ? 16 : 4);
  map.attributionControl.setPrefix('<a href="https://leafletjs.com">Leaflet</a>');
  setTiles();
  routeHalo = L.polyline([], { color: '#ffffff', weight: 9, opacity: .9, lineCap: 'round', lineJoin: 'round' }).addTo(map);
  route = L.polyline([], { color: getComputedStyle(document.documentElement).getPropertyValue('--route').trim() || '#1a73e8', weight: 6, opacity: 1, lineCap: 'round', lineJoin: 'round' }).addTo(map);
  map.on('dragstart', () => setFollow(false));
  setFollow(true);
  drawPlaces().catch(console.error);
  setStatus(navigator.onLine ? 'Waiting for GPS…' : 'Offline: map tiles unavailable.');
  new ResizeObserver(() => map.invalidateSize()).observe($('liveMap'));
  return true;
}

function updateGoogleLink(fix) {
  const link = $('gmaps');
  if (link) link.href = `https://www.google.com/maps/search/?api=1&query=${fix.latitude.toFixed(6)},${fix.longitude.toFixed(6)}`;
}

function updateHeading(heading) {
  if (!Number.isFinite(heading)) return;
  // turn the shortest way so the arrow never spins through 360
  const delta = ((heading - (lastHeading % 360)) + 540) % 360 - 180;
  lastHeading += delta;
  const arrow = $('headChip')?.querySelector('svg');
  if (arrow) arrow.style.transform = `rotate(${lastHeading}deg)`;
}

function updateVehicle(fix) {
  currentFix = fix;
  updateGoogleLink(fix);
  updateHeading(fix.heading);
  if (!initializeMap()) return;
  const point = [fix.latitude, fix.longitude];
  if (!puck) puck = window.L.marker(point, { icon: puckIcon(fix.heading), zIndexOffset: 1000, interactive: false }).addTo(map);
  else {
    puck.setLatLng(point);
    if (Number.isFinite(fix.heading)) {
      const el = puck.getElement()?.querySelector('.puck');
      if (el) el.style.transform = `rotate(${lastHeading}deg)`;
    }
  }
  if (fix.recording && fix.accuracy <= 40) {
    route.addLatLng(point);
    routeHalo.addLatLng(point);
    const pts = route.getLatLngs();
    if (pts.length > MAX_ROUTE_POINTS) {
      route.setLatLngs(pts.slice(-MAX_ROUTE_POINTS));
      routeHalo.setLatLngs(pts.slice(-MAX_ROUTE_POINTS));
    }
  }
  if (followVehicle) {
    if (map.getZoom() < 14) map.setView(point, 16, { animate: false });
    else map.panTo(point, { animate: true, duration: .5 });
  }
  const camera = fix.camera ? ` · ${fix.camera}` : '';
  setStatus(`${fix.simulated ? 'SIMULATION · ' : ''}±${Math.round(fix.accuracy)} m${camera}${navigator.onLine ? '' : ' · offline'}`);
}

function setRoute(points) {
  if (!route) return;
  route.setLatLngs(points);
  routeHalo.setLatLngs(points);
}

async function loadActiveRoute(tripId) {
  if (!tripId || !route) return;
  try {
    const samples = await getSamples(tripId);
    setRoute(samples
      .filter(sample => sample.quality?.gpsValid && Number.isFinite(sample.gps?.latitude) && Number.isFinite(sample.gps?.longitude))
      .slice(-MAX_ROUTE_POINTS)
      .map(sample => [sample.gps.latitude, sample.gps.longitude]));
  } catch (error) {
    console.error('Unable to load trip route', error);
  }
}

$('mapRecenter')?.addEventListener('click', () => {
  setFollow(true);
  if (map && currentFix) map.setView([currentFix.latitude, currentFix.longitude], Math.max(map.getZoom(), 16));
});
$('gmaps')?.addEventListener('click', event => {
  if (!currentFix) {
    event.preventDefault();
    window.open('https://www.google.com/maps', '_blank', 'noopener');
  }
});
window.addEventListener('speedo:gps-fix', event => updateVehicle(event.detail));
window.addEventListener('speedo:places-updated', () => { drawPlaces().catch(console.error); });
window.addEventListener('speedo:theme', () => {
  setTiles();
  route?.setStyle({ color: getComputedStyle(document.documentElement).getPropertyValue('--route').trim() });
});
window.addEventListener('speedo-ai-trip-state', event => {
  if (event.detail?.recording) {
    setRoute([]);
    loadActiveRoute(event.detail.tripId);
  }
});
window.addEventListener('speedo:place-selected', event => {
  const place = event.detail;
  if (!place || !initializeMap()) return;
  setFollow(false);
  map.setView([place.latitude, place.longitude], 16);
  placeMarkers.get(place.placeId)?.openPopup();
});
window.addEventListener('speedo:show-trip-route', event => {
  const points = (event.detail || [])
    .filter(sample => sample.quality?.gpsValid && Number.isFinite(sample.gps?.latitude) && Number.isFinite(sample.gps?.longitude))
    .slice(-MAX_ROUTE_POINTS)
    .map(sample => [sample.gps.latitude, sample.gps.longitude]);
  if (!initializeMap()) return;
  setRoute(points);
  if (points.length) {
    setFollow(false);
    map.fitBounds(route.getBounds(), { padding: [24, 24] });
  }
});
window.addEventListener('online', () => setStatus('Online'));
window.addEventListener('offline', () => setStatus('Offline: map tiles unavailable. Your route is still recorded.'));

initializeMap();
