'use client'
import { useEffect, useState } from 'react'

/*
 * Installing the Empire app (a web app added to the home screen). Chrome, Edge and Samsung Internet on Android and
 * computers offer a one-tap install through the "beforeinstallprompt" event; iPhone and iPad need Safari's
 * Share → Add to Home Screen. The event fires once, early, so it is caught here as soon as this file loads.
 */

let deferred: any = null
const listeners = new Set<() => void>()
const notify = () => listeners.forEach((f) => f())

if (typeof window !== 'undefined') {
  window.addEventListener('beforeinstallprompt', (e: any) => { e.preventDefault(); deferred = e; notify() })
  window.addEventListener('appinstalled', () => { deferred = null; notify() })
}

export type Device = 'ios-safari' | 'ios-other' | 'android' | 'desktop'

export function detectDevice(): Device {
  const ua = typeof navigator === 'undefined' ? '' : navigator.userAgent || ''
  const ios = /iphone|ipad|ipod/i.test(ua) || (/macintosh/i.test(ua) && typeof document !== 'undefined' && 'ontouchend' in document)
  if (ios) return /crios|fxios|edgios|opios|gsa\//i.test(ua) ? 'ios-other' : 'ios-safari'
  if (/android/i.test(ua)) return 'android'
  return 'desktop'
}

export const isInstalled = () =>
  typeof window !== 'undefined' && (window.matchMedia?.('(display-mode: standalone)').matches || (navigator as any).standalone === true)

export function useInstall() {
  const [, setTick] = useState(0)
  const [installed, setInstalled] = useState(false)
  const [device, setDevice] = useState<Device>('desktop')
  useEffect(() => {
    const f = () => setTick((t) => t + 1)
    listeners.add(f)
    setInstalled(isInstalled())
    setDevice(detectDevice())
    if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js').catch(() => {})
    return () => { listeners.delete(f) }
  }, [])
  return {
    installed,
    device,
    /** True when this browser can install with one tap. */
    canPrompt: !!deferred,
    /** Shows the browser's own install dialog. Resolves true if the person installed. */
    async prompt(): Promise<boolean> {
      if (!deferred) return false
      const e = deferred
      e.prompt()
      let ok = false
      try { ok = (await e.userChoice)?.outcome === 'accepted' } catch { /* closed */ }
      deferred = null
      notify()
      if (ok) setInstalled(true)
      return ok
    },
  }
}
