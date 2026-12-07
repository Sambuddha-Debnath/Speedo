const C='SPEEDO-classic-v13.1';
const A=[
  './','index.html','manifest.json','icon-192.png','icon-512.png',
  './css/dashboard.css','./css/main.css','./css/analytics.css','./css/map.css','./css/places.css','./css/responsive.css','./css/tilt-cars.css','./css/cockpit.css','./vendor/leaflet/leaflet.css','./vendor/leaflet/leaflet.js',
  './js/main.js','./js/tilt/tilt-reference.js','./js/tilt/gps-reference.js','./js/ai/ai-app.js','./js/ai/ai-manager.js','./js/ai/data-processor.js',
  './js/ai/event-detector.js','./js/ai/scoring-engine.js','./js/ai/trip-analysis.js','./js/ai/analytics-dashboard.js',
  './js/ai/driver-profile.js','./js/storage/database.js','./js/storage/trip-store.js','./js/logs/upload-filter.js','./js/logs/trip-log.js',
  './js/maps/map-screen.js','./js/places/places.js','./js/reports/github-upload.js',
  './workers/analytics-worker.js','./tests/analytics-tests.html'
];
self.addEventListener('install',e=>{e.waitUntil(caches.open(C).then(c=>c.addAll(A)).then(()=>self.skipWaiting()))});
self.addEventListener('activate',e=>{e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(x=>/^SPEEDO-classic-/.test(x)&&x!==C).map(x=>caches.delete(x)))).then(()=>self.clients.claim()))});
self.addEventListener('fetch',e=>{
  if(e.request.method!=='GET')return;
  const url=new URL(e.request.url);
  if(url.origin!==self.location.origin)return;
  e.respondWith(caches.match(e.request).then(cached=>cached||fetch(e.request).then(r=>{if(r.ok){const cp=r.clone();caches.open(C).then(c=>c.put(e.request,cp));}return r;}).catch(()=>caches.match('./index.html'))));
});
