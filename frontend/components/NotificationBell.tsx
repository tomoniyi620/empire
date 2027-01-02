'use client'
import { useEffect, useRef, useState } from 'react'
import { usePathname, useRouter } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, BellRing, CheckCheck, Smartphone, X } from 'lucide-react'
import toast from 'react-hot-toast'
import {
  blockHelp, failHelp, getNoticeCount, getNotices, needsHomeScreen, permissionNow, pushIsOn, pushSupported, readAllNotices, readNotice, relinkPush, PUSH_LATER_KEY, PUSH_OFF_KEY,
  sendTestNotice, setIconBadge, turnPushOff, turnPushOn, watchPermission, type Notice,
} from '@/lib/notify'

function ago(iso: string) {
  const t = new Date(iso.length <= 19 ? iso + '+01:00' : iso).getTime()   // server time is Lagos (UTC+1)
  const m = Math.max(0, Math.round((Date.now() - t) / 60000))
  if (m < 1) return 'just now'
  if (m < 60) return `${m} min ago`
  const h = Math.round(m / 60)
  if (h < 24) return `${h} h ago`
  const d = Math.round(h / 24)
  return d === 1 ? 'yesterday' : `${d} days ago`
}

/**
 * The bell: what needs you ("the ball is in your court"), the number on the app icon, and turning phone
 * notifications on. tone 'dark' for the navy app headers, 'light' for the admin header.
 */
export default function NotificationBell({ tone = 'dark', home = '/' }: { tone?: 'dark' | 'light'; home?: string }) {
  const router = useRouter()
  const qc = useQueryClient()
  const [open, setOpen] = useState(false)
  // the notification being read: shown in full, with Open (its page) and Close
  const [reading, setReading] = useState<number | null>(null)
  const [pushOn, setPushOn] = useState<boolean | null>(null)
  const [busy, setBusy] = useState(false)
  const box = useRef<HTMLDivElement>(null)

  const { data: unread = 0 } = useQuery({ queryKey: ['notice-count'], queryFn: getNoticeCount, refetchInterval: 60_000, refetchOnWindowFocus: true })
  const { data: list, isLoading } = useQuery({ queryKey: ['notices'], queryFn: getNotices, enabled: open })

  useEffect(() => { setIconBadge(unread) }, [unread])
  const [ask, setAsk] = useState(false)
  // why turning on failed, with the steps for this phone or browser
  const [help, setHelp] = useState<string | null>(null)
  useEffect(() => {
    relinkPush().finally(() => pushIsOn().then((on) => {
      setPushOn(on)
      // ask everyone who has not turned notifications on, on every device, until they do (or turn them off themselves)
      try {
        const later = Number(localStorage.getItem(PUSH_LATER_KEY) || 0)
        setAsk(!on && localStorage.getItem(PUSH_OFF_KEY) !== '1' && Date.now() > later)
      } catch { setAsk(!on) }
    }).catch(() => setPushOn(false)))
  }, [])

  // the browser's answer, read again whenever someone comes back from the phone or browser settings
  const [permission, setPermission] = useState<string>('default')
  useEffect(() => {
    // on opening, relinkPush (above) does the linking; this links when the answer changes later
    const check = async (link = true) => {
      const now = permissionNow()
      setPermission(now)
      if (await pushIsOn().catch(() => false)) { setPushOn(true); setAsk(false); setHelp(null); return }
      if (now !== 'granted' || !link) return
      try {
        if (await pushIsOn()) { setPushOn(true); setAsk(false); setHelp(null); return }
        // allowed in settings just now: link this device without asking again (not if they turned it off here themselves)
        if (localStorage.getItem(PUSH_OFF_KEY) === '1') return
        const problem = await turnPushOn()
        if (!problem) { setPushOn(true); setAsk(false); setHelp(null) }
        else setHelp(problem)   // allowed now, but a later step failed: say which, not "blocked" any more
      } catch { /* try again on the next visit */ }
    }
    check(false)
    return watchPermission(() => { check() })
  }, [])

  // the list under the bell already shows the same advice: once it is closed, the card does not pop up again this visit
  const wasOpen = useRef(false)
  useEffect(() => {
    if (wasOpen.current && !open) setAsk(false)
    wasOpen.current = open
  }, [open])

  function notNow() {
    setAsk(false)
    try { localStorage.setItem(PUSH_LATER_KEY, String(Date.now() + 3 * 24 * 3600 * 1000)) } catch { /* private mode */ }
  }
  useEffect(() => {
    if (!open) return
    const close = (e: MouseEvent) => { if (box.current && !box.current.contains(e.target as Node)) setOpen(false) }
    const esc = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false)
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', esc)
    return () => { document.removeEventListener('mousedown', close); document.removeEventListener('keydown', esc) }
  }, [open])

  function refresh(n?: number) {
    if (typeof n === 'number') qc.setQueryData(['notice-count'], n)
    qc.invalidateQueries({ queryKey: ['notices'] })
    qc.invalidateQueries({ queryKey: ['notice-count'] })
  }

  async function openNotice(n: Notice) {
    setOpen(false)
    setReading(null)
    if (!n.read) refresh(await readNotice(n.id).catch(() => undefined))
    if (n.url) { if (/^https?:/.test(n.url)) window.location.href = n.url; else router.push(n.url) }
  }

  /** Tapping a notification shows it in full and marks it read; it is opened or closed from there. */
  async function readIt(n: Notice) {
    setReading(reading === n.id ? null : n.id)
    if (!n.read) refresh(await readNotice(n.id).catch(() => undefined))
  }

  async function enable() {
    setBusy(true)
    try {
      const problem = await turnPushOn()
      setPermission(permissionNow())
      // the steps stay on the card (a pop-up would vanish before they can be followed), unless the phone is linked anyway
      if (problem && !(await pushIsOn().catch(() => false))) { setHelp(problem); setAsk(true); return }
      setHelp(null)
      setPushOn(true)
      setAsk(false)
      toast.success('Notifications are on for this device. A test is on its way.')
      sendTestNotice(home).catch(() => toast.error('Notifications are on, but the test could not be sent. Tap Test in the bell later.'))
    } catch (e) {
      setHelp(failHelp('start', e)); setAsk(true)
    } finally {
      setBusy(false)
    }
  }

  async function disable() {
    setBusy(true)
    try { await turnPushOff(); setPushOn(false); toast.success('Notifications are off for this device') } finally { setBusy(false) }
  }

  const btn = tone === 'dark' ? 'text-gray-300 hover:text-empire-gold' : 'text-gray-500 hover:text-empire-navy'
  const items = list?.items || []

  const blocked = permission === 'denied' && !pushOn
  // on the walkie-talkie the card goes to the top, clear of the Hold to talk button
  const onTalk = (usePathname() || '').includes('/talk')
  const card = ask && !pushOn && !open && (
    <div role="dialog" aria-label="Turn on notifications"
      className="fixed inset-x-3 z-50 sm:inset-x-auto sm:right-4 sm:w-96 bg-white text-gray-800 rounded-2xl shadow-2xl border border-empire-gold/40 p-4 print:hidden"
      style={onTalk ? { top: '4.25rem' } : { bottom: 'calc(5.5rem + env(safe-area-inset-bottom))' }}>
      <div className="flex items-start gap-3">
        <span className="w-9 h-9 rounded-full bg-empire-cream flex items-center justify-center shrink-0"><BellRing size={18} className="text-empire-navy" /></span>
        <div className="flex-1 min-w-0">
          <div className="flex items-start justify-between gap-2">
            <p className="font-heading font-semibold text-sm text-empire-navy">Turn on notifications</p>
            <button onClick={notNow} aria-label="Close" className="-mt-1 -mr-1 p-1 text-gray-400 hover:text-gray-600"><X size={16} /></button>
          </div>
          <p className="text-[12px] text-gray-600 mt-0.5 whitespace-pre-line break-words">
            {needsHomeScreen() && !pushSupported()
              ? 'On iPhone: tap Share, then Add to Home Screen, open the app from there, and turn notifications on.'
              : help || (blocked
                ? blockHelp()
                : 'Get payments due, approvals and jobs on your lock screen, even when the app is closed.')}
          </p>
          <div className="mt-3 flex gap-2">
            {pushSupported() && (
              <button onClick={enable} disabled={busy} className="btn-navy flex-1 justify-center py-2 text-xs">
                {busy ? 'Turning on…' : blocked ? 'I have allowed it: try again' : help ? 'Try again' : 'Turn on'}
              </button>
            )}
            <button onClick={notNow} className="px-3 py-2 text-xs text-gray-500 border border-gray-200 rounded-md">Not now</button>
          </div>
        </div>
      </div>
    </div>
  )

  return (
    <div className="relative" ref={box}>
      {card}
      <button type="button" onClick={() => setOpen(!open)} aria-label={unread ? `${unread} new notifications` : 'Notifications'}
        className={`relative p-2 ${btn}`}>
        {unread > 0 ? <BellRing size={18} /> : <Bell size={18} />}
        {unread > 0 && (
          <span className="absolute -top-0.5 -right-0.5 min-w-[18px] h-[18px] px-1 rounded-full bg-red-500 text-white text-[10px] font-bold flex items-center justify-center">
            {unread > 99 ? '99+' : unread}
          </span>
        )}
      </button>

      {open && (
        <div className="fixed inset-x-2 top-16 sm:absolute sm:inset-x-auto sm:right-0 sm:top-full sm:mt-2 sm:w-96 z-50 bg-white text-gray-800 rounded-2xl shadow-2xl border border-gray-100 overflow-hidden"
          role="dialog" aria-label="Notifications">
          <div className="flex items-center justify-between px-4 py-3 border-b border-gray-100">
            <span className="font-heading font-semibold text-empire-navy text-sm">Notifications</span>
            <div className="flex items-center gap-1">
              {unread > 0 && (
                <button onClick={async () => refresh(await readAllNotices())} className="text-[11px] text-gray-500 hover:text-empire-navy flex items-center gap-1 px-2 py-1">
                  <CheckCheck size={14} /> Mark all read
                </button>
              )}
              <button onClick={() => { setOpen(false); setReading(null) }} aria-label="Close notifications"
                className="flex items-center gap-1 rounded-full border border-gray-200 px-2.5 py-1 text-xs text-gray-600 hover:bg-gray-50"><X size={14} /> Close</button>
            </div>
          </div>

          {pushOn === false && (
            <div className="px-4 py-3 bg-empire-cream border-b border-gray-100 text-[12px] text-gray-700 space-y-2">
              <p className="flex items-start gap-2"><Smartphone size={16} className="shrink-0 text-empire-navy mt-0.5" />
                {needsHomeScreen() && !pushSupported()
                  ? 'On iPhone: tap Share, then Add to Home Screen, open the app from there, and turn notifications on.'
                  : <span className="whitespace-pre-line break-words">{help || (blocked ? blockHelp() : 'Get these on this phone’s lock screen, even when the app is closed.')}</span>}
              </p>
              {pushSupported() && (
                <button onClick={enable} disabled={busy} className="btn-navy w-full justify-center py-2 text-xs">
                  {busy ? 'Turning on…' : blocked ? 'I have allowed it: try again' : help ? 'Try again' : 'Turn on notifications'}
                </button>
              )}
            </div>
          )}

          <ul className="max-h-[60vh] overflow-y-auto divide-y divide-gray-50">
            {isLoading && <li className="px-4 py-6 text-center text-sm text-gray-400">Loading…</li>}
            {!isLoading && items.length === 0 && <li className="px-4 py-8 text-center text-sm text-gray-400">Nothing needs you right now.</li>}
            {items.map((n) => (
              <li key={n.id}>
                <button onClick={() => readIt(n)} aria-expanded={reading === n.id}
                  className={`w-full text-left px-4 py-3 hover:bg-gray-50 flex gap-3 ${reading === n.id ? 'bg-empire-cream' : n.read ? '' : 'bg-blue-50/40'}`}>
                  <span className={`mt-1.5 w-2 h-2 rounded-full shrink-0 ${n.read ? 'bg-transparent' : 'bg-empire-gold'}`} />
                  <span className="min-w-0">
                    <span className={`block text-sm ${n.read ? 'text-gray-700' : 'font-semibold text-empire-navy'}`}>{n.title}</span>
                    {n.body && <span className={`block text-[12px] text-gray-600 ${reading === n.id ? 'whitespace-pre-wrap' : 'line-clamp-2'}`}>{n.body}</span>}
                    <span className="block text-[11px] text-gray-400 mt-0.5">{ago(n.at)}</span>
                  </span>
                </button>
                {reading === n.id && (
                  <div className="flex gap-2 px-4 pb-3 bg-empire-cream">
                    {n.url && <button onClick={() => openNotice(n)} className="btn-navy py-1.5 px-3 text-xs">Open</button>}
                    <button onClick={() => setReading(null)} className="flex items-center gap-1 rounded border border-gray-300 bg-white px-3 py-1.5 text-xs text-gray-700"><X size={13} /> Close</button>
                  </div>
                )}
              </li>
            ))}
          </ul>

          {pushOn && (
            <div className="px-4 py-2 border-t border-gray-100 flex items-center justify-between text-[11px] text-gray-500">
              <span>Notifications are on for this device</span>
              <span className="flex gap-2">
                <button onClick={() => sendTestNotice(home).then(() => toast.success('Test sent'))} className="underline">Test</button>
                <button onClick={disable} disabled={busy} className="underline">Turn off</button>
              </span>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
