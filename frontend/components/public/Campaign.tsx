'use client'
import { useEffect, useState } from 'react'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Download, ExternalLink, Megaphone, Share2, X } from 'lucide-react'
import { getContentSection } from '@/lib/api'
import { useFeatures, useFinancing, withoutFinance } from '@/lib/financing'

/** The current campaign flier (Admin → Site Settings → Current Campaign). Blank values fall back to these. */
export const CAMPAIGN_DEFAULTS = {
  enabled: 'Yes',
  button_label: 'Current campaign',
  title: 'Own Your Power',
  text: 'Our solar and battery packages, supplied and installed, with one clear price on every package. Download the flier, or share it with family and friends.',
  flier_url: '/portal-docs/Own_Your_Power_Flier_Cash.pdf',
  preview_url: '/portal-docs/Own_Your_Power_Flier_Cash_preview.jpg',
  preview2_url: '/portal-docs/Own_Your_Power_Flier_Cash_preview_p2.jpg',
}

/** Page 3 of the built-in fliers (the same in both): generator or solar, at the fuel prices when it was made. */
const PAGE3_PREVIEW = '/portal-docs/Own_Your_Power_Flier_Cash_preview_p3.jpg'

/** Cash-only flier (no finance plans), used while Site Settings → Customer financing is off. */
export const CASH_FLIER = {
  flier_url: '/portal-docs/Own_Your_Power_Flier_Cash.pdf',
  preview_url: '/portal-docs/Own_Your_Power_Flier_Cash_preview.jpg',
  preview2_url: '/portal-docs/Own_Your_Power_Flier_Cash_preview_p2.jpg',
  booklet_url: '/portal-docs/Own_Your_Power_Booklet_Cash.pdf',
}

/** Booklet with finance plans, used while Site Settings → Customer financing is on. */
const FINANCE_BOOKLET = '/portal-docs/Own_Your_Power_Booklet.pdf'
const BOOKLET_PAGES = 5
/** Pictures of the built-in booklet pages, made from the PDF: Own_Your_Power_Booklet_p1.jpg and so on. */
const bookletPictures = (pdf: string) =>
  Array.from({ length: BOOKLET_PAGES }, (_, i) => pdf.replace(/\.pdf$/i, `_p${i + 1}.jpg`))

export function useCampaign() {
  const { data = {} } = useQuery<Record<string, string>>({
    queryKey: ['content', 'campaign'],
    queryFn: () => getContentSection('campaign'),
  })
  const { data: features, isLoading } = useFeatures()
  const financing = useFinancing()
  const v = (k: keyof typeof CAMPAIGN_DEFAULTS) => (data[k] || '').trim() || CAMPAIGN_DEFAULTS[k]
  // the flier shows finance plans: with financing off, the cash-only version is used (built in, or uploaded in
  // Site Settings → Customer financing)
  const flier = financing ? v('flier_url') : (features.flier_url_no_finance || '').trim() || CASH_FLIER.flier_url
  const preview = financing ? v('preview_url') : (features.preview_url_no_finance || '').trim() || CASH_FLIER.preview_url
  // page 2 of the flier: the built-in picture only goes with the built-in page 1, never with an uploaded flier
  const own = (x?: string) => (x || '').trim()
  const preview2 = financing
    ? own(data.preview2_url) || (own(data.preview_url) ? '' : CAMPAIGN_DEFAULTS.preview2_url)
    : own(features.preview2_url_no_finance) || (own(features.preview_url_no_finance) ? '' : CASH_FLIER.preview2_url)
  // page 3: only with the built-in flier (an uploaded flier brings its own pictures)
  const preview3 = financing ? (own(data.flier_url) || own(data.preview_url) ? '' : PAGE3_PREVIEW)
    : own(features.flier_url_no_finance) || own(features.preview_url_no_finance) ? '' : PAGE3_PREVIEW
  // the booklet: built-in versions come with page pictures; an uploaded booklet is offered as a download only
  const customBooklet = financing ? '' : own(features.booklet_url_no_finance)
  const booklet = customBooklet || (financing ? FINANCE_BOOKLET : CASH_FLIER.booklet_url)
  const bookletPages = customBooklet ? [] : bookletPictures(booklet)
  return {
    on: v('enabled').toLowerCase() !== 'no' && !isLoading && !!flier,
    buttonLabel: v('button_label'),
    title: v('title'),
    text: withoutFinance(v('text'), financing),
    flier,
    previews: [preview, preview2, preview3].filter(Boolean),
    booklet,
    bookletPages,
  }
}

/** Gold pill for the homepage hero: opens the flier with a download button. */
export function CampaignButton() {
  const c = useCampaign()
  const [open, setOpen] = useState(false)
  if (!c.on) return null
  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="group mb-6 inline-flex items-center gap-2.5 rounded-full border border-empire-gold/60 bg-empire-gold/15 py-1.5 pl-1.5 pr-4 text-sm text-white backdrop-blur transition-colors hover:bg-empire-gold/25"
      >
        <span className="flex h-7 w-7 items-center justify-center rounded-full bg-empire-gold text-empire-navy">
          <Megaphone size={15} aria-hidden="true" />
        </span>
        <span className="font-semibold text-empire-gold-light">{c.buttonLabel}:</span>
        <span className="text-white/90">{c.title}</span>
        <ArrowRight size={15} className="text-empire-gold-light transition-transform group-hover:translate-x-0.5" aria-hidden="true" />
      </button>
      {open && <CampaignModal c={c} onClose={() => setOpen(false)} />}
    </>
  )
}

/** Box under the package list: points to the campaign flier for full details. */
export function CampaignMoreInfo() {
  const c = useCampaign()
  const [open, setOpen] = useState(false)
  if (!c.on) return null
  return (
    <>
      <div className="mt-6 flex flex-col gap-4 rounded-2xl border border-empire-gold/40 bg-empire-cream/60 p-5 sm:flex-row sm:items-center">
        <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-empire-gold text-empire-navy">
          <Megaphone size={20} aria-hidden="true" />
        </span>
        <p className="flex-1 text-sm leading-relaxed text-gray-700">
          <span className="font-semibold text-empire-navy">More information in our current campaign, {c.title}.</span>{' '}
          The flier and booklet explain what each package runs, how it works and what is included.
        </p>
        <button type="button" onClick={() => setOpen(true)} className="btn-navy self-start whitespace-nowrap text-sm sm:self-auto">
          View the flier <ArrowRight size={16} aria-hidden="true" />
        </button>
      </div>
      {open && <CampaignModal c={c} withBooklet onClose={() => setOpen(false)} />}
    </>
  )
}

function CampaignModal({ c, onClose, withBooklet = false }: { c: ReturnType<typeof useCampaign>; onClose: () => void; withBooklet?: boolean }) {
  const [tab, setTab] = useState<'flier' | 'booklet'>('flier')
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    document.addEventListener('keydown', onKey)
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.removeEventListener('keydown', onKey)
      document.body.style.overflow = overflow
    }
  }, [onClose])

  const absolute = (u: string) => (typeof window === 'undefined' || /^https?:/i.test(u) ? u : window.location.origin + u)
  const isBooklet = withBooklet && tab === 'booklet'
  const doc = isBooklet ? c.booklet : c.flier
  const pages = isBooklet ? c.bookletPages : c.previews
  const kind = isBooklet ? 'booklet' : 'flier'
  const fileName = c.title.replace(/[^a-z0-9]+/gi, '_').replace(/^_|_$/g, '') + (isBooklet ? '_Booklet.pdf' : '_Flier.pdf')
  const wa = `https://wa.me/?text=${encodeURIComponent(`${c.title} – Empire International\n${absolute(doc)}`)}`
  const isPdf = /\.pdf($|\?)/i.test(doc)

  return (
    <div className="fixed inset-0 z-[60] flex items-end justify-center bg-empire-navy-dark/70 p-0 backdrop-blur-sm sm:items-center sm:p-6"
      role="dialog" aria-modal="true" aria-label={c.title} onClick={onClose}>
      <div className="relative flex max-h-[94vh] w-full max-w-4xl flex-col overflow-hidden rounded-t-3xl bg-white shadow-2xl sm:rounded-3xl md:flex-row"
        onClick={(e) => e.stopPropagation()}>
        <button type="button" onClick={onClose} aria-label="Close"
          className="absolute right-3 top-3 z-10 rounded-full bg-white/90 p-2 text-empire-navy shadow hover:bg-white">
          <X size={18} />
        </button>

        <div key={kind} className="min-h-0 flex-1 overflow-y-auto bg-empire-cream md:max-w-[55%]">
          {withBooklet && (
            <div className="sticky top-0 z-[5] flex gap-1 bg-empire-cream/95 p-2 pr-14 backdrop-blur md:pr-2" role="tablist">
              {(['flier', 'booklet'] as const).map((t) => (
                <button key={t} type="button" role="tab" aria-selected={tab === t} onClick={() => setTab(t)}
                  className={`flex-1 rounded-full px-4 py-2 text-sm font-semibold transition-colors ${
                    tab === t ? 'bg-empire-navy text-white' : 'text-empire-navy hover:bg-white'}`}>
                  {t === 'flier' ? 'Flier' : 'Booklet'}
                  {t === 'booklet' && c.bookletPages.length > 0 && <span className="font-normal opacity-70"> ({c.bookletPages.length} pages)</span>}
                </button>
              ))}
            </div>
          )}
          {pages.length ? (
            <a href={doc} target="_blank" rel="noopener noreferrer" title={`Open the full ${kind}`} className="block space-y-2">
              {pages.map((src, i) => (
                <img key={src} src={src} className="block w-full" loading={i ? 'lazy' : undefined}
                  alt={pages.length > 1 ? `${c.title} ${kind}, page ${i + 1} of ${pages.length}` : `${c.title} ${kind}`} />
              ))}
            </a>
          ) : (
            <a href={doc} target="_blank" rel="noopener noreferrer"
              className="flex h-64 items-center justify-center text-sm font-semibold text-empire-navy underline underline-offset-4">
              Open the {kind} to view it
            </a>
          )}
        </div>

        <div className="flex flex-col gap-5 bg-energy-gradient p-6 text-white md:w-[45%] md:p-8">
          <div>
            <p className="mb-3 inline-flex items-center gap-2 text-xs font-semibold uppercase tracking-[0.2em] text-empire-gold">
              <Megaphone size={14} aria-hidden="true" /> {c.buttonLabel}
            </p>
            <h2 className="font-heading text-3xl font-extrabold leading-tight">{c.title}</h2>
            <div className="my-4 h-1 w-14 rounded-full bg-gold-gradient" />
            <p className="leading-relaxed text-blue-50/80">{c.text}</p>
          </div>
          <div className="mt-auto flex flex-col gap-3">
            <a href={doc} download={isPdf ? fileName : true} className="btn-gold justify-center py-3.5">
              <Download size={18} aria-hidden="true" /> Download {kind}
            </a>
            <div className="grid grid-cols-2 gap-3">
              <a href={wa} target="_blank" rel="noopener noreferrer"
                className="inline-flex items-center justify-center gap-2 rounded-full border border-white/30 px-4 py-2.5 text-sm font-semibold hover:bg-white/10">
                <Share2 size={16} aria-hidden="true" /> WhatsApp
              </a>
              <a href={doc} target="_blank" rel="noopener noreferrer"
                className="inline-flex items-center justify-center gap-2 rounded-full border border-white/30 px-4 py-2.5 text-sm font-semibold hover:bg-white/10">
                <ExternalLink size={16} aria-hidden="true" /> Open
              </a>
            </div>
            <Link href="/contact#contact" onClick={onClose} className="text-center text-sm text-empire-gold-light underline-offset-4 hover:underline">
              Get a free quote
            </Link>
          </div>
        </div>
      </div>
    </div>
  )
}
