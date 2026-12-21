'use client'
import { useEffect, useState } from 'react'
import Link from 'next/link'
import { Download, LogIn, Share, PlusSquare, MoreVertical, Sun } from 'lucide-react'
import ShareButtons from '@/components/share/ShareButtons'
import { appInviteText, getAppLink } from '@/lib/share'
import { useSiteImages } from '@/lib/siteImages'
import Tagline from '@/components/Tagline'

/* Public "Get the app" page: what the QR codes, fliers and WhatsApp invites point to. */
export default function GetAppPage() {
  const img = useSiteImages()
  const [installEvt, setInstallEvt] = useState<any>(null)
  const [installed, setInstalled] = useState(false)
  const [ios, setIos] = useState(false)
  const [link, setLink] = useState('')

  useEffect(() => {
    setLink(getAppLink())
    const ua = navigator.userAgent || ''
    setIos(/iphone|ipad|ipod/i.test(ua))
    setInstalled(window.matchMedia?.('(display-mode: standalone)').matches || (navigator as any).standalone === true)
    const onPrompt = (e: any) => { e.preventDefault(); setInstallEvt(e) }
    window.addEventListener('beforeinstallprompt', onPrompt)
    if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js').catch(() => {})
    return () => window.removeEventListener('beforeinstallprompt', onPrompt)
  }, [])

  async function install() {
    if (!installEvt) return
    installEvt.prompt()
    try { await installEvt.userChoice } catch {}
    setInstallEvt(null)
  }

  return (
    <div className="min-h-screen bg-empire-cream">
      <main className="max-w-md mx-auto px-5 py-8 space-y-6" style={{ paddingBottom: 'calc(2rem + env(safe-area-inset-bottom))' }}>
        <div className="text-center">
          <img src={img('logo_full')} alt="Empire International Limited: Powering Progress. Moving Possibilities. Building Legacies." className="w-44 mx-auto" />
          <h1 className="font-heading text-2xl font-semibold text-empire-navy mt-4">Get the Empire app</h1>
          <p className="text-sm text-gray-600 mt-1">Solar packages and prices, cars and construction: chat with us and get a quote, any time. Customers, staff, technicians, suppliers and marketers sign in to their own portal.</p>
        </div>

        <div className="space-y-2">
          <Link href="/login" className="btn-gold w-full flex items-center justify-center gap-2 py-3">
            <LogIn size={18} /> Sign in
          </Link>
          {installEvt && !installed && (
            <button onClick={install} className="w-full flex items-center justify-center gap-2 border border-empire-navy text-empire-navy rounded-md py-3 bg-white">
              <Download size={18} /> Install the app on this phone
            </button>
          )}
          <Link href="/solar-energy" className="w-full flex items-center justify-center gap-2 border border-gray-200 text-empire-navy rounded-md py-3 bg-white">
            <Sun size={18} /> See packages and prices
          </Link>
          {installed && <p className="text-center text-xs text-green-700">The app is installed on this phone.</p>}
          <p className="text-center text-xs text-gray-500">No login needed to browse and get a quote. Customers get their login from Empire by WhatsApp or SMS. Call or chat 09066059936.</p>
        </div>

        {!installed && (
          <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
            <h2 className="text-sm font-semibold text-empire-navy">Put it on your home screen</h2>
            <div className={`space-y-2 text-sm text-gray-700 ${ios ? '' : 'order-2'}`}>
              <div className="font-medium text-xs uppercase tracking-wide text-gray-500">iPhone (Safari)</div>
              <ol className="list-decimal pl-5 space-y-1">
                <li>Open this page in <b>Safari</b>.</li>
                <li>Tap <Share size={14} className="inline -mt-0.5" /> <b>Share</b> at the bottom.</li>
                <li>Tap <PlusSquare size={14} className="inline -mt-0.5" /> <b>Add to Home Screen</b>, then <b>Add</b>.</li>
              </ol>
            </div>
            <div className="space-y-2 text-sm text-gray-700">
              <div className="font-medium text-xs uppercase tracking-wide text-gray-500">Android (Chrome)</div>
              <ol className="list-decimal pl-5 space-y-1">
                <li>Open this page in <b>Chrome</b>.</li>
                <li>Tap <MoreVertical size={14} className="inline -mt-0.5" /> at the top right.</li>
                <li>Tap <b>Install app</b> or <b>Add to Home screen</b>.</li>
              </ol>
            </div>
            <p className="text-xs text-gray-500">The Empire icon then opens the app full screen, like any other app.</p>
          </section>
        )}

        <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3 text-center">
          <h2 className="text-sm font-semibold text-empire-navy">On a computer? Scan this with your phone</h2>
          <img src={img('qr_get_app')} alt="QR code that opens this page" className="w-48 h-48 mx-auto" />
          <p className="text-xs text-gray-500 break-all">{link}</p>
        </section>

        <section className="space-y-2">
          <h2 className="text-sm font-semibold text-empire-navy text-center">Send this page to someone</h2>
          <div className="flex justify-center">
            <ShareButtons text={appInviteText()} subject="Get the Empire International Limited app" url={link} />
          </div>
        </section>

        <p className="text-center text-[11px] text-gray-400">
          Empire International Limited · RC 1224024 · 11 Crescent C Close House 7, Kado Estate, Abuja
        </p>
        <Tagline variant="app" />
      </main>
    </div>
  )
}
