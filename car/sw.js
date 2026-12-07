// Speedo Car web app: network first, cached copy when offline.
const CACHE = 'speedo-car-v1';
const SHELL = ['./', 'index.html', 'app.css', 'app.js', 'manifest.json', 'icon-180.png', 'icon-192.png',
  'engine/speedo-shared.mjs', 'engine/kotlin-kotlin-stdlib.mjs', 'engine/kotlin_org_jetbrains_kotlin_kotlin_dom_api_compat.mjs'];
self.addEventListener('install', e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener('activate', e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k.startsWith('speedo-car-') && k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin) return; // routes, weather, search go straight to the network
  e.respondWith(fetch(e.request).then(r => { const copy = r.clone(); caches.open(CACHE).then(c => c.put(e.request, copy)); return r; })
    .catch(() => caches.match(e.request).then(r => r || caches.match('index.html'))));
});
