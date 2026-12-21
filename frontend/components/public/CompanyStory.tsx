'use client'
import Link from 'next/link'
import { motion, MotionConfig } from 'framer-motion'
import type { ReactNode } from 'react'
import {
  ArrowRight, Award, Building2, Car, CheckCircle2, Handshake, Landmark, Leaf, Lightbulb, ShieldCheck, Sun, Zap,
} from 'lucide-react'
import { useSiteImages } from '@/lib/siteImages'
import { TAGLINE } from '@/components/Tagline'

/* The Company page story: Empire's three strategic pillars (energy, mobility, shelter), its philosophy and values. */

const ease = [0.22, 1, 0.36, 1] as const

/** Fades and lifts its content in as it scrolls into view (off for people who prefer reduced motion). */
export function Reveal({ children, delay = 0, className = '' }: { children: ReactNode; delay?: number; className?: string }) {
  return (
    <MotionConfig reducedMotion="user">
      <motion.div className={className} initial={{ opacity: 0, y: 28 }} whileInView={{ opacity: 1, y: 0 }}
        viewport={{ once: true, margin: '-60px' }} transition={{ duration: 0.7, delay, ease }}>
        {children}
      </motion.div>
    </MotionConfig>
  )
}

export const PILLARS = [
  {
    id: 'energy', n: '01', name: 'Energy', line: 'Powering Progress.', Icon: Sun, img: '/images/pillar-energy.webp', pos: 'object-center',
    alt: 'Solar panels and battery storage at sunset',
    commitment: 'Our commitment is to make reliable, affordable, and sustainable energy accessible to homes, businesses, and industries.',
    focus: ['Solar energy solutions', 'Battery storage and backup systems', 'Renewable energy infrastructure',
      'Commercial and residential power solutions', 'Energy efficiency and innovation'],
    promise: 'Empowering people to take control of their energy and their future.',
    href: '/solar-energy', cta: 'Explore Solar Energy',
  },
  {
    id: 'mobility', n: '02', name: 'Mobility', line: 'Moving Possibilities.', Icon: Car, img: '/images/pillar-mobility.webp', pos: 'object-right',
    alt: 'A city car on a waterfront highway',
    commitment: 'Our commitment is to make transportation more accessible, efficient, and dependable while creating opportunities through vehicle ownership and mobility services.',
    focus: ['Automobile sales and distribution', 'Vehicle leasing and financing solutions', 'Fleet management',
      'Commercial transportation', 'Future mobility and transportation innovation'],
    promise: 'Connecting people, businesses, and opportunities through mobility.',
    href: '/automobile', cta: 'Explore Automobile',
  },
  {
    id: 'shelter', n: '03', name: 'Shelter', line: 'Building Better Lives.', Icon: Building2, img: '/images/pillar-shelter.webp', pos: 'object-center',
    alt: 'A street of new homes with rooftop solar',
    commitment: 'Our commitment is to create quality living and working environments through responsible construction, property development, and innovative real estate solutions.',
    focus: ['Residential and commercial development', 'Housing and property investments', 'Construction and renovation',
      'Property management', 'Sustainable and energy-efficient buildings'],
    promise: '',
    href: '/construction', cta: 'Explore Construction',
  },
] as const

/* ---------- hero ---------- */

export function CompanyHero() {
  return (
    <section className="relative overflow-hidden bg-empire-navy-dark">
      {/* the three pillars, side by side, behind the title */}
      <div className="absolute inset-0 grid grid-cols-3">
        {PILLARS.map((p, i) => (
          <motion.div key={p.id} className="relative overflow-hidden"
            initial={{ opacity: 0, scale: 1.08 }} animate={{ opacity: 1, scale: 1 }} transition={{ duration: 1.4, delay: i * 0.15, ease }}>
            <img src={p.img} alt="" className={`h-full w-full object-cover ${p.pos}`} />
          </motion.div>
        ))}
      </div>
      <div className="absolute inset-0 bg-gradient-to-b from-empire-navy-dark/80 via-empire-navy-dark/70 to-empire-navy-dark/95" />
      <div className="absolute inset-0 bg-[radial-gradient(ellipse_at_center,transparent_0%,rgba(6,24,58,0.55)_75%)]" />

      <div className="relative container mx-auto px-4 py-24 md:py-32 text-center">
        <motion.p className="text-empire-gold font-semibold tracking-[0.3em] uppercase text-xs md:text-sm"
          initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.6, ease }}>
          Empire International
        </motion.p>
        <motion.h1 className="mt-4 font-heading font-extrabold tracking-tight text-white text-4xl sm:text-5xl md:text-7xl leading-[1.05]"
          initial={{ opacity: 0, y: 24 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.8, delay: 0.15, ease }}>
          Three pillars.<br />One Empire.<br /><span className="text-empire-gold">A better future.</span>
        </motion.h1>
        <motion.p className="mx-auto mt-6 max-w-2xl text-base md:text-lg text-gray-200"
          initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.8, delay: 0.35, ease }}>
          {TAGLINE}
        </motion.p>
        <motion.div className="mt-10 flex flex-wrap justify-center gap-3"
          initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.8, delay: 0.5, ease }}>
          {PILLARS.map((p) => (
            <a key={p.id} href={`#${p.id}`}
              className="group inline-flex items-center gap-2 rounded-full border border-white/25 bg-white/10 px-5 py-2.5 text-sm font-semibold text-white backdrop-blur transition hover:border-empire-gold hover:bg-empire-gold hover:text-empire-navy">
              <p.Icon size={16} className="text-empire-gold transition group-hover:text-empire-navy" /> {p.name}
            </a>
          ))}
        </motion.div>
      </div>
    </section>
  )
}

/* ---------- the three pillars ---------- */

export function Pillars() {
  return (
    <section className="py-24 bg-white">
      <div className="container mx-auto px-4">
        <Reveal className="mx-auto max-w-2xl text-center">
          <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">What we do</p>
          <h2 className="section-title">Our Three Strategic Pillars</h2>
          <div className="gold-divider" />
        </Reveal>

        <div className="mt-16 space-y-24">
          {PILLARS.map((p, i) => {
            const flip = i % 2 === 1
            return (
              <div key={p.id} id={p.id} className="scroll-mt-32 grid grid-cols-1 items-center gap-10 lg:grid-cols-2 lg:gap-16">
                <Reveal className={flip ? 'lg:order-2' : ''}>
                  <div className="group relative">
                    <div className={`absolute -inset-3 rounded-[2rem] bg-gold-gradient opacity-20 blur-2xl transition group-hover:opacity-35`} />
                    <div className="relative aspect-[3/2] overflow-hidden rounded-3xl shadow-2xl">
                      <img src={p.img} alt={p.alt} loading="lazy" className={`h-full w-full object-cover ${p.pos} transition duration-700 group-hover:scale-105`} />
                      <div className="absolute inset-0 bg-gradient-to-t from-empire-navy-dark/70 via-transparent to-transparent" />
                      <span className="absolute bottom-5 left-5 inline-flex items-center gap-2 rounded-full bg-empire-gold px-4 py-1.5 text-sm font-bold text-empire-navy shadow-lg">
                        <p.Icon size={16} /> {p.line}
                      </span>
                    </div>
                  </div>
                </Reveal>

                <Reveal delay={0.1} className={flip ? 'lg:order-1' : ''}>
                  <p className="text-empire-gold-dark font-bold tracking-[0.25em] uppercase text-sm">{p.n} · {p.name}</p>
                  <h3 className="mt-2 font-heading text-3xl md:text-4xl font-extrabold tracking-tight text-empire-navy">{p.line}</h3>
                  <p className="mt-4 text-lg leading-relaxed text-gray-700">{p.commitment}</p>

                  <p className="mt-6 text-sm font-bold uppercase tracking-wider text-empire-navy">Our focus</p>
                  <ul className="mt-3 grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                    {p.focus.map((f) => (
                      <li key={f} className="flex items-start gap-2.5 text-gray-700">
                        <CheckCircle2 size={18} className="mt-0.5 flex-shrink-0 text-empire-gold" /> {f}
                      </li>
                    ))}
                  </ul>

                  {p.promise && (
                    <blockquote className="mt-6 rounded-r-xl border-l-4 border-empire-gold bg-empire-cream px-5 py-4">
                      <p className="text-xs font-bold uppercase tracking-wider text-empire-gold-dark">Our promise</p>
                      <p className="mt-1 font-heading text-lg font-semibold text-empire-navy">{p.promise}</p>
                    </blockquote>
                  )}

                  <Link href={p.href} className="mt-6 inline-flex items-center gap-2 font-semibold text-empire-navy hover:text-empire-gold-dark">
                    {p.cta} <ArrowRight size={18} />
                  </Link>
                </Reveal>
              </div>
            )
          })}
        </div>
      </div>
    </section>
  )
}

/* ---------- philosophy ---------- */

const ESSENTIALS = [
  { name: 'Energy', line: 'The power to live.', Icon: Zap },
  { name: 'Mobility', line: 'The freedom to move.', Icon: Car },
  { name: 'Shelter', line: 'The foundation to thrive.', Icon: Building2 },
]

export function Philosophy() {
  return (
    <section className="relative overflow-hidden bg-energy-gradient py-24 text-white">
      <div className="absolute -left-32 -top-32 h-96 w-96 rounded-full bg-empire-gold/10 blur-3xl" />
      <div className="absolute -bottom-32 -right-32 h-96 w-96 rounded-full bg-sky-400/10 blur-3xl" />
      <div className="relative container mx-auto px-4">
        <Reveal className="mx-auto max-w-3xl text-center">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Our corporate philosophy</p>
          <h2 className="font-heading text-3xl md:text-5xl font-extrabold tracking-tight">
            Three things form the foundation of a thriving society.
          </h2>
        </Reveal>

        <div className="mt-14 grid grid-cols-1 gap-6 md:grid-cols-3">
          {ESSENTIALS.map((e, i) => (
            <Reveal key={e.name} delay={i * 0.12}>
              <div className="h-full rounded-3xl border border-white/10 bg-white/5 p-8 text-center backdrop-blur transition hover:-translate-y-1 hover:border-empire-gold/60 hover:bg-white/10">
                <span className="mx-auto flex h-16 w-16 items-center justify-center rounded-2xl bg-gold-gradient text-empire-navy shadow-lg">
                  <e.Icon size={30} />
                </span>
                <p className="mt-6 font-heading text-sm font-bold uppercase tracking-[0.3em] text-empire-gold">{e.name}</p>
                <p className="mt-2 font-heading text-2xl md:text-3xl font-extrabold">{e.line}</p>
              </div>
            </Reveal>
          ))}
        </div>

        <Reveal className="mx-auto mt-14 max-w-3xl text-center">
          <p className="text-lg leading-relaxed text-gray-200">
            These are not simply three business divisions. They are three interconnected necessities that define how people live and how economies grow.
          </p>
          <p className="mt-4 font-heading text-xl md:text-2xl font-bold text-empire-gold">Empire brings these essentials together under one vision.</p>
        </Reveal>
      </div>
    </section>
  )
}

/* ---------- core values ---------- */

const VALUES = [
  { name: 'Integrity', means: 'We build relationships on trust and transparency.', Icon: ShieldCheck },
  { name: 'Innovation', means: 'We embrace ideas that move society forward.', Icon: Lightbulb },
  { name: 'Excellence', means: 'We deliver quality in everything we do.', Icon: Award },
  { name: 'Sustainability', means: 'We create solutions with future generations in mind.', Icon: Leaf },
  { name: 'Empowerment', means: 'We create opportunities for people and businesses.', Icon: Handshake },
  { name: 'Legacy', means: 'We build for lasting impact, not just immediate returns.', Icon: Landmark },
]

export function CoreValues() {
  return (
    <section className="py-24 bg-white">
      <div className="container mx-auto px-4">
        <Reveal className="mx-auto max-w-2xl text-center">
          <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">What guides us</p>
          <h2 className="section-title">Our Core Values</h2>
          <div className="gold-divider" />
        </Reveal>
        <div className="mt-14 grid grid-cols-1 gap-6 sm:grid-cols-2 lg:grid-cols-3">
          {VALUES.map((v, i) => (
            <Reveal key={v.name} delay={(i % 3) * 0.1}>
              <div className="group relative h-full overflow-hidden rounded-3xl border border-gray-100 bg-white p-8 shadow-sm transition hover:-translate-y-1 hover:shadow-xl">
                <div className="absolute inset-x-0 top-0 h-1 origin-left scale-x-0 bg-gold-gradient transition duration-500 group-hover:scale-x-100" />
                <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-empire-cream text-empire-navy transition group-hover:bg-empire-navy group-hover:text-empire-gold">
                  <v.Icon size={26} />
                </span>
                <h3 className="mt-5 font-heading text-xl font-bold text-empire-navy">{v.name}</h3>
                <p className="mt-2 text-gray-600 leading-relaxed">{v.means}</p>
              </div>
            </Reveal>
          ))}
        </div>
      </div>
    </section>
  )
}

/* ---------- closing brand statement ---------- */

export function BrandClose() {
  const img = useSiteImages()
  return (
    <section className="relative overflow-hidden bg-empire-navy-dark py-24 text-center text-white">
      <div className="absolute inset-0 opacity-[0.07] bg-[radial-gradient(circle_at_1px_1px,#fff_1px,transparent_0)] [background-size:22px_22px]" />
      <div className="relative container mx-auto px-4">
        <Reveal>
          <img src={img('emblem')} alt="" className="mx-auto h-20 w-20 object-contain drop-shadow-xl" />
          <p className="mt-4 font-heading text-2xl font-extrabold tracking-[0.35em]">EMPIRE</p>
          <p className="text-xs font-semibold tracking-[0.5em] text-empire-gold">INTERNATIONAL</p>
        </Reveal>
        <Reveal delay={0.1}>
          <div className="mt-10 space-y-1 font-heading text-3xl sm:text-4xl md:text-6xl font-extrabold tracking-tight">
            <p>Powering Progress.</p>
            <p>Moving Possibilities.</p>
            <p className="text-empire-gold">Building Legacies.</p>
          </div>
        </Reveal>
        <Reveal delay={0.2}>
          <p className="mt-10 text-sm font-bold tracking-[0.4em] text-gray-300">ENERGY · MOBILITY · SHELTER</p>
          <p className="mt-3 text-lg text-gray-300">Three pillars. One Empire. A better future.</p>
          <div className="mt-10 flex flex-wrap justify-center gap-3">
            <Link href="/contact#contact" className="btn-gold">Work with us <ArrowRight size={18} /></Link>
            <Link href="/portfolio" className="inline-flex items-center justify-center gap-2 rounded-full border-2 border-white/30 px-6 py-3 font-semibold text-white transition hover:border-empire-gold hover:text-empire-gold">
              See our projects
            </Link>
          </div>
        </Reveal>
      </div>
    </section>
  )
}
