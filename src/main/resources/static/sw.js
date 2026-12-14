// Service worker minimo: la app se puede instalar y la carcasa abre sin red.
// Nunca intercepta /api ni el WebSocket: la posicion de los micros siempre es en vivo.
const CACHE = 'trafitrack-v1';
const CARCASA = ['/', '/rutas.js', '/config.js', '/icono-192.png', '/icono-512.png'];
self.addEventListener('install', e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(CARCASA)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const r = e.request, u = new URL(r.url);
  if (r.method !== 'GET' || u.origin !== location.origin || u.pathname.startsWith('/api') || u.pathname.startsWith('/admin')) return;
  e.respondWith(fetch(r).then(res => {                       // red primero (siempre la version nueva)
    if (res.ok) { const copia = res.clone(); caches.open(CACHE).then(c => c.put(r, copia)); }
    return res;
  }).catch(() => caches.match(r)));                          // sin red: lo ultimo guardado
});
