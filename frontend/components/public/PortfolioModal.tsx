'use client'
import { useState, useEffect, useCallback } from 'react'
import { X, ChevronLeft, ChevronRight } from 'lucide-react'
import type { PortfolioItem } from '@/lib/types'

interface Props {
  item: PortfolioItem
  onClose: () => void
}

export default function PortfolioModal({ item, onClose }: Props) {
  const afterImages: string[]  = item.afterImages?.length  ? item.afterImages  : item.afterImage  ? [item.afterImage]  : []
  const beforeImages: string[] = item.beforeImages?.length ? item.beforeImages : item.beforeImage ? [item.beforeImage] : []

  const initialTab = afterImages.length > 0 ? 'after' : 'before'
  const [activeTab, setActiveTab] = useState<'after' | 'before'>(initialTab as 'after' | 'before')
  const [imgIndex, setImgIndex] = useState(0)

  const images = activeTab === 'after' ? afterImages : beforeImages

  const prev = useCallback(() => setImgIndex((i) => (i === 0 ? images.length - 1 : i - 1)), [images.length])
  const next = useCallback(() => setImgIndex((i) => (i === images.length - 1 ? 0 : i + 1)), [images.length])

  useEffect(() => { setImgIndex(0) }, [activeTab])

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
      if (e.key === 'ArrowLeft') prev()
      if (e.key === 'ArrowRight') next()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose, prev, next])

  // Prevent body scroll while modal is open
  useEffect(() => {
    document.body.style.overflow = 'hidden'
    return () => { document.body.style.overflow = '' }
  }, [])

  const currentSrc = images[imgIndex] || '/images/placeholder.jpg'
  const hasAfter  = afterImages.length  > 0
  const hasBefore = beforeImages.length > 0

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 backdrop-blur-sm p-4"
      onClick={(e) => { if (e.target === e.currentTarget) onClose() }}
    >
      <div className="relative bg-white w-full max-w-4xl max-h-[90vh] overflow-y-auto rounded-xl shadow-2xl flex flex-col">

        {/* Close */}
        <button
          onClick={onClose}
          aria-label="Close"
          className="absolute top-4 right-4 z-20 bg-empire-navy text-white rounded-full w-8 h-8 flex items-center justify-center hover:bg-empire-navy/80 transition-colors"
        >
          <X size={16} />
        </button>

        {/* Main image */}
        <div className="relative bg-black" style={{ aspectRatio: '16/9' }}>
          <img
            key={currentSrc}
            src={currentSrc}
            alt={`${item.title} — ${activeTab} ${imgIndex + 1}`}
            className="w-full h-full object-contain"
            onError={(e) => { (e.target as HTMLImageElement).src = '/images/placeholder.jpg' }}
          />

          {images.length > 1 && (
            <>
              <button
                onClick={prev}
                className="absolute left-3 top-1/2 -translate-y-1/2 bg-black/50 text-white rounded-full w-10 h-10 flex items-center justify-center hover:bg-black/70 transition-colors"
              >
                <ChevronLeft size={20} />
              </button>
              <button
                onClick={next}
                className="absolute right-3 top-1/2 -translate-y-1/2 bg-black/50 text-white rounded-full w-10 h-10 flex items-center justify-center hover:bg-black/70 transition-colors"
              >
                <ChevronRight size={20} />
              </button>
              <span className="absolute bottom-3 right-3 bg-black/60 text-white text-xs px-2 py-1 rounded select-none">
                {imgIndex + 1} / {images.length}
              </span>
            </>
          )}

          {hasAfter && hasBefore && (
            <span className={`absolute top-3 left-3 text-xs font-semibold px-2 py-1 rounded pointer-events-none ${activeTab === 'after' ? 'bg-empire-gold text-empire-navy' : 'bg-empire-navy text-white'}`}>
              {activeTab === 'after' ? 'After' : 'Before'}
            </span>
          )}
        </div>

        {/* Before / After tabs */}
        {(hasAfter && hasBefore) && (
          <div className="flex border-b border-gray-200 shrink-0">
            <button
              onClick={() => setActiveTab('after')}
              className={`flex-1 py-3 text-sm font-medium transition-colors ${activeTab === 'after' ? 'bg-empire-gold/10 text-empire-navy border-b-2 border-empire-gold' : 'text-gray-500 hover:text-empire-navy'}`}
            >
              After ({afterImages.length})
            </button>
            <button
              onClick={() => setActiveTab('before')}
              className={`flex-1 py-3 text-sm font-medium transition-colors ${activeTab === 'before' ? 'bg-empire-navy/10 text-empire-navy border-b-2 border-empire-navy' : 'text-gray-500 hover:text-empire-navy'}`}
            >
              Before ({beforeImages.length})
            </button>
          </div>
        )}

        {/* Thumbnails */}
        {images.length > 1 && (
          <div className="flex gap-2 px-4 py-3 overflow-x-auto bg-gray-50 shrink-0">
            {images.map((src, i) => (
              <button
                key={src}
                onClick={() => setImgIndex(i)}
                className={`shrink-0 w-16 h-16 rounded overflow-hidden border-2 transition-all ${i === imgIndex ? 'border-empire-gold' : 'border-transparent opacity-70 hover:opacity-100'}`}
              >
                <img
                  src={src}
                  alt={`Thumbnail ${i + 1}`}
                  className="w-full h-full object-cover"
                  onError={(e) => { (e.target as HTMLImageElement).src = '/images/placeholder.jpg' }}
                />
              </button>
            ))}
          </div>
        )}

        {/* Details */}
        <div className="p-6 shrink-0">
          <h2 className="font-heading font-semibold text-empire-navy text-2xl mb-2">{item.title}</h2>
          {item.description && <p className="text-gray-600 mb-4 leading-relaxed">{item.description}</p>}
          <div className="flex flex-wrap gap-3 text-sm">
            {item.category && (
              <span className="bg-empire-navy/10 text-empire-navy px-3 py-1 rounded text-xs font-medium">{item.category}</span>
            )}
            {item.location     && <span className="text-gray-500">📍 {item.location}</span>}
            {item.projectValue && <span className="text-empire-gold font-semibold">{item.projectValue}</span>}
            {item.completionDate && <span className="text-gray-400">{item.completionDate}</span>}
          </div>
        </div>
      </div>
    </div>
  )
}
