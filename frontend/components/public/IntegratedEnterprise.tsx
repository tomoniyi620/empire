'use client'
import Link from 'next/link'
import { ArrowRight, Car, Home, Zap } from 'lucide-react'
import { Reveal } from '@/components/public/CompanyStory'

const LINES = [
  { text: 'We power homes and businesses.', Icon: Zap, href: '#energy' },
  { text: 'We connect people to opportunities.', Icon: Car, href: '#mobility' },
  { text: 'We create the places where life and commerce happen.', Icon: Home, href: '#shelter' },
]

/** Company page: Empire as one enterprise across energy, mobility and shelter. */
export default function IntegratedEnterprise() {
  return (
    <section className="py-24 bg-empire-cream">
      <div className="container mx-auto px-4">
        <Reveal className="mx-auto max-w-3xl text-center">
          <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">One Empire</p>
          <h2 className="section-title mb-4">The Foundations of Modern Living</h2>
          <div className="gold-divider" />
          <p className="mt-6 text-lg md:text-xl leading-relaxed text-gray-700">
            Empire is more than an energy company, an automobile company, or a construction and real estate company.
            Empire is an <span className="font-semibold text-empire-navy">integrated enterprise</span> focused on the essential foundations of modern living.
          </p>
        </Reveal>

        <div className="mx-auto mt-12 grid max-w-5xl grid-cols-1 gap-5 md:grid-cols-3">
          {LINES.map((l, i) => (
            <Reveal key={l.text} delay={i * 0.12}>
              <a href={l.href} className="group flex h-full flex-col items-start gap-4 rounded-3xl bg-white p-7 shadow-sm transition hover:-translate-y-1 hover:bg-empire-navy hover:shadow-xl">
                <span className="flex h-12 w-12 items-center justify-center rounded-2xl bg-gold-gradient text-empire-navy shadow">
                  <l.Icon size={22} />
                </span>
                <p className="font-heading text-xl font-bold leading-snug text-empire-navy transition group-hover:text-white">{l.text}</p>
              </a>
            </Reveal>
          ))}
        </div>

        <Reveal className="mx-auto mt-12 max-w-3xl text-center">
          <p className="text-lg leading-relaxed text-gray-700">
            Our ambition is not simply to sell products or deliver projects. It is to participate in building
            <span className="font-semibold text-empire-navy"> stronger economies, thriving communities, and a better quality of life.</span>
          </p>
          <Link href="/empire-international/" className="btn-gold mt-8">
            Read our expanded vision <ArrowRight size={18} />
          </Link>
        </Reveal>
      </div>
    </section>
  )
}
