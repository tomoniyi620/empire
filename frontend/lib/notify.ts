import api from '@/lib/api'

/* "The ball is in your court" notices: the bell in the app, the number on the app icon, and phone notifications. */

export interface Notice { id: number; title: string; body?: string; url?: string; at: string; read: boolean }

export const getNotices = () =>
  api.get<{ items: Notice[]; unread: number; devices: number }>('/notifications').then((r) => r.data)
export const getNoticeCount = () => api.get<{ unread: number }>('/notifications/count').then((r) => r.data.unread)
export const readNotice = (id: number) => api.post<{ unread: number }>(`/notifications/${id}/read`).then((r) => r.data.unread)
export const readAllNotices = () => api.post<{ unread: number }>('/notifications/read-all').then((r) => r.data.unread)
export const sendTestNotice = (url: string) => api.post('/push/test', { url })

/** The number on the app icon (Android, and iPhone when the app is on the home screen). */
export function setIconBadge(n: number) {
  const nav = navigator as Navigator & { setAppBadge?: (n?: number) => Promise<void>; clearAppBadge?: () => Promise<void> }
  try {
    if (n > 0) nav.setAppBadge?.(n)?.catch(() => {})
    else nav.clearAppBadge?.()?.catch(() => {})
  } catch { /* not supported */ }
}

export function pushSupported() {
  return typeof window !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

/** iPhone and iPad only allow notifications for apps added to the home screen. */
export function needsHomeScreen() {
  if (typeof window === 'undefined') return false
  const ios = /iphone|ipad|ipod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
  const standalone = window.matchMedia?.('(display-mode: standalone)').matches || (navigator as any).standalone === true
  return ios && !standalone
}

async function registration() {
  const existing = await navigator.serviceWorker.getRegistration('/')
  return existing || navigator.serviceWorker.register('/sw.js')
}

function keyBytes(b64url: string) {
  const pad = '='.repeat((4 - (b64url.length % 4)) % 4)
  const raw = atob((b64url + pad).replace(/-/g, '+').replace(/_/g, '/'))
  return Uint8Array.from(raw, (c) => c.charCodeAt(0))
}

/** Is this phone or computer getting notifications for the signed-in login? */
export async function pushIsOn(): Promise<boolean> {
  if (!pushSupported() || Notification.permission !== 'granted') return false
  const reg = await navigator.serviceWorker.getRegistration('/')
  return !!(await reg?.pushManager.getSubscription())
}

/** Asks permission (must follow a tap) and registers this device. Returns why not, or null when on. */
export async function turnPushOn(): Promise<string | null> {
  if (!pushSupported()) return needsHomeScreen()
    ? 'On iPhone, first add the app to your home screen (Share, then Add to Home Screen) and open it from there.'
    : 'This browser cannot show notifications.'
  const permission = Notification.permission === 'granted' ? 'granted' : await Notification.requestPermission()
  if (permission === 'denied') return 'Notifications are blocked. Allow them for this site in your phone or browser settings.'
  // 'default': the question was closed without an answer, or the browser held it back (a bell with a line in the address bar)
  if (permission !== 'granted') return 'Notifications were not allowed yet. Tap Turn on again and choose Allow (if the browser shows a crossed-out bell in the address bar, tap it and choose Allow).'
  const reg = await registration()
  await navigator.serviceWorker.ready
  const { publicKey } = (await api.get<{ publicKey: string }>('/push/key')).data
  let sub = await reg.pushManager.getSubscription()
  // a subscription made with another server key cannot be used
  const want = keyBytes(publicKey)
  const have = sub?.options?.applicationServerKey ? new Uint8Array(sub.options.applicationServerKey as ArrayBuffer) : null
  if (sub && have && (have.length !== want.length || have.some((b, i) => b !== want[i]))) { await sub.unsubscribe(); sub = null }
  if (!sub) sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: want })
  try { localStorage.removeItem(PUSH_OFF_KEY); localStorage.removeItem(PUSH_LATER_KEY) } catch { /* private mode */ }
  await api.post('/push/subscribe', sub.toJSON())
  return null
}

/** The browser's answer right now: 'granted', 'denied', 'default', or 'unsupported'. */
export function permissionNow(): NotificationPermission | 'unsupported' {
  return pushSupported() ? Notification.permission : 'unsupported'
}

/**
 * Calls back whenever the answer may have changed: when someone allows notifications in the phone or browser
 * settings and comes back to the app. Returns the stop function.
 */
export function watchPermission(changed: () => void) {
  if (typeof window === 'undefined') return () => {}
  const onVisible = () => { if (document.visibilityState === 'visible') changed() }
  document.addEventListener('visibilitychange', onVisible)
  window.addEventListener('focus', changed)
  let status: PermissionStatus | null = null
  navigator.permissions?.query({ name: 'notifications' as PermissionName })
    .then((s) => { status = s; s.onchange = changed })
    .catch(() => { /* not supported: focus and visibility still work */ })
  return () => {
    document.removeEventListener('visibilitychange', onVisible)
    window.removeEventListener('focus', changed)
    if (status) status.onchange = null
  }
}

/** Set when someone turns notifications off on this device themselves: stop asking them. */
export const PUSH_OFF_KEY = 'empire-push-off'
/** Until when "Not now" hides the turn-on card on this device. */
export const PUSH_LATER_KEY = 'empire-push-later'

export async function turnPushOff() {
  try { localStorage.setItem(PUSH_OFF_KEY, '1') } catch { /* private mode */ }
  const reg = await navigator.serviceWorker.getRegistration('/')
  const sub = await reg?.pushManager.getSubscription()
  if (!sub) return
  await api.post('/push/unsubscribe', { endpoint: sub.endpoint }).catch(() => {})
  await sub.unsubscribe().catch(() => {})
}

/** After sign-in on a device that already allowed notifications: link it to this login. */
export async function relinkPush() {
  try {
    if (!pushSupported() || Notification.permission !== 'granted') return
    const reg = await navigator.serviceWorker.getRegistration('/')
    const sub = await reg?.pushManager.getSubscription()
    if (sub) await api.post('/push/subscribe', sub.toJSON())
    // allowed before but no longer linked (cleared, updated, new login): link it again without asking
    else if (localStorage.getItem(PUSH_OFF_KEY) !== '1') await turnPushOn()
  } catch { /* try again next time */ }
}
