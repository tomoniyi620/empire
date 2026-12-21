'use client'
import { useEffect } from 'react'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { ArrowRight, Check, type LucideIcon } from 'lucide-react'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import PortfolioPreview from '@/components/public/PortfolioPreview'
import { getAutomobileContact, getContentSection, getPublicPortfolio, recordVisit } from '@/lib/api'
import type { PortfolioItem } from '@/lib/types'
import { generateSessionId } from '@/lib/utils'
import { useSiteImages, type ImageSlotId } from '@/lib/siteImages'

/**
 * Page for one of the company's business divisions (Construction, Automobile).
 * Every text below is a default: an admin can change it in Admin → Content under the
 * division's section, using the same key names (eyebrow, title, intro, service1_title ...).
 */
export interface DivisionDefaults {
  eyebrow: string
  title: string
  title_highlight: string
  intro: string
  points: string          // comma-separated short points under the intro
  services_title: string
  services_intro: string
  service1_title: string
  service1_text: string
  service2_title: string
  service2_text: string
  service3_title: string
  service3_text: string
  cta_title: string
  cta_text: string
}

interface Props {
  section: 'construction' | 'automobile'
  /** Projects whose Category (Admin → Portfolio) equals this, ignoring case, show on the page. */
  projectCategory: string
  path: string
  imageSlot: ImageSlotId
  icon: LucideIcon
  serviceIcons: [LucideIcon, LucideIcon, LucideIcon]
  defaults: DivisionDefaults
  /** Show the Automobile business's email (Automobile settings) instead of the main contact email. */
  automobileEmail?: boolean
}

export default function DivisionPage({ section, projectCategory, path, imageSlot, icon: Icon, serviceIcons, defaults, automobileEmail }: Readonly<Props>) {
  const img = useSiteImages()
  const { data: content = {} } = useQuery({ queryKey: ['content', section], queryFn: () => getContentSection(section) })
  const { data: portfolio = [] } = useQuery<PortfolioItem[]>({ queryKey: ['portfolio', 'public'], queryFn: getPublicPortfolio })
  const projects = portfolio.filter((p) => (p.category ?? '').trim().toLowerCase() === projectCategory.toLowerCase())
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })
  const { data: mainContact = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })
  const { data: autoContact } = useQuery({ queryKey: ['automobile-contact'], queryFn: getAutomobileContact, enabled: !!automobileEmail, retry: false })
  const contactContent = automobileEmail && autoContact?.email ? { ...mainContact, email: autoContact.email } : mainContact

  useEffect(() => {
    const sessionId = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sessionId)
    recordVisit(path, document.referrer, sessionId)
  }, [path])

  const t = (key: keyof DivisionDefaults) => {
    const v = (content as Record<string, string>)[key]
    return v && v.trim() ? v : defaults[key]
  }
  const points = t('points').split(',').map((p) => p.trim()).filter(Boolean)
  const services = [1, 2, 3].map((n, i) => ({
    icon: serviceIcons[i],
    title: t(`service${n}_title` as keyof DivisionDefaults),
    text: t(`service${n}_text` as keyof DivisionDefaults),
  }))
  const picture = img(imageSlot)

  return (
    <>
      <Navbar />
      <main>
        <section className="relative overflow-hidden bg-empire-navy pb-20 pt-32 text-white md:pb-28 md:pt-40">
          <div className="absolute -right-32 -top-32 h-96 w-96 rounded-full bg-sky-400/10 blur-3xl" />
          <div className="container relative mx-auto grid items-center gap-14 px-4 lg:grid-cols-2 lg:gap-16">
            <div className="max-w-2xl">
              <p className="mb-5 inline-flex items-center gap-2 text-sm font-semibold uppercase tracking-[0.2em] text-empire-gold">
                <Icon size={17} aria-hidden="true" />
                {t('eyebrow')}
              </p>
              <h1 className="font-heading text-4xl font-bold leading-tight sm:text-5xl lg:text-6xl">
                {t('title')} <span className="text-empire-gold">{t('title_highlight')}</span>
              </h1>
              <p className="mt-6 max-w-xl text-lg leading-relaxed text-white/75">{t('intro')}</p>
              <div className="mt-9 flex flex-col gap-4 sm:flex-row">
                <Link href="/contact" className="btn-gold">
                  Talk to our team <ArrowRight size={18} aria-hidden="true" />
                </Link>
              </div>
              {points.length > 0 && (
                <div className="mt-12 flex flex-wrap gap-x-8 gap-y-3 border-t border-white/15 pt-6 text-sm text-white/65">
                  {points.map((p) => (
                    <span key={p} className="inline-flex items-center gap-2">
                      <Check size={16} className="text-empire-gold" /> {p}
                    </span>
                  ))}
                </div>
              )}
            </div>
            {picture ? (
              <img src={picture} alt={t('eyebrow')} className="w-full rounded-3xl shadow-2xl object-cover aspect-[16/11]" />
            ) : (
              <div className="hidden lg:flex aspect-[16/11] w-full items-center justify-center rounded-3xl bg-gradient-to-br from-empire-navy-light to-empire-navy-dark ring-1 ring-white/10">
                <Icon size={140} strokeWidth={1.2} className="text-empire-gold/80" aria-hidden="true" />
              </div>
            )}
          </div>
        </section>

        <section className="bg-white py-20 md:py-28">
          <div className="container mx-auto px-4">
            <div className="mx-auto mb-14 max-w-3xl text-center">
              <h2 className="section-title">{t('services_title')}</h2>
              <div className="gold-divider" />
              <p className="section-subtitle">{t('services_intro')}</p>
            </div>
            <div className="grid gap-6 md:grid-cols-3">
              {services.map(({ icon: SIcon, title, text }) => (
                <article key={title} className="card border border-gray-100 p-8">
                  <div className="mb-6 flex h-14 w-14 items-center justify-center rounded-xl bg-empire-navy/10 text-empire-navy">
                    <SIcon size={26} aria-hidden="true" />
                  </div>
                  <h3 className="mb-3 font-heading text-xl font-bold text-empire-navy">{title}</h3>
                  <p className="leading-relaxed text-gray-600">{text}</p>
                </article>
              ))}
            </div>
          </div>
        </section>

        <PortfolioPreview
          items={projects}
          eyebrow="Our Work"
          title={`${projectCategory} projects`}
          subtitle={`A look at ${projectCategory.toLowerCase()} work we have delivered.`}
          viewAllHref={`/portfolio/?category=${encodeURIComponent(projectCategory)}`}
          emptyText="Projects will appear here soon."
        />

        <section className="bg-white py-16 text-empire-navy md:py-20 border-t border-gray-100">
          <div className="container mx-auto flex flex-col items-start justify-between gap-8 px-4 md:flex-row md:items-center">
            <div className="max-w-2xl">
              <h2 className="font-heading text-3xl font-bold sm:text-4xl">{t('cta_title')}</h2>
              <p className="mt-4 leading-relaxed text-gray-600">{t('cta_text')}</p>
            </div>
            <Link href="/contact" className="btn-gold shrink-0">
              Get in touch <ArrowRight size={18} aria-hidden="true" />
            </Link>
          </div>
        </section>
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
