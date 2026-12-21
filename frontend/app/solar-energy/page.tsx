'use client'
import { useEffect } from 'react'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { ArrowDown, ArrowRight, BatteryCharging, Check, Leaf, Sun, Zap } from 'lucide-react'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import SolarIllustration from '@/components/public/SolarIllustration'
import PortfolioPreview from '@/components/public/PortfolioPreview'
import PackagesGlance from '@/components/public/PackagesGlance'
import GeneratorVsSolar from '@/components/public/GeneratorVsSolar'
import { getContentSection, getPublicPortfolio, recordVisit } from '@/lib/api'
import type { PortfolioItem } from '@/lib/types'
import { generateSessionId } from '@/lib/utils'
import { useSiteImages } from '@/lib/siteImages'

const benefits = [
  {
    icon: Zap,
    title: 'More control over energy costs',
    description: 'Generate power on-site and reduce your reliance on an unpredictable grid.',
  },
  {
    icon: BatteryCharging,
    title: 'Power when you need it',
    description: 'Pair solar with battery storage for dependable backup through outages.',
  },
  {
    icon: Leaf,
    title: 'A lighter footprint',
    description: 'Use clean, renewable energy to support a more sustainable property.',
  },
]

const steps = [
  {
    number: '01',
    title: 'Understand your needs',
    description: 'We learn about your property, energy use, and what reliable power means for you.',
  },
  {
    number: '02',
    title: 'Plan the right system',
    description: 'Get a tailored recommendation for solar panels, storage, and installation.',
  },
  {
    number: '03',
    title: 'Switch on with confidence',
    description: 'Our team coordinates the project and helps you get the most from your system.',
  },
]

export default function SolarEnergyPage() {
  const img = useSiteImages()
  const { data: footerContent = {} } = useQuery({
    queryKey: ['content', 'footer'],
    queryFn: () => getContentSection('footer'),
  })
  const { data: contactContent = {} } = useQuery({
    queryKey: ['content', 'contact'],
    queryFn: () => getContentSection('contact'),
  })
  const { data: portfolio = [] } = useQuery<PortfolioItem[]>({ queryKey: ['portfolio', 'public'], queryFn: getPublicPortfolio })
  // Solar projects: anything not filed under the Construction or Automobile pages.
  const projects = portfolio.filter((p) => !['construction', 'automobile'].includes((p.category ?? '').trim().toLowerCase()))

  useEffect(() => {
    const sessionId = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sessionId)
    recordVisit('/solar-energy', document.referrer, sessionId)
  }, [])

  return (
    <>
      <Navbar />
      <main>
        <section className="relative overflow-hidden bg-empire-navy pb-20 pt-32 text-white md:pb-28 md:pt-40">
          <div className="absolute -right-32 -top-32 h-96 w-96 rounded-full bg-empire-gold/10 blur-3xl" />
          <div className="container relative mx-auto grid items-center gap-14 px-4 lg:grid-cols-2 lg:gap-16">
            <div className="max-w-2xl">
              <p className="mb-5 inline-flex items-center gap-2 text-sm font-semibold uppercase tracking-[0.2em] text-empire-gold">
                <Sun size={17} aria-hidden="true" />
                Empire International Solar
              </p>
              <h1 className="font-heading text-4xl font-bold leading-tight sm:text-5xl lg:text-6xl">
                A brighter way to <span className="text-empire-gold">power your property.</span>
              </h1>
              <p className="mt-6 max-w-xl text-lg leading-relaxed text-white/75">
                Make dependable energy part of your next move. Explore thoughtfully designed solar
                and battery solutions for homes and businesses.
              </p>
              <div className="mt-9 flex flex-col gap-4 sm:flex-row">
                <Link href="/contact" className="btn-gold">
                  Talk to our team <ArrowRight size={18} aria-hidden="true" />
                </Link>
                <a
                  href="#why-solar"
                  className="inline-flex items-center justify-center gap-2 border border-white/30 px-6 py-3 font-semibold text-white transition-colors hover:border-empire-gold hover:text-empire-gold"
                >
                  Discover solar <ArrowDown size={17} aria-hidden="true" />
                </a>
              </div>
              <div className="mt-12 flex flex-wrap gap-x-8 gap-y-3 border-t border-white/15 pt-6 text-sm text-white/65">
                <span className="inline-flex items-center gap-2"><Check size={16} className="text-empire-gold" /> Residential systems</span>
                <span className="inline-flex items-center gap-2"><Check size={16} className="text-empire-gold" /> Commercial projects</span>
                <span className="inline-flex items-center gap-2"><Check size={16} className="text-empire-gold" /> Battery storage</span>
              </div>
            </div>
            {img('solar_page') ? (
              <img src={img('solar_page')} alt="Solar installation" className="w-full rounded-3xl shadow-2xl object-cover aspect-[16/11]" />
            ) : (
              <SolarIllustration />
            )}
          </div>
        </section>

        <section id="why-solar" className="bg-white py-20 md:py-28">
          <div className="container mx-auto px-4">
            <div className="mx-auto mb-14 max-w-3xl text-center">
              <p className="mb-3 text-sm font-semibold uppercase tracking-[0.2em] text-empire-gold">Energy for what matters</p>
              <h2 className="section-title">Make room for a brighter future</h2>
              <div className="gold-divider" />
              <p className="section-subtitle">
                Solar is more than panels on a roof. It is a considered investment in comfort,
                resilience, and how your property uses energy.
              </p>
            </div>
            <div className="grid gap-6 md:grid-cols-3">
              {benefits.map(({ icon: Icon, title, description }) => (
                <article key={title} className="card border border-gray-100 p-8">
                  <div className="mb-6 flex h-14 w-14 items-center justify-center rounded-xl bg-empire-navy/10 text-empire-navy">
                    <Icon size={26} aria-hidden="true" />
                  </div>
                  <h3 className="mb-3 font-heading text-xl font-bold text-empire-navy">{title}</h3>
                  <p className="leading-relaxed text-gray-600">{description}</p>
                </article>
              ))}
            </div>
          </div>
        </section>

        <section className="bg-empire-cream py-20 md:py-28">
          <div className="container mx-auto grid gap-12 px-4 lg:grid-cols-[0.85fr_1.15fr] lg:items-center">
            <div>
              <p className="mb-3 text-sm font-semibold uppercase tracking-[0.2em] text-empire-gold">A clear path to solar</p>
              <h2 className="section-title">From first conversation to powered up.</h2>
              <div className="gold-divider !mx-0" />
              <p className="max-w-xl leading-relaxed text-gray-600">
                Every property is different. We keep the process personal, practical, and focused
                on the way you live or work.
              </p>
              <Link href="/contact" className="btn-navy mt-8">
                Start a conversation <ArrowRight size={18} aria-hidden="true" />
              </Link>
            </div>
            <div className="space-y-4">
              {steps.map((step) => (
                <article key={step.number} className="flex gap-5 border-b border-empire-navy/10 py-6 first:pt-0 last:border-0">
                  <span className="font-heading text-3xl font-bold text-empire-gold">{step.number}</span>
                  <div>
                    <h3 className="mb-2 font-heading text-xl font-bold text-empire-navy">{step.title}</h3>
                    <p className="leading-relaxed text-gray-600">{step.description}</p>
                  </div>
                </article>
              ))}
            </div>
          </div>
        </section>

        <PackagesGlance />

        <GeneratorVsSolar />

        <PortfolioPreview
          items={projects}
          eyebrow="Our Work"
          title="Solar projects"
          subtitle="A look at solar and battery systems we have installed."
          viewAllHref="/portfolio/"
          emptyText="Projects will appear here soon."
        />

        <section className="bg-white px-3 py-10 md:px-5 md:py-14">
          <div className="relative overflow-hidden rounded-[28px] border-2 border-empire-gold/60 bg-energy-gradient md:rounded-[40px]">
            <div className="absolute -right-24 -top-24 h-80 w-80 rounded-full bg-empire-gold/25 blur-3xl" />
            <div className="absolute -bottom-28 -left-20 h-72 w-72 rounded-full bg-sky-400/15 blur-3xl" />
            <div className="container relative mx-auto flex flex-col items-start justify-between gap-8 px-6 py-14 md:flex-row md:items-center md:px-10 md:py-16">
              <div className="max-w-2xl">
                <p className="mb-3 text-sm font-semibold uppercase tracking-[0.2em] text-empire-gold">Let’s make it happen</p>
                <h2 className="font-heading text-3xl font-extrabold text-white sm:text-4xl">Ready to explore solar for your <span className="text-empire-gold">property?</span></h2>
                <p className="mt-4 text-lg leading-relaxed text-white/75">Tell us what you have in mind. Our team will help you find the right next step.</p>
              </div>
              <Link href="/contact" className="btn-gold shrink-0 px-8 py-4">
                Get in touch <ArrowRight size={18} aria-hidden="true" />
              </Link>
            </div>
          </div>
        </section>
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
