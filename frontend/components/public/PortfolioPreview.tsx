'use client'
import { useState } from 'react'
import Link from 'next/link'
import { ArrowRight } from 'lucide-react'
import type { PortfolioItem } from '@/lib/types'
import PortfolioModal from '@/components/public/PortfolioModal'

interface PortfolioPreviewProps {
  items: PortfolioItem[]
  eyebrow?: string
  title?: string
  subtitle?: string
  viewAllHref?: string
  /** Shown instead of the tiles when there are no projects. */
  emptyText?: string
  /** false: no "View All Projects" button (on the Projects page itself) */
  viewAll?: boolean
}

export default function PortfolioPreview({
  items,
  eyebrow = 'Our Work',
  title = 'Portfolio',
  subtitle = 'Transformations that speak for themselves — before and after',
  viewAllHref = '/portfolio',
  emptyText,
  viewAll = true,
}: Readonly<PortfolioPreviewProps>) {
  const preview = items.slice(0, 6)
  const [selectedItem, setSelectedItem] = useState<PortfolioItem | null>(null)

  return (
    <section id="portfolio" className="py-24 bg-empire-navy">
      <div className="container mx-auto px-4">
        <div className="text-center mb-16">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">{eyebrow}</p>
          <h2 className="section-title text-white">{title}</h2>
          <div className="gold-divider" />
          <p className="section-subtitle text-gray-400 mt-4">
            {subtitle}
          </p>
        </div>

        {preview.length === 0 && emptyText && (
          <p className="text-center text-gray-400">{emptyText}</p>
        )}

        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
          {preview.map((item) => (
            <BeforeAfterCard key={item.id} item={item} onSelect={() => setSelectedItem(item)} />
          ))}
        </div>

        {viewAll && (
          <div className="text-center mt-12">
            <Link href={viewAllHref} className="btn-gold">
              View All Projects <ArrowRight size={18} />
            </Link>
          </div>
        )}
      </div>
      {selectedItem && <PortfolioModal item={selectedItem} onClose={() => setSelectedItem(null)} />}
    </section>
  )
}

function BeforeAfterCard({ item, onSelect }: Readonly<{ item: PortfolioItem; onSelect: () => void }>) {
  let afterImages: string[]  = item.afterImages?.length  ? item.afterImages  : []
  if (!afterImages.length  && item.afterImage)  afterImages  = [item.afterImage]

  let beforeImages: string[] = item.beforeImages?.length ? item.beforeImages : []
  if (!beforeImages.length && item.beforeImage) beforeImages = [item.beforeImage]

  // If no after image, fall back to before image for the main display
  const hasAfter  = afterImages.length > 0
  const mainSrc   = hasAfter ? afterImages[0] : (beforeImages[0] || '/images/placeholder.jpg')
  const hoverSrc  = beforeImages[0] || mainSrc
  const hasImages = afterImages.length > 0 || beforeImages.length > 0
  // "Before" and "After" only mean something when both sets of pictures were uploaded
  const both      = hasAfter && beforeImages.length > 0

  return (
    <div
      role="button"
      tabIndex={0}
      className="group relative overflow-hidden rounded-xl bg-empire-navy-light cursor-pointer"
      onClick={onSelect}
      onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect() } }}
      aria-label={`View details for ${item.title}`}
    >
      <div className="relative aspect-[4/3] overflow-hidden">
        {/* After image — shown by default (falls back to before if after is unavailable) */}
        <img
          src={mainSrc}
          alt={both ? `${item.title} — after` : item.title}
          className="absolute inset-0 w-full h-full object-cover transition-all duration-500 scale-100 group-hover:scale-105"
          onError={(e) => { (e.target as HTMLImageElement).src = '/images/placeholder.jpg' }}
        />

        {/* Before image — fades in on hover (only when both before and after exist) */}
        {both && (
          <img
            src={hoverSrc}
            alt={`${item.title} — before`}
            className="absolute inset-0 w-full h-full object-cover opacity-0 transition-all duration-500 scale-105 group-hover:opacity-100 group-hover:scale-100"
            onError={(e) => { (e.target as HTMLImageElement).src = '/images/placeholder.jpg' }}
          />
        )}

        {!hasImages && (
          <div className="absolute inset-0 bg-empire-navy flex items-center justify-center">
            <span className="text-gray-500 text-sm">No images</span>
          </div>
        )}

        {/* "After" badge — default visible, hides on hover (only when both before and after exist) */}
        {both && (
          <div className="absolute top-3 left-3 bg-empire-gold text-empire-navy text-xs font-semibold px-2 py-1 rounded transition-opacity duration-300 group-hover:opacity-0 pointer-events-none">
            After
          </div>
        )}

        {/* "Before" badge — on hover, only when both before and after exist */}
        {both && (
          <div className="absolute top-3 left-3 text-xs font-semibold px-2 py-1 rounded pointer-events-none transition-opacity duration-300 bg-empire-navy/80 text-white opacity-0 group-hover:opacity-100">
            Before
          </div>
        )}

        {item.category && (
          <div className="absolute top-3 right-3 bg-empire-gold/90 text-empire-navy text-xs font-semibold px-2 py-1 rounded pointer-events-none">
            {item.category}
          </div>
        )}
      </div>

      <div className="p-5">
        <h3 className="font-heading font-semibold text-white text-lg mb-1">{item.title}</h3>
        {item.location && <p className="text-gray-400 text-sm">{item.location}</p>}
        {item.description && (
          <p className="text-gray-500 text-sm mt-2 line-clamp-2">{item.description}</p>
        )}
        {item.projectValue && (
          <div className="mt-3 text-empire-gold font-semibold text-sm">{item.projectValue}</div>
        )}
      </div>
    </div>
  )
}
