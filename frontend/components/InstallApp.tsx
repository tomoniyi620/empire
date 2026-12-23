'use client'
import { useEffect, useState } from 'react'
import { Download, MoreVertical, PlusSquare, Share, Smartphone, X } from 'lucide-react'
import { useInstall, type Device } from '@/lib/install'
import { useSiteImages } from '@/lib/siteImages'
import { shareOrigin } from '@/lib/site'

const HIDE_KEY = 'empire_install_hidden_until'

/**
 * "Install the app" card for the portals and staff apps. Installs with one tap where the phone allows it; otherwise
 * opens step-by-step instructions for this phone. Hidden once installed, or for 14 days after "Not now".
 */
export default function InstallAppCard({ who = 'you' }: { who?: string }) {
  const { installed, canPrompt, prompt, device } = useInstall()
  const [hidden, setHidden] = useState(true)
  const [help, setHelp] = useState(false)

  useEffect(() => {
    setHidden(Number(localStorage.getItem(HIDE_KEY) || 0) > Date.now())
  }, [])

  if (installed || hidden) return null

  async function install() {
    if (canPrompt && (await prompt())) return
    setHelp(true)
  }

  function notNow() {
    localStorage.setItem(HIDE_KEY, String(Date.now() + 14 * 24 * 3600 * 1000))
    setHidden(true)
  }

  return (
    <>
      <div className="mb-3 flex items-center gap-3 rounded-lg border border-empire-gold/40 bg-white px-3 py-2.5 print:hidden">
        <Smartphone size={22} className="shrink-0 text-empire-gold-dark" />
        <div className="min-w-0 flex-1">
          <p className="text-sm font-semibold text-empire-navy">Get the Empire app</p>
          <p className="text-[11px] text-gray-500">
            {device === 'desktop' ? 'Install it on this computer, or on your phone' : `Open it from your home screen, like any app, for ${who}`}.
          </p>
        </div>
        <button onClick={install} className="btn-gold shrink-0 px-3 py-1.5 text-xs">
          <Download size={14} /> {canPrompt ? 'Install' : 'How to install'}
        </button>
        <button onClick={notNow} aria-label="Not now" className="shrink-0 p-1 text-gray-400"><X size={16} /></button>
      </div>
      {help && <InstallHelp device={device} onClose={() => setHelp(false)} />}
    </>
  )
}

/** Step-by-step install instructions for this phone or computer. */
export function InstallHelp({ device, onClose, link: given, intro }: { device: Device; onClose: () => void; link?: string; intro?: string }) {
  const img = useSiteImages()
  const [link, setLink] = useState(given || '')
  useEffect(() => { if (!given) setLink(shareOrigin() + '/login/') }, [given])
  const step = 'list-decimal pl-5 space-y-1.5 text-sm text-gray-700'
  return (
    <div className="fixed inset-0 z-[70] flex items-end justify-center bg-black/40 p-3 sm:items-center print:hidden" onClick={onClose}>
      <div className="w-full max-w-md space-y-4 rounded-lg bg-white p-5 max-h-[90dvh] overflow-y-auto overscroll-contain" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-start justify-between gap-3">
          <h2 className="font-semibold text-empire-navy">Install the Empire app</h2>
          <button onClick={onClose} aria-label="Close" className="p-1 text-gray-400"><X size={18} /></button>
        </div>
        {intro && <p className="text-sm text-gray-600 -mt-2">{intro}</p>}

        {device === 'ios-safari' && (
          <ol className={step}>
            <li>Tap <Share size={14} className="inline -mt-0.5" /> <b>Share</b> at the bottom of Safari (top right on iPad).</li>
            <li>Scroll down and tap <PlusSquare size={14} className="inline -mt-0.5" /> <b>Add to Home Screen</b>.</li>
            <li>Tap <b>Add</b>. The Empire icon appears on your home screen.</li>
          </ol>
        )}
        {device === 'ios-other' && (
          <ol className={step}>
            <li>On iPhone the app installs from <b>Safari</b> only. Copy this link and open it in Safari:
              <span className="mt-1 block break-all rounded bg-gray-50 px-2 py-1 text-xs">{link}</span></li>
            <li>In Safari tap <Share size={14} className="inline -mt-0.5" /> <b>Share</b>, then <PlusSquare size={14} className="inline -mt-0.5" /> <b>Add to Home Screen</b>, then <b>Add</b>.</li>
          </ol>
        )}
        {device === 'android' && (
          <ol className={step}>
            <li>Open this page in <b>Chrome</b> (or Samsung Internet).</li>
            <li>Tap <MoreVertical size={14} className="inline -mt-0.5" /> at the top right (in Samsung Internet, the ☰ menu at the bottom).</li>
            <li>Tap <b>Install app</b> or <b>Add to Home screen</b>, then <b>Install</b>.</li>
          </ol>
        )}
        {device === 'desktop' && (
          <>
            <ol className={step}>
              <li>In <b>Chrome</b> or <b>Edge</b>, click the install icon at the right of the address bar, or open the ⋮ menu and choose <b>Install Empire</b> (Edge: <b>Apps → Install this site as an app</b>).</li>
              <li>To put it on your phone, scan this code with the phone&apos;s camera and follow the steps it shows.</li>
            </ol>
            <img src={img('qr_get_app')} alt="QR code that opens the Get the app page" className="mx-auto h-40 w-40" />
          </>
        )}
        <p className="text-xs text-gray-500">
          After that, open Empire from the icon. {intro ? 'It' : 'You stay signed in, and it'} opens full screen like any other app.
        </p>
        <button onClick={onClose} className="btn-navy w-full justify-center text-sm">Done</button>
      </div>
    </div>
  )
}
