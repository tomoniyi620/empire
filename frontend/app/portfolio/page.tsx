'use client'
import { useState, useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import PortfolioModal from '@/components/public/PortfolioModal'
import { getPublicPortfolio, getContentSection, recordVisit } from '@/lib/api'
import type { PortfolioItem } from '@/lib/types'
import { generateSessionId } from '@/lib/utils'

export default function PortfolioPage() {
  const [filter, setFilter] = useState('All')
  const [selectedItem, setSelectedItem] = useState<PortfolioItem | null>(null)
  const { data: items = [] } = useQuery<PortfolioItem[]>({
    queryKey: ['portfolio', 'public'],
    queryFn: getPublicPortfolio,
  })
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })

  useEffect(() => {
    const sid = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sid)
    recordVisit('/portfolio', document.referrer, sid)
  }, [])

  const categories: string[] = ['All', ...Array.from(new Set(items.map((i) => i.category).filter((c): c is string => c !== null)))]
  const filtered = filter === 'All' ? items : items.filter((i) => i.category === filter)

  return (
    <>
      <Navbar />
      <main className="pt-24">
        {/* Header */}
        <div className="bg-empire-navy py-20 text-center">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Our Work</p>
          <h1 className="section-title text-white text-4xl md:text-5xl">Portfolio</h1>
          <div className="gold-divider" />
          <p className="text-gray-400 mt-4 max-w-xl mx-auto">
            Hover over each project to reveal the stunning after transformation
          </p>
        </div>

        {/* Filters */}
        <div className="bg-empire-cream py-6 sticky top-16 z-10 shadow-sm">
          <div className="container mx-auto px-4 flex flex-wrap gap-3 justify-center">
            {categories.map((cat) => (
              <button
                key={cat}
                type="button"
                onClick={() => setFilter(cat)}
                className={`px-5 py-2 rounded-sm text-sm font-medium transition-all ${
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

  return (
    <div className="card overflow-hidden">
      {/* After images — shown first */}
      <ImageStrip label="After" images={afterImages} title={item.title} variant="gold" onImageClick={onSelect} />

      {/* Before images — shown below */}
      <ImageStrip label="Before" images={beforeImages} title={item.title} variant="navy" onImageClick={onSelect} />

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
