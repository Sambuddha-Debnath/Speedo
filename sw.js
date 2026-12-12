// Speedo Car web app: network first, cached copy when offline.
const CACHE = 'speedo-car-v19';
const SHELL = ['./', 'index.html', 'app.css', 'app.js', 'manifest.json', 'icon-180.png', 'icon-192.png',
  'more.js', 'features.js', 'nosleep.mp4', 'lib/tilt-reference.js', 'lib/gps-reference.js', 'lib/data-processor.js', 'lib/event-detector.js', 'lib/scoring-engine.js', 'lib/analytics-dashboard.js',
  'engine/speedo-shared.js', 'engine/kotlin-kotlin-stdlib.js', 'engine/kotlin_org_jetbrains_kotlin_kotlin_dom_api_compat.js'];
self.addEventListener('install', e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => (k.startsWith('speedo-car-') || /^SPEEDO-v/.test(k)) && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin) return; // routes, weather, search go straight to the network
  e.respondWith(fetch(e.request).then(r => { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); return r; })
    .catch(() => caches.match(e.request).then(r => r || caches.match('index.html'))));
});
