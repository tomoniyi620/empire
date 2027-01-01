'use client'
import { useEffect } from 'react'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Check, MapPin, Sun } from 'lucide-react'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import PackagesGlance from '@/components/public/PackagesGlance'
import { getContentSection, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'
import { useFinancing } from '@/lib/financing'
import { AREAS, type Area } from '@/lib/areas'

/**
 * Solar installation in one area of Abuja (area given) or the hub listing every area (no area). Only what is true of
 * Empire everywhere: the office in Kado Estate, the packages and their live prices, the site assessment, written
 * quotation, installation, yearly maintenance and the extended warranty; payment plans only while financing is on.
 */
export default function AreaSolarPage({ area }: { area?: Area }) {
  const financing = useFinancing()
  const place = area ? `${area.name}, Abuja` : 'Abuja'
  const path = area ? `/solar-installation/${area.slug}` : '/solar-installation'
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })

  useEffect(() => {
    const sessionId = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sessionId)
    recordVisit(path, document.referrer, sessionId)
  }, [path])

  const offer = [
    'A site assessment at your home or business before anything is sold',
    'A written quotation for the system that fits what you want to power',
    'Solar panels, inverter and lithium battery backup, installed by our team',
    'Yearly maintenance and tech support after installation',
    'An extended warranty (SolarCare) if you want longer cover',
    ...(financing ? ['Payment plans: a deposit, then monthly instalments (subject to approval)'] : []),
  ]

  const faqs: { q: string; a: string }[] = [
    {
      q: `Do you install solar in ${place}?`,
      a: `Yes. Empire International Limited is based in Kado Estate, Abuja, and installs solar and battery systems in homes and businesses in ${area ? area.name : 'every part of Abuja'}${area ? ' and across Abuja' : ''}.`,
    },
    {
      q: `How much does solar cost in ${place}?`,
      a: 'It depends on the package and on what you want to power. The packages above show our current prices for 1 to 5 bedroom homes. After the site assessment we give you a written quotation for your home or business.',
    },
    {
      q: 'What size of solar system do I need?',
      a: 'That depends on the appliances you want to run and for how long. Our packages are sized for 1 to 5 bedroom homes, and we also design custom systems for larger homes and businesses. We confirm the size at the site assessment.',
    },
    ...(financing ? [{
      q: 'Can I pay in instalments?',
      a: 'Yes, subject to approval: you pay a deposit, then the balance in monthly instalments. A financed package needs two guarantors.',
    }] : []),
    {
      q: 'Who looks after the system after installation?',
      a: 'We do. Yearly maintenance and tech support keep the system working well, and you can add the SolarCare extended warranty for longer cover.',
    },
  ]

  const faqJsonLd = {
    '@context': 'https://schema.org',
    '@type': 'FAQPage',
    mainEntity: faqs.map((f) => ({ '@type': 'Question', name: f.q, acceptedAnswer: { '@type': 'Answer', text: f.a } })),
  }

  const others = AREAS.filter((a) => a.slug !== area?.slug)

  return (
    <>
      <Navbar />
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(faqJsonLd) }} />
      <main>
        <section className="relative overflow-hidden bg-empire-navy pb-16 pt-32 text-white md:pb-20 md:pt-40">
          <div className="absolute -right-32 -top-32 h-96 w-96 rounded-full bg-empire-gold/10 blur-3xl" />
          <div className="container relative mx-auto max-w-4xl px-4">
            <p className="mb-5 inline-flex items-center gap-2 text-sm font-semibold uppercase tracking-[0.2em] text-empire-gold">
              <MapPin size={17} aria-hidden="true" /> {area ? `${area.name}, Abuja` : 'Abuja, FCT'}
            </p>
            <h1 className="font-heading text-4xl font-bold leading-tight sm:text-5xl">
              Solar installation in <span className="text-empire-gold">{area ? area.name : 'Abuja'}</span>
            </h1>
            <p className="mt-6 max-w-2xl text-lg leading-relaxed text-white/75">
              Solar panels with inverter and lithium battery backup for homes and businesses in {place}, from Empire International
              Limited in Kado Estate, Abuja. Packages for 1 to 5 bedroom homes, custom systems for businesses, and yearly maintenance
              after installation.
            </p>
            {area?.note && <p className="mt-4 max-w-2xl text-white/75">{area.note}</p>}
            <div className="mt-9 flex flex-col gap-4 sm:flex-row">
              <Link href="/contact" className="btn-gold">Book a site assessment <ArrowRight size={18} aria-hidden="true" /></Link>
              <Link href="/solar-energy" className="inline-flex items-center justify-center gap-2 border border-white/30 px-6 py-3 font-semibold text-white transition-colors hover:border-empire-gold hover:text-empire-gold">
                <Sun size={17} aria-hidden="true" /> About our solar systems
              </Link>
            </div>
          </div>
        </section>

        <section className="bg-white py-16 md:py-20">
          <div className="container mx-auto max-w-4xl px-4">
            <h2 className="section-title !text-left">What you get in {place}</h2>
            <div className="gold-divider !mx-0" />
            <ul className="mt-6 grid gap-3 sm:grid-cols-2">
              {offer.map((o) => (
                <li key={o} className="flex gap-3 text-gray-700"><Check size={18} className="mt-0.5 shrink-0 text-empire-gold" aria-hidden="true" /> {o}</li>
              ))}
            </ul>
          </div>
        </section>

        <PackagesGlance />

        <section className="bg-empire-cream py-16 md:py-20">
          <div className="container mx-auto max-w-4xl px-4">
            <h2 className="section-title !text-left">Questions about solar in {place}</h2>
            <div className="gold-divider !mx-0" />
            <div className="mt-6 space-y-5">
              {faqs.map((f) => (
                <div key={f.q}>
                  <h3 className="font-heading text-lg font-bold text-empire-navy">{f.q}</h3>
                  <p className="mt-1 leading-relaxed text-gray-700">{f.a}</p>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section className="bg-white py-14">
          <div className="container mx-auto max-w-4xl px-4">
            <h2 className="font-heading text-2xl font-bold text-empire-navy">{area ? 'We also install solar in' : 'Areas of Abuja we install in'}</h2>
            <div className="mt-5 flex flex-wrap gap-2">
              {area && (
                <Link href="/solar-installation" className="rounded-full border border-empire-navy/20 px-4 py-1.5 text-sm text-empire-navy hover:border-empire-gold">All of Abuja</Link>
              )}
              {others.map((a) => (
                <Link key={a.slug} href={`/solar-installation/${a.slug}`} className="rounded-full border border-empire-navy/20 px-4 py-1.5 text-sm text-empire-navy hover:border-empire-gold">
                  Solar in {a.name}
                </Link>
              ))}
            </div>
          </div>
        </section>

        <section className="bg-white px-3 pb-12 md:px-5">
          <div className="relative overflow-hidden rounded-[28px] border-2 border-empire-gold/60 bg-energy-gradient md:rounded-[40px]">
            <div className="container relative mx-auto flex flex-col items-start justify-between gap-8 px-6 py-12 md:flex-row md:items-center md:px-10">
              <div className="max-w-2xl">
                <h2 className="font-heading text-3xl font-extrabold text-white">Ready for solar in <span className="text-empire-gold">{area ? area.name : 'Abuja'}?</span></h2>
                <p className="mt-3 text-lg leading-relaxed text-white/75">Tell us about your home or business and we will arrange a site assessment.</p>
              </div>
              <Link href="/contact" className="btn-gold shrink-0 px-8 py-4">Get in touch <ArrowRight size={18} aria-hidden="true" /></Link>
            </div>
          </div>
        </section>
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
