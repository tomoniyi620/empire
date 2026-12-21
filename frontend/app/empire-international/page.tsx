'use client'
import { useEffect } from 'react'
import Link from 'next/link'
import { motion } from 'framer-motion'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Globe2, Quote } from 'lucide-react'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import { BrandClose, PILLARS, Reveal } from '@/components/public/CompanyStory'
import { getContentSection, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'

const ease = [0.22, 1, 0.36, 1] as const

/** The expanded vision statement, paragraph by paragraph (Empire, 2026-12-13). */
const VISION_LEAD =
  'To become a globally respected and transformative enterprise, recognized for redefining the future of energy, mobility, and shelter while creating meaningful economic, social, and environmental impact across continents.'
const VISION = [
  'Empire International aspires to transcend geographical boundaries and become a catalyst for sustainable development, innovation, and human advancement—not only across Africa but throughout the world.',
  'We envision a future where access to reliable energy empowers individuals and industries, innovative mobility connects people and unlocks economic opportunities, and quality shelter provides the foundation for dignified living and thriving communities.',
  'Through strategic investments, technological innovation, global partnerships, and responsible business practices, we seek to develop world-class solutions that address fundamental human needs while responding to the evolving demands of a rapidly changing world.',
]
const AMBITION =
  'Our ambition extends beyond commercial success. We aspire to be an institution that creates opportunities, empowers communities, develops local talent, stimulates entrepreneurship, and contributes to building resilient economies.'
const AMBITION_2 =
  'We believe that businesses have a responsibility not only to generate wealth but also to create shared prosperity and leave a positive, lasting impact on society.'
const VISION_2 = [
  'As we expand our global presence, we aim to bridge the gap between innovation and accessibility, bringing world-class technologies, infrastructure, and services to emerging and established markets alike. We will champion solutions that are economically viable, environmentally responsible, socially inclusive, and capable of transforming lives.',
  'Ultimately, Empire International seeks to build more than a successful global enterprise. We aspire to create a lasting institution whose influence is measured not only by its commercial achievements, but by the opportunities it creates, the communities it strengthens, the lives it transforms, and the legacy it leaves for future generations.',
]
const CLOSING = 'Our vision is a world where progress is accessible to all, opportunity knows no boundaries, and development creates prosperity for generations.'

const CHAMPIONS = ['Economically viable', 'Environmentally responsible', 'Socially inclusive', 'Capable of transforming lives']

/** "About Empire International": who Empire is and its expanded, global vision. */
export default function EmpireInternationalPage() {
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })

  useEffect(() => {
    const sid = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sid)
    recordVisit('/empire-international', document.referrer, sid)
  }, [])

  return (
    <>
      <Navbar />
      <main className="pt-[108px]">
        {/* Hero */}
        <section className="relative overflow-hidden bg-empire-navy-dark">
          <motion.img src="/images/empire-skyline.webp" alt="" className="absolute inset-y-0 right-0 h-full w-full md:w-2/3 object-cover object-center opacity-60"
            initial={{ scale: 1.08 }} animate={{ scale: 1 }} transition={{ duration: 1.6, ease }} />
          <div className="absolute inset-0 bg-gradient-to-r from-empire-navy-dark via-empire-navy-dark/85 to-empire-navy-dark/30" />
          <div className="relative container mx-auto px-4 py-24 md:py-36">
            <motion.p className="text-empire-gold font-semibold tracking-[0.3em] uppercase text-xs md:text-sm"
              initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.6, ease }}>
              About Empire International
            </motion.p>
            <motion.h1 className="mt-4 max-w-4xl font-heading text-4xl sm:text-5xl md:text-6xl font-extrabold leading-[1.08] tracking-tight text-white"
              initial={{ opacity: 0, y: 24 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.8, delay: 0.15, ease }}>
              Building a Global Legacy Through <span className="text-empire-gold">Energy, Mobility and Shelter.</span>
            </motion.h1>
            <motion.p className="mt-6 max-w-2xl text-lg text-gray-200"
              initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.8, delay: 0.35, ease }}>
              An integrated enterprise focused on the essential foundations of modern living.
            </motion.p>
            <motion.div className="mt-10 flex flex-wrap gap-3"
              initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.8, delay: 0.5, ease }}>
              <a href="#vision" className="btn-gold">Our expanded vision <ArrowRight size={18} /></a>
              <a href="#pillars" className="inline-flex items-center justify-center gap-2 rounded-full border-2 border-white/30 px-6 py-3 font-semibold text-white transition hover:border-empire-gold hover:text-empire-gold">
                Three pillars, one purpose
              </a>
            </motion.div>
          </div>
        </section>

        {/* Who Empire is */}
        <section className="py-24 bg-white">
          <div className="container mx-auto px-4">
            <div className="mx-auto max-w-4xl">
              <Reveal>
                <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">Who we are</p>
                <p className="font-heading text-2xl md:text-3xl font-bold leading-snug text-empire-navy">
                  Empire is more than an energy company, an automobile company, or a construction and real estate company.
                  Empire is an integrated enterprise focused on the essential foundations of modern living.
                </p>
              </Reveal>
              <div className="mt-12 grid grid-cols-1 gap-5 md:grid-cols-3">
                {[
                  ['We power', 'homes and businesses.', PILLARS[0]],
                  ['We connect', 'people to opportunities.', PILLARS[1]],
                  ['We create', 'the places where life and commerce happen.', PILLARS[2]],
                ].map(([a, b, p], i) => {
                  const pillar = p as (typeof PILLARS)[number]
                  return (
                    <Reveal key={pillar.id} delay={i * 0.12}>
                      <div className="group relative h-64 overflow-hidden rounded-3xl shadow-lg">
                        <img src={pillar.img} alt={pillar.alt} loading="lazy" className={`absolute inset-0 h-full w-full object-cover ${pillar.pos} transition duration-700 group-hover:scale-110`} />
                        <div className="absolute inset-0 bg-gradient-to-t from-empire-navy-dark via-empire-navy-dark/50 to-transparent" />
                        <div className="absolute bottom-0 p-6">
                          <pillar.Icon size={22} className="text-empire-gold" />
                          <p className="mt-2 font-heading text-2xl font-extrabold text-white">{a as string}</p>
                          <p className="text-gray-200">{b as string}</p>
                        </div>
                      </div>
                    </Reveal>
                  )
                })}
              </div>
              <Reveal className="mt-12">
                <p className="text-lg md:text-xl leading-relaxed text-gray-700">
                  Our ambition is not simply to sell products or deliver projects. It is to participate in building
                  <span className="font-semibold text-empire-navy"> stronger economies, thriving communities, and a better quality of life.</span>
                </p>
              </Reveal>
            </div>
          </div>
        </section>

        {/* Expanded vision */}
        <section id="vision" className="scroll-mt-28 relative overflow-hidden bg-energy-gradient py-24 text-white">
          <div className="absolute -right-40 top-10 opacity-[0.06]"><Globe2 size={520} strokeWidth={0.6} /></div>
          <div className="relative container mx-auto px-4">
            <div className="mx-auto max-w-4xl">
              <Reveal>
                <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Our expanded vision statement</p>
                <h2 className="font-heading text-3xl md:text-5xl font-extrabold tracking-tight">
                  Building a Global Legacy Through Energy, Mobility and Shelter.
                </h2>
                <div className="mt-5 h-1 w-16 rounded-full bg-gold-gradient" />
              </Reveal>
              <Reveal className="mt-10">
                <p className="font-heading text-xl md:text-2xl font-semibold leading-relaxed text-empire-gold-light">{VISION_LEAD}</p>
              </Reveal>
              <div className="mt-8 space-y-6">
                {VISION.map((t, i) => (
                  <Reveal key={i}><p className="text-lg leading-relaxed text-gray-200">{t}</p></Reveal>
                ))}
              </div>
            </div>
          </div>
        </section>

        {/* Beyond commercial success */}
        <section className="py-24 bg-empire-cream">
          <div className="container mx-auto px-4">
            <div className="mx-auto grid max-w-6xl grid-cols-1 items-center gap-12 lg:grid-cols-5">
              <Reveal className="lg:col-span-3">
                <div className="relative rounded-3xl bg-white p-8 md:p-12 shadow-xl">
                  <Quote size={56} className="absolute -top-6 left-8 rounded-2xl bg-gold-gradient p-3 text-empire-navy shadow-lg" />
                  <p className="mt-4 font-heading text-2xl md:text-3xl font-bold leading-snug text-empire-navy">{AMBITION}</p>
                  <p className="mt-6 text-lg leading-relaxed text-gray-600">{AMBITION_2}</p>
                </div>
              </Reveal>
              <Reveal delay={0.1} className="lg:col-span-2">
                <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-4">We will champion solutions that are</p>
                <ul className="space-y-3">
                  {CHAMPIONS.map((c, i) => (
                    <li key={c} className="flex items-center gap-4 rounded-2xl bg-white px-5 py-4 shadow-sm">
                      <span className="font-heading text-2xl font-extrabold text-empire-gold">{String(i + 1).padStart(2, '0')}</span>
                      <span className="font-heading text-lg font-bold text-empire-navy">{c}</span>
                    </li>
                  ))}
                </ul>
              </Reveal>
            </div>
            <div className="mx-auto mt-16 max-w-4xl space-y-6">
              {VISION_2.map((t, i) => (
                <Reveal key={i}><p className="text-lg leading-relaxed text-gray-700">{t}</p></Reveal>
              ))}
            </div>
          </div>
        </section>

        {/* Closing vision line */}
        <section className="bg-white py-20">
          <Reveal className="container mx-auto px-4">
            <p className="mx-auto max-w-4xl text-center font-heading text-3xl md:text-5xl font-extrabold leading-tight tracking-tight text-empire-navy">
              Our vision is a world where <span className="text-empire-gold-dark">progress is accessible to all</span>, opportunity knows no
              boundaries, and development creates <span className="text-empire-gold-dark">prosperity for generations.</span>
            </p>
            <span className="sr-only">{CLOSING}</span>
          </Reveal>
        </section>

        {/* Three pillars, one purpose */}
        <section id="pillars" className="scroll-mt-28 py-24 bg-empire-cream">
          <div className="container mx-auto px-4">
            <Reveal className="mx-auto max-w-2xl text-center">
              <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">The global ambition</p>
              <h2 className="section-title">Three Pillars, One Purpose</h2>
              <div className="gold-divider" />
            </Reveal>
            <div className="mt-14 grid grid-cols-1 gap-8 md:grid-cols-3">
              {PILLARS.map((p, i) => (
                <Reveal key={p.id} delay={i * 0.12}>
                  <Link href={`/about/#${p.id}`} className="group block h-full overflow-hidden rounded-3xl bg-white shadow-lg transition hover:-translate-y-1 hover:shadow-2xl">
                    <div className="relative aspect-[4/3] overflow-hidden">
                      <img src={p.img} alt={p.alt} loading="lazy" className={`h-full w-full object-cover ${p.pos} transition duration-700 group-hover:scale-105`} />
                    </div>
                    <div className="p-6">
                      <p className="text-sm font-bold uppercase tracking-[0.25em] text-empire-gold-dark">{p.name}</p>
                      <p className="mt-1 font-heading text-2xl font-extrabold text-empire-navy">{p.line}</p>
                      <p className="mt-3 text-gray-600">{p.commitment}</p>
                      <span className="mt-4 inline-flex items-center gap-2 font-semibold text-empire-navy group-hover:text-empire-gold-dark">
                        Learn more <ArrowRight size={18} className="transition group-hover:translate-x-1" />
                      </span>
                    </div>
                  </Link>
                </Reveal>
              ))}
            </div>
          </div>
        </section>

        <BrandClose />
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
