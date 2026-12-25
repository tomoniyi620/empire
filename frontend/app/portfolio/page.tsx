'use client'
import { useState, useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import PortfolioModal from '@/components/public/PortfolioModal'
import PortfolioPreview from '@/components/public/PortfolioPreview'
import { getPublicPortfolio, getContentSection, recordVisit } from '@/lib/api'
import type { PortfolioItem } from '@/lib/types'
import { generateSessionId } from '@/lib/utils'

export default function PortfolioPage() {
  const [filter, setFilter] = useState('All')
  const [selectedItem, setSelectedItem] = useState<PortfolioItem | null>(null)
  // Featured Transformations rotate every 6 seconds; they hold still while the pointer is over them
  const [tick, setTick] = useState(0)
  const [hold, setHold] = useState(false)
  useEffect(() => {
    if (hold) return
    const t = setInterval(() => { if (!document.hidden) setTick((n) => n + 1) }, 6000)
    return () => clearInterval(t)
  }, [hold])
  const { data: items = [] } = useQuery<PortfolioItem[]>({
    queryKey: ['portfolio', 'public'],
    queryFn: getPublicPortfolio,
  })
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })

  // /portfolio/?category=Construction opens with that category selected
  useEffect(() => {
    const wanted = new URLSearchParams(window.location.search).get('category')
    const match = wanted && items.find((i) => (i.category ?? '').trim().toLowerCase() === wanted.trim().toLowerCase())?.category
    if (match) setFilter(match.trim())
  }, [items])

  useEffect(() => {
    const sid = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sid)
    recordVisit('/portfolio', document.referrer, sid)
  }, [])

  // tabs in the order of the businesses: solar, then automobile, then construction, then anything else
  const rank = (c: string) => { const l = c.toLowerCase(); return /solar|energy/.test(l) ? 0 : /auto|car|vehicle/.test(l) ? 1 : /constr|build/.test(l) ? 2 : 3 }
  // "Automobile " and "Automobile" are one category
  const cat = (i: PortfolioItem) => (i.category ?? '').trim()
  const categories: string[] = ['All', ...Array.from(new Set(items.map(cat).filter((c) => !!c)))
    .sort((a, b) => rank(a) - rank(b) || a.localeCompare(b))]
  const filtered = filter === 'All' ? items : items.filter((i) => cat(i) === filter)
  // Featured Transformations: 3 solar, then 1 construction, then 2 automobile. Every few seconds each category's
  // tiles move on to its next projects (never the same project twice at once), keeping the 3-1-2 mix.
  // If a category has fewer projects than tiles, the gaps are filled from the rest (solar, automobile, construction order).
  const ofRank = (r: number) => items.filter((i) => rank(cat(i)) === r)
  const turn = (list: PortfolioItem[], count: number) => {
    if (list.length <= count) return list
    const start = (tick * count) % list.length
    return Array.from({ length: count }, (_, j) => list[(start + j) % list.length])
  }
  const picked = [...turn(ofRank(0), 3), ...turn(ofRank(2), 1), ...turn(ofRank(1), 2)]
  const rest = items.map((it, n) => ({ it, n })).filter((x) => !picked.includes(x.it))
    .sort((a, b) => rank(cat(a.it)) - rank(cat(b.it)) || a.n - b.n).map((x) => x.it)
  const featured = [...picked, ...rest]

  return (
    <>
      <Navbar />
      <main className="pt-[108px]">
        {/* Header */}
        <div className="bg-energy-gradient py-20 text-center">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Projects</p>
          <h1 className="section-title text-white text-4xl md:text-5xl">Our Work</h1>
          <div className="gold-divider" />
          <p className="text-gray-400 mt-4 max-w-xl mx-auto">
            Solar, automobile and construction projects we have delivered
          </p>
        </div>

        {/* Our Work: the featured before-and-after showcase (moved here from the Company page) */}
        {items.length > 0 && (
          <div onMouseEnter={() => setHold(true)} onMouseLeave={() => setHold(false)} onFocus={() => setHold(true)} onBlur={() => setHold(false)}>
            <PortfolioPreview items={featured} eyebrow="Featured" title="Transformations" viewAll={false}
              subtitle="Hover over a project to see the before. Tap it for the full story." />
          </div>
        )}

        {/* Filters */}
        <div id="all-projects" className="bg-empire-cream py-6 sticky top-16 z-10 shadow-sm">
          <div className="container mx-auto px-4 flex flex-wrap gap-3 justify-center">
            {categories.map((cat) => (
              <button
                key={cat}
                type="button"
                onClick={() => setFilter(cat)}
                className={`px-5 py-2 rounded-xl text-sm font-medium transition-all ${
                  filter === cat
                    ? 'bg-empire-navy text-empire-gold'
                    : 'bg-white text-gray-600 hover:border-empire-gold border border-gray-200'
                }`}
              >
                {cat}
              </button>
            ))}
          </div>
        </div>

        {/* Grid */}
        <div className="container mx-auto px-4 py-16">
          {filtered.length === 0 ? (
            <div className="text-center py-20 text-gray-400">No projects in this category yet.</div>
          ) : (
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-8">
              {filtered.map((item) => (
                <PortfolioCard key={item.id} item={item} onSelect={() => setSelectedItem(item)} />
              ))}
            </div>
          )}
        </div>
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
      {selectedItem && <PortfolioModal item={selectedItem} onClose={() => setSelectedItem(null)} />}
    </>
  )
}

function PortfolioCard({ item, onSelect }: Readonly<{ item: PortfolioItem; onSelect: () => void }>) {
  let afterImages: string[]  = item.afterImages?.length  ? item.afterImages  : []
  if (!afterImages.length  && item.afterImage)  afterImages  = [item.afterImage]

  let beforeImages: string[] = item.beforeImages?.length ? item.beforeImages : []
  if (!beforeImages.length && item.beforeImage) beforeImages = [item.beforeImage]
  // "Before" and "After" only when both sets were uploaded; otherwise the pictures are just "Photos"
  const both = afterImages.length > 0 && beforeImages.length > 0

  return (
    <div className="card overflow-hidden">
      {/* After images — shown first */}
      <ImageStrip label={both ? 'After' : 'Photos'} images={afterImages} title={item.title} variant="gold" onImageClick={onSelect} />

      {/* Before images — shown below */}
      <ImageStrip label={both ? 'Before' : 'Photos'} images={beforeImages} title={item.title} variant="navy" onImageClick={onSelect} />

      <div className="p-5">
        <h3 className="font-heading font-semibold text-empire-navy text-lg mb-2">{item.title}</h3>
        {item.description && <p className="text-gray-600 text-sm mb-3 line-clamp-2">{item.description}</p>}
        <div className="flex flex-wrap gap-3 text-sm">
          {item.category && (
            <span className="bg-empire-navy/10 text-empire-navy px-2 py-0.5 rounded text-xs font-medium">
              {item.category}
            </span>
          )}
          {item.location && <span className="text-gray-500">📍 {item.location}</span>}
          {item.projectValue && <span className="text-empire-gold font-semibold">{item.projectValue}</span>}
          {item.completionDate && <span className="text-gray-400">{item.completionDate}</span>}
        </div>
      </div>
    </div>
  )
}

function ImageStrip({ label, images, title, variant, onImageClick }: Readonly<{
  label: string
  images: string[]
  title: string
  variant: 'gold' | 'navy'
  onImageClick?: () => void
}>) {
  if (!images.length) return null

  const headerCls = variant === 'gold'
    ? 'bg-empire-gold/20 text-empire-gold border-empire-gold/30'
    : 'bg-empire-navy/8 text-empire-navy border-empire-navy/20'

  return (
    <div className="border-b border-gray-100 last:border-b-0">
      <div className={`flex items-center justify-between px-4 py-1.5 border-b text-xs font-semibold uppercase tracking-wider ${headerCls}`}>
        <span>{label}</span>
        <span className="opacity-60 font-normal normal-case">{images.length} photo{images.length === 1 ? '' : 's'}</span>
      </div>
      <div className="grid grid-cols-5 gap-px bg-gray-100">
        {[0, 1, 2, 3, 4].map((slot) => {
          const url = images[slot]
          return url ? (
            <button
              key={url}
              type="button"
              className="aspect-square overflow-hidden bg-gray-200 cursor-pointer"
              onClick={onImageClick}
              aria-label="View full project details"
            >
              <img
                src={url}
                alt={`${title} ${label.toLowerCase()} ${slot + 1}`}
                className="w-full h-full object-cover hover:scale-110 transition-transform duration-300"
                onError={(e) => { (e.target as HTMLImageElement).src = '/images/placeholder.jpg' }}
              />
            </button>
          ) : (
            <div key={`${label}-empty-${slot}`} className="aspect-square bg-gray-50" />
          )
        })}
      </div>
    </div>
  )
}
