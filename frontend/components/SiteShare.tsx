'use client'
import { useEffect, useState } from 'react'
import { BookOpen, Copy, ExternalLink, FileText, Globe, MessageCircle, Share2, X } from 'lucide-react'
import toast from 'react-hot-toast'
import { useCampaign } from '@/components/public/Campaign'
import { copyText, nativeShare, smsUrl, whatsappUrl } from '@/lib/share'
import { shareOrigin } from '@/lib/site'

/*
 * The website, from inside the staff app and the portals: open it (in the browser, staying signed in here) and share
 * its link. Staff also get the current flier and booklet to open and share. The flier and booklet follow
 * Site Settings → Customer financing, as on the homepage.
 */

const PHONE_LINE = 'Call or chat 09066059936'

type Item = { key: string; title: string; note: string; url: string; text: string; icon: typeof Globe }

function ShareRow({ item }: { item: Item }) {
  const Icon = item.icon
  const btn = 'inline-flex items-center justify-center gap-1 min-h-[40px] px-3 rounded-md border border-gray-200 text-xs font-medium text-empire-navy hover:border-empire-gold'
  async function share() {
    if (!(await nativeShare(item.title, item.text, item.url))) window.open(whatsappUrl(`${item.text}`), '_blank', 'noopener')
  }
  async function copy() {
    if (await copyText(item.url)) toast.success('Link copied')
    else toast.error('Could not copy. Press and hold Open to copy the link.')
  }
  return (
    <li className="py-3">
      <div className="flex items-start gap-3">
        <span className="w-9 h-9 rounded-full bg-empire-cream flex items-center justify-center shrink-0"><Icon size={18} className="text-empire-navy" /></span>
        <div className="min-w-0 flex-1">
          <p className="font-semibold text-sm text-empire-navy">{item.title}</p>
          <p className="text-xs text-gray-500">{item.note}</p>
          <div className="flex flex-wrap gap-1.5 mt-2">
            <a href={item.url} target="_blank" rel="noreferrer" className={`${btn} bg-empire-navy text-white border-empire-navy hover:text-empire-gold`}>
              <ExternalLink size={14} /> Open
            </a>
            <a href={whatsappUrl(item.text)} target="_blank" rel="noreferrer" className={btn}><MessageCircle size={14} /> WhatsApp</a>
            <a href={smsUrl(item.text)} className={btn}>SMS</a>
            <button type="button" onClick={share} className={btn}><Share2 size={14} /> Share</button>
            <button type="button" onClick={copy} className={btn}><Copy size={14} /> Copy link</button>
          </div>
        </div>
      </div>
    </li>
  )
}

/** Globe button for a header; opens the panel. withDocs adds the flier and booklet (staff). */
export default function SiteShare({ withDocs = false }: { withDocs?: boolean }) {
  const [open, setOpen] = useState(false)
  const c = useCampaign()

  useEffect(() => {
    if (!open) return
    const esc = (e: KeyboardEvent) => e.key === 'Escape' && setOpen(false)
    window.addEventListener('keydown', esc)
    return () => window.removeEventListener('keydown', esc)
  }, [open])

  const site = `${shareOrigin()}/`
  const abs = (u: string) => (/^https?:/i.test(u) ? u : `${shareOrigin()}${u}`)
  const items: Item[] = [
    {
      key: 'site', title: 'Our website', note: 'Solar packages, automobiles and construction. Opens in your browser; you stay signed in here.',
      url: site, icon: Globe,
      text: `Empire International Limited: solar power, automobiles and construction.\n${site}\n${PHONE_LINE}`,
    },
  ]
  if (withDocs && c.flier) items.push({
    key: 'flier', title: `${c.title} flier`, note: 'The current flier, as on the homepage.', url: abs(c.flier), icon: FileText,
    text: `Empire International Limited: ${c.title} flier\n${abs(c.flier)}\n${PHONE_LINE}`,
  })
  if (withDocs && c.booklet) items.push({
    key: 'booklet', title: `${c.title} booklet`, note: 'The full booklet with every package.', url: abs(c.booklet), icon: BookOpen,
    text: `Empire International Limited: ${c.title} booklet\n${abs(c.booklet)}\n${PHONE_LINE}`,
  })

  return (
    <>
      <button type="button" onClick={() => setOpen(true)} aria-label={withDocs ? 'Website, flier and booklet' : 'Website'}
        className="p-2 text-gray-300 hover:text-empire-gold">
        <Globe size={18} />
      </button>
      {open && (
        <div className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/40" onClick={() => setOpen(false)}>
          <div role="dialog" aria-modal="true" aria-label="Website and sharing" onClick={(e) => e.stopPropagation()}
            className="w-full sm:max-w-md bg-white text-gray-800 rounded-t-2xl sm:rounded-2xl p-4 max-h-[85vh] overflow-y-auto"
            style={{ paddingBottom: 'calc(1rem + env(safe-area-inset-bottom))' }}>
            <div className="flex items-center justify-between">
              <h2 className="font-heading font-semibold text-empire-navy">{withDocs ? 'Website, flier and booklet' : 'Our website'}</h2>
              <button type="button" onClick={() => setOpen(false)} aria-label="Close" className="p-2 -mr-2 text-gray-500"><X size={18} /></button>
            </div>
            <p className="text-xs text-gray-500">Open it yourself, or send the link to a customer, friend or family.</p>
            <ul className="divide-y divide-gray-100">{items.map((i) => <ShareRow key={i.key} item={i} />)}</ul>
          </div>
        </div>
      )}
    </>
  )
}
