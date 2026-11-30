'use client'
import { CheckCircle } from 'lucide-react'
import type { ContentSection } from '@/lib/types'

interface AboutProps {
  content: ContentSection
}

const HIGHLIGHTS = [
  'Award-winning real estate firm',
  'Transparent and ethical practices',
  'Experienced multi-disciplinary team',
  'End-to-end project management',
]

export default function About({ content }: AboutProps) {
  const stats = [
    { value: content.years_experience || '15+', label: 'Years of Experience' },
    { value: content.projects_completed || '200+', label: 'Projects Completed' },
    { value: content.happy_clients || '500+', label: 'Happy Clients' },
    { value: content.total_value || '$50M+', label: 'Total Portfolio Value' },
  ]

  return (
    <section id="about" className="py-24 bg-white">
      <div className="container mx-auto px-4">
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-16 items-center">
          {/* Image side */}
          <div className="relative">
            <div className="aspect-[4/3] overflow-hidden rounded-sm shadow-2xl">
              <img
                src={content.image || '/images/about.webp'}
                alt="About Empire Investments"
                className="w-full h-full object-cover"
              />
            </div>
            {/* Gold accent box */}
            <div className="absolute -bottom-6 -right-6 bg-empire-gold p-8 rounded-sm shadow-xl hidden md:block">
              <div className="text-empire-navy text-center">
                <div className="text-4xl font-heading font-bold">{content.years_experience || '15+'}</div>
                <div className="text-sm font-medium mt-1">Years of Excellence</div>
              </div>
            </div>
          </div>

          {/* Content side */}
          <div>
            <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Who We Are</p>
            <h2 className="section-title mb-4">{content.title || 'About Empire Investments'}</h2>
            <div className="w-16 h-1 bg-empire-gold mb-6" />

            <div
              className="text-gray-600 leading-relaxed mb-6 prose"
              dangerouslySetInnerHTML={{ __html: content.description || '' }}
            />

            <div className="grid grid-cols-1 gap-3 mb-8">
              {HIGHLIGHTS.map((h) => (
                <div key={h} className="flex items-center gap-3">
                  <CheckCircle size={18} className="text-empire-gold flex-shrink-0" />
                  <span className="text-gray-700">{h}</span>
                </div>
              ))}
            </div>

            {/* Mini stats */}
            <div className="grid grid-cols-2 gap-6 pt-6 border-t border-gray-100">
              {stats.map((s) => (
                <div key={s.label}>
                  <div className="text-3xl font-heading font-bold text-empire-navy">{s.value}</div>
                  <div className="text-gray-500 text-sm mt-1">{s.label}</div>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </section>
  )
}
