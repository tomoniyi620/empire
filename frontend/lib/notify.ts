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

/**
 * Is this phone or computer getting notifications for the signed-in login? Goes by the device's notification
 * link, not only by the permission answer: some Android phones (the app on the home screen) report "not allowed"
 * to the page while the notifications are in fact shown, and browsers remove the link when they are truly blocked.
 */
export async function pushIsOn(): Promise<boolean> {
  if (!pushSupported()) return false
  const reg = await navigator.serviceWorker.getRegistration('/')
  return !!(await reg?.pushManager.getSubscription())
}

/** Asks permission (must follow a tap) and registers this device. Returns why not, or null when on. */
export async function turnPushOn(): Promise<string | null> {
  if (!pushSupported()) return needsHomeScreen()
    ? 'On iPhone, first add the app to your home screen (Share, then Add to Home Screen) and open it from there.'
    : 'This browser cannot show notifications.'
  const before = Notification.permission
  // already linked (notifications arrive): nothing to ask, just make sure it is linked to this login
  const linked = before !== 'granted' && await pushIsOn().catch(() => false)
  const permission = before === 'granted' || linked ? 'granted' : await Notification.requestPermission()
  // asked, and the browser said no without a setting saying so: it stopped asking (closed too often) or a private tab
  if (permission === 'denied') return blockHelp(before === 'default' ? 'held-back' : 'blocked')
  // 'default': the question was closed without an answer, or the browser held it back (a bell with a line in the address bar)
  if (permission !== 'granted') return 'Notifications were not allowed yet. Tap Turn on again and choose Allow (if the browser shows a crossed-out bell in the address bar, tap it and choose Allow).'
  // each step names itself, so a failure says which part did not work (shown as "Details" on the card)
  let step = 'start'
  try {
    step = 'helper'
    const reg = await registration()
    await withTimeout(navigator.serviceWorker.ready, 15000)
    step = 'key'
    const { publicKey } = (await api.get<{ publicKey: string }>('/push/key')).data
    step = 'subscribe'
    let sub = await reg.pushManager.getSubscription()
    // a subscription made with another server key cannot be used
    const want = keyBytes(publicKey)
    const have = sub?.options?.applicationServerKey ? new Uint8Array(sub.options.applicationServerKey as ArrayBuffer) : null
    if (sub && have && (have.length !== want.length || have.some((b, i) => b !== want[i]))) { await sub.unsubscribe(); sub = null }
    if (!sub) sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: want })
    try { localStorage.removeItem(PUSH_OFF_KEY); localStorage.removeItem(PUSH_LATER_KEY) } catch { /* private mode */ }
    step = 'link'
    await api.post('/push/subscribe', sub.toJSON())
    return null
  } catch (e: any) {
    return failHelp(step, e)
  }
}

function withTimeout<T>(p: Promise<T>, ms: number): Promise<T> {
  return Promise.race([p, new Promise<T>((_, no) => setTimeout(() => no(Object.assign(new Error('timed out'), { name: 'Timeout' })), ms))])
}

/** Notifications are allowed, but a later step failed: what it means and what to do, with the details. */
export function failHelp(step: string, e: any): string {
  const status = e?.response?.status
  const name = String(e?.name || 'Error')
  const details = `Details: ${step} · ${status ? 'HTTP ' + status : name}${e?.message ? ' · ' + String(e.message).slice(0, 120) : ''} · ${deviceKind()} · ${typeof window !== 'undefined' ? window.location.hostname : ''}`
  let what: string
  if (step === 'helper') what = "Notifications are allowed, but the app's background helper did not start. Close the app completely (swipe it away), open it again and tap Try again."
  else if ((step === 'key' || step === 'link') && (status === 401 || status === 403)) what = 'Notifications are allowed, but your sign-in has ended. Sign out, sign in again, then tap Try again.'
  else if (step === 'key' || step === 'link') what = 'Notifications are allowed, but the app could not reach Empire to finish. Check the internet connection and tap Try again.'
  else if (step === 'subscribe' && name === 'NotAllowedError') what = deviceKind().startsWith('android')
    ? "The site is allowed, but the phone does not let Chrome show notifications. Open the phone's Settings, Apps, Chrome, Notifications, turn them on (and the same for Empire International if it is listed), then tap Try again."
    : 'The site is allowed, but the browser itself is not allowed to show notifications. Turn notifications on for the browser in the computer or phone settings, then tap Try again.'
  else if (step === 'subscribe') what = "Notifications are allowed, but this phone could not connect to the notification service. This happens on phones without Google Play services (some Huawei and Honor phones), in Brave with Google push turned off, or with a battery or data saver blocking Chrome. Use Chrome on a phone with Google Play, or turn the saver off, then tap Try again."
  else what = 'Could not turn notifications on. Tap Try again in a moment.'
  return `${what}\n${details}`
}

/** Which phone or computer and browser this is, for the steps to unblock notifications. */
export function deviceKind(): 'iphone' | 'android-app' | 'android-samsung' | 'android-chrome' | 'in-app' | 'edge' | 'firefox' | 'mac-safari' | 'chrome' {
  if (typeof window === 'undefined') return 'chrome'
  const ua = navigator.userAgent
  const standalone = window.matchMedia?.('(display-mode: standalone)').matches || (navigator as any).standalone === true
  if (/FBAN|FBAV|Instagram|WhatsApp|Line\/|Snapchat|TikTok/i.test(ua)) return 'in-app'
  if (/iphone|ipad|ipod/i.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)) return 'iphone'
  if (/android/i.test(ua)) return standalone ? 'android-app' : /SamsungBrowser/i.test(ua) ? 'android-samsung' : 'android-chrome'
  if (/Edg\//.test(ua)) return 'edge'
  if (/Firefox\//.test(ua)) return 'firefox'
  if (/Safari\//.test(ua) && !/Chrome\//.test(ua)) return 'mac-safari'
  return 'chrome'
}

/**
 * What to do when the browser said no: the exact taps for this phone or browser. The app cannot undo a block itself;
 * browsers only let the person holding the device do that. 'held-back': no setting is blocked, the browser
 * stopped asking because the question was closed several times (or this is a private tab).
 */
export function blockHelp(why: 'blocked' | 'held-back' = 'blocked'): string {
  const site = typeof window !== 'undefined' ? window.location.hostname : 'www.empireinvestmentsintl.com'
  const lead = why === 'held-back'
    ? 'Your browser stopped asking (the question was closed a few times, or this is a private tab), so it answered no by itself. Allow notifications by hand once:'
    : 'Notifications are blocked for this app. To allow them:'
  const steps: Record<ReturnType<typeof deviceKind>, string> = {
    'android-app': `Open the phone's Settings, Apps, Empire International, Notifications, and turn them on. Then in Chrome: menu (⋮), Settings, Site settings, Notifications, tap ${site} and choose Allow. Come back and tap Turn on.`,
    'android-chrome': `In Chrome tap the icon to the left of the web address (or menu ⋮, Settings, Site settings, Notifications), tap ${site}, set Notifications to Allow. If it says notifications are off for Chrome, turn them on in the phone's Settings, Apps, Chrome, Notifications. Not in an incognito tab. Then tap Turn on.`,
    'android-samsung': `In Samsung Internet: menu, Settings, Sites and downloads, Notifications, and allow ${site}. Also check the phone's Settings, Apps, Samsung Internet, Notifications. Then tap Turn on.`,
    'iphone': 'Open the iPhone Settings, Notifications, Empire International, and turn on Allow Notifications. If Empire International is not listed, delete the Empire icon, open the website in Safari, tap Share, Add to Home Screen, open it from the new icon and tap Turn on.',
    'in-app': `This page is open inside another app (WhatsApp, Facebook or similar), which cannot show notifications. Open ${site} in Chrome or Safari instead, sign in, and tap Turn on.`,
    'edge': `Click the padlock to the left of the web address, set Notifications to Allow, and reload the page. Then tap Turn on.`,
    'firefox': `Click the padlock to the left of the web address, remove the Blocked notifications setting, and reload the page. Then tap Turn on.`,
    'mac-safari': `In Safari: Settings, Websites, Notifications, set ${site} to Allow, and reload the page. Then tap Turn on.`,
    'chrome': `Click the icon to the left of the web address, set Notifications to Allow, and reload the page. Not in an incognito window. Then tap Turn on.`,
  }
  return `${lead} ${steps[deviceKind()]}\nDetails: ${why === 'held-back' ? 'browser answered no by itself' : 'browser says blocked'} · ${deviceKind()} · ${site}`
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
    if (!pushSupported()) return
    const reg = await navigator.serviceWorker.getRegistration('/')
    const sub = await reg?.pushManager.getSubscription()
    // linked already (even where the phone reports "not allowed" to the page): link it to this login
    if (sub) { await api.post('/push/subscribe', sub.toJSON()); return }
    if (Notification.permission !== 'granted') return
    // allowed before but no longer linked (cleared, updated, new login): link it again without asking
    if (localStorage.getItem(PUSH_OFF_KEY) !== '1') await turnPushOn()
  } catch { /* try again next time */ }
}
