/* Empire staff app service worker: lets the app install to the home screen and open
   the last-seen screens without signal. Live data (/api) is never cached. */
const CACHE = 'empire-staff-v10'
const SHELL = ['/open/', '/staff/', '/staff/tabs/', '/staff/sheet/', '/staff/simulator/', '/portal/', '/get-app/', '/login/', '/manifest.webmanifest', '/icons/icon-192.png', '/images/empire-logo.png', '/images/empire-emblem.png', '/images/qr-get-app.png']

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).catch(() => {}))
  self.skipWaiting()
})

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
  )
  self.clients.claim()
})

self.addEventListener('fetch', (event) => {
  const req = event.request
  const url = new URL(req.url)
  if (req.method !== 'GET' || url.origin !== self.location.origin || url.pathname.startsWith('/api/') || url.pathname.startsWith('/videos/')) return
  event.respondWith(
    fetch(req)
      .then((res) => {
        if (res.ok && (url.pathname.startsWith('/_next/static/') || req.mode === 'navigate' || url.pathname.startsWith('/icons/'))) {
          const copy = res.clone()
          caches.open(CACHE).then((c) => c.put(req, copy))
        }
        return res
      })
      .catch(() => caches.match(req).then((hit) => hit || (req.mode === 'navigate' ? caches.match('/staff/') : undefined)))
  )
})

/* Notifications ("the ball is in your court"): the server sends an encrypted push; show it and update the number
   on the app icon. Tapping it opens the page it is about. */
self.addEventListener('push', (event) => {
  let d = {}
  try { d = event.data ? event.data.json() : {} } catch (e) { d = { title: 'Empire', body: event.data ? event.data.text() : '' } }
  const title = d.title || 'Empire International'
  const shown = self.registration.showNotification(title, {
    body: d.body || '',
    icon: '/icons/icon-192.png',
    badge: '/icons/icon-192.png',
    tag: d.tag || undefined,
    data: { url: d.url || '/' },
  })
  const badge = typeof d.badge === 'number' && self.navigator && self.navigator.setAppBadge
    ? (d.badge > 0 ? self.navigator.setAppBadge(d.badge) : self.navigator.clearAppBadge()).catch(() => {})
    : Promise.resolve()
  event.waitUntil(Promise.all([shown, badge]))
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const url = new URL((event.notification.data && event.notification.data.url) || '/', self.location.origin).href
  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((list) => {
      for (const c of list) {
        if (c.url.startsWith(self.location.origin) && 'focus' in c) return c.navigate(url).then((w) => (w || c).focus()).catch(() => c.focus())
      }
      return self.clients.openWindow(url)
    })
  )
})
