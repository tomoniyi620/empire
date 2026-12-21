'use client'
import { useState } from 'react'
import Link from 'next/link'
import { CheckCircle, Sun } from 'lucide-react'
import type { ContentSection } from '@/lib/types'
import { useFinancing, withoutFinance } from '@/lib/financing'

interface AboutProps {
  content: ContentSection
  /** The Company page tells the whole-group story (energy, mobility, shelter) instead of the solar one. */
  company?: boolean
}

const COMPANY_HIGHLIGHTS = [
  'Energy: solar, battery storage and backup power for homes and businesses',
  'Mobility: car sales, leasing and fleet management',
  'Shelter: construction, renovation and property development',
  'One trusted partner, built on integrity and excellence',
]

const HIGHLIGHTS = [
  'Solar and battery systems designed around your energy use',
  'Certified technicians and quality-checked workmanship',
  'Transparent pricing with flexible financing packages',
  'After-sales monitoring, maintenance and support',
]

export default function About({ content, company = false }: AboutProps) {
  const [imgFailed, setImgFailed] = useState(false)
  const financing = useFinancing()
  const stats = [
    { value: content.years_experience || '12+', label: 'Years of Experience' },
    { value: content.projects_completed || '80+', label: 'Projects Completed' },
    { value: content.happy_clients || '100+', label: 'Happy Clients' },
    { value: content.total_value || '₦350m+', label: 'Project Value Delivered' },
  ]

  return (
    <section id="about" className="py-24 bg-white">
      <div className="container mx-auto px-4">
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-16 items-center">
          {/* Image side */}
          <div className="relative">
            <div className="relative aspect-[3/2] overflow-hidden rounded-3xl shadow-2xl">
              {content.image && !imgFailed ? (
                <img
                  src={content.image}
                  alt="About Empire International"
                  className="w-full h-full object-cover"
                  onError={() => setImgFailed(true)}
                />
              ) : null}
              {/* The company picture has two buttons drawn into it: make them real links. */}
              {content.image && !imgFailed && content.image.includes('about-company') ? (
                <>
                  <Link href="/about/#energy" aria-label="Explore opportunities"
                    className="absolute rounded-sm ring-empire-gold/0 transition hover:bg-white/10 hover:ring-2 hover:ring-empire-gold"
                    style={{ left: '5.6%', top: '64.3%', width: '24.7%', height: '7.1%' }} />
                  <Link href="/empire-international/" aria-label="About Empire International"
                    className="absolute rounded-sm ring-empire-gold/0 transition hover:bg-white/10 hover:ring-2 hover:ring-empire-gold"
                    style={{ left: '32.6%', top: '64.3%', width: '26.9%', height: '7.1%' }} />
                </>
              ) : content.image && !imgFailed ? null : (
                <div className="relative w-full h-full bg-energy-gradient flex flex-col items-center justify-center text-center p-10">
                  <div className="absolute -top-16 -right-16 h-64 w-64 rounded-full bg-sky-400/25 blur-3xl" />
                  <Sun size={72} className="relative text-empire-gold mb-6" strokeWidth={1.5} />
                  <p className="relative font-heading font-extrabold text-4xl text-white">Own your power.</p>
                </div>
              )}
            </div>
            {/* Accent box */}
            <div className="absolute -bottom-6 -right-6 bg-gold-gradient p-8 rounded-2xl shadow-xl hidden md:block">
              <div className="text-empire-navy text-center">
                <div className="text-4xl font-heading font-bold">{content.years_experience || '12+'}</div>
                <div className="text-sm font-medium mt-1">Years of Experience</div>
              </div>
            </div>
          </div>

          {/* Content side */}
          <div>
            <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">Who We Are</p>
            <h2 className="section-title mb-4">{company ? 'One Enterprise. Three Essentials of Modern Living.' : content.title || 'Powering Homes and Businesses with Clean Energy'}</h2>
            <div className="w-16 h-1 rounded-full bg-gold-gradient mb-6" />

            {company ? (
              <p className="text-gray-600 leading-relaxed mb-6">
                Empire International Limited brings together energy, mobility and shelter, the essentials that shape how people live,
                work and grow. From Abuja, we power homes and businesses, help people own and run the vehicles that move them, and build
                the places where families and businesses thrive.
              </p>
            ) : (
              <div
                className="text-gray-600 leading-relaxed mb-6 prose"
                dangerouslySetInnerHTML={{ __html: withoutFinance(content.description, financing) }}
              />
            )}

            <div className="grid grid-cols-1 gap-3 mb-8">
              {(company ? COMPANY_HIGHLIGHTS : HIGHLIGHTS).map((h) => withoutFinance(h, financing)).map((h) => (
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
