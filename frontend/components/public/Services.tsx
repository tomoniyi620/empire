'use client'
import { type LucideProps, Building2, Wrench, TrendingUp, Home, Briefcase, MapPin } from 'lucide-react'
import type { ContentSection } from '@/lib/types'

const ICON_MAP: Record<string, React.ComponentType<LucideProps>> = {
  building: Building2,
  wrench: Wrench,
  'trending-up': TrendingUp,
  home: Home,
  briefcase: Briefcase,
  'map-pin': MapPin,
}

interface ServicesProps {
  content: ContentSection
}

export default function Services({ content }: ServicesProps) {
  const services = [1, 2, 3, 4, 5, 6].map((i) => ({
    title: content[`item${i}_title`] || '',
    desc:  content[`item${i}_desc`]  || '',
    icon:  content[`item${i}_icon`]  || 'building',
  })).filter((s) => s.title)

  return (
    <section id="services" className="py-24 bg-empire-cream">
      <div className="container mx-auto px-4">
        <div className="text-center mb-16">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">What We Do</p>
          <h2 className="section-title">{content.title || 'Our Services'}</h2>
          <div className="gold-divider" />
          <p className="section-subtitle mt-4">{content.subtitle}</p>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-8">
          {services.map((service, idx) => {
            const Icon = ICON_MAP[service.icon] || Building2
            return (
              <div key={idx} className="card p-8 group hover:border-b-4 hover:border-empire-gold transition-all duration-300">
                <div className="w-14 h-14 bg-empire-navy rounded-sm flex items-center justify-center mb-6 group-hover:bg-empire-gold transition-colors duration-300">
                  <Icon size={24} className="text-empire-gold group-hover:text-empire-navy transition-colors duration-300" />
                </div>
                <h3 className="text-xl font-heading font-semibold text-empire-navy mb-3">
                  {service.title}
                </h3>
                <p className="text-gray-600 leading-relaxed">{service.desc}</p>
              </div>
            )
          })}
        </div>
      </div>
    </section>
  )
}
