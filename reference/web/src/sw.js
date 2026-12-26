// Lets the web version start without a connection. Online it always takes the newest files and keeps a copy;
// offline it answers from that copy. Only this game's own folder and its own caches are touched, because on
// GitHub Pages several sites share one address.
const NAME = 'countermand-__STAMP__', FILES = __FILES__, HOME = new URL(self.registration.scope).pathname;
self.addEventListener('install', e => e.waitUntil(caches.open(NAME).then(c => c.addAll(FILES)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(l => Promise.all(l.filter(k => k.startsWith('countermand-') && k !== NAME).map(k => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin || !u.pathname.startsWith(HOME)) return;
  e.respondWith(fetch(e.request).then(r => { if (r.ok) { const copy = r.clone(); caches.open(NAME).then(c => c.put(e.request, copy)); } return r; })
    .catch(() => caches.match(e.request, { ignoreSearch: true }).then(r => r || (e.request.mode === 'navigate' ? caches.match(HOME + 'index.html') : Response.error()))));
});
