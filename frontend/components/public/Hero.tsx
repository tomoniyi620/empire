'use client'
import Link from 'next/link'
import { ArrowRight, Play } from 'lucide-react'
import type { ContentSection } from '@/lib/types'

interface HeroProps {
  content: ContentSection
}

export default function Hero({ content }: HeroProps) {
  return (
    <section
      className="relative min-h-screen flex items-center justify-center overflow-hidden"
      style={{
        backgroundImage: content.bg_image
          ? `url(${content.bg_image})`
          : 'linear-gradient(135deg, #0A1628 0%, #132240 50%, #0A1628 100%)',
        backgroundSize: 'cover',
        backgroundPosition: 'center',
      }}
    >
      {/* Overlay */}
      <div className="absolute inset-0 bg-empire-navy/80" />

      {/* Gold line accent */}
      <div className="absolute top-0 left-0 right-0 h-1 bg-gold-gradient" />

      <div className="relative z-10 container mx-auto px-4 text-center">
        {/* Badge */}
        <div className="inline-flex items-center gap-2 bg-empire-gold/20 border border-empire-gold/40 text-empire-gold text-sm font-medium px-4 py-2 rounded-full mb-8">
          <span className="w-2 h-2 rounded-full bg-empire-gold animate-pulse" />
          Premier Real Estate Firm
        </div>

        <h1 className="text-4xl md:text-6xl lg:text-7xl font-heading font-bold text-white mb-6 leading-tight">
          {content.headline || 'Empire Investments Int\'l'}
        </h1>

        <p className="text-xl md:text-2xl text-gray-300 mb-4 font-light max-w-3xl mx-auto">
          {content.subheadline || 'Building Wealth. Creating Legacies. Transforming Communities.'}
        </p>

        <div className="w-24 h-0.5 bg-empire-gold mx-auto mb-8" />

        <div className="flex flex-col sm:flex-row items-center justify-center gap-4 mt-10">
          <Link href="/services" className="btn-gold text-base px-8 py-4 group">
            {content.cta_text || 'Explore Our Services'}
            <ArrowRight size={18} className="group-hover:translate-x-1 transition-transform" />
          </Link>
          <Link href="/portfolio" className="btn-outline-gold text-base px-8 py-4">
            View Portfolio
          </Link>
        </div>

        {/* Stats */}
        <div className="mt-20 grid grid-cols-2 md:grid-cols-4 gap-8 max-w-3xl mx-auto">
          {[
            { value: '15+', label: 'Years Experience' },
            { value: '200+', label: 'Projects Done' },
            { value: '500+', label: 'Happy Clients' },
            { value: '$50M+', label: 'Portfolio Value' },
          ].map((stat) => (
            <div key={stat.label} className="text-center">
              <div className="text-3xl font-heading font-bold text-empire-gold">{stat.value}</div>
              <div className="text-gray-400 text-sm mt-1">{stat.label}</div>
            </div>
          ))}
        </div>
      </div>

      {/* Scroll indicator */}
      <div className="absolute bottom-8 left-1/2 -translate-x-1/2 flex flex-col items-center gap-2 text-gray-400">
        <span className="text-xs tracking-widest uppercase">Scroll</span>
        <div className="w-px h-8 bg-empire-gold animate-pulse" />
      </div>
    </section>
  )
}
