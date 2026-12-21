'use client'
import { useState } from 'react'
import Link from 'next/link'
import {
  ArrowRight, BadgeCheck, BatteryCharging, Building2, CalendarCheck, Check, ChevronDown,
  ClipboardCheck, FileSignature, Headset, Sun, Wallet, Wrench, Zap,
} from 'lucide-react'
import { cn } from '@/lib/utils'
import { useSiteImages } from '@/lib/siteImages'
import { useFinancing, mentionsFinance } from '@/lib/financing'

/* ── Trust band ─────────────────────────────────────────────── */
const TRUST = [
  { icon: ClipboardCheck, title: 'Free site assessment', text: 'We survey your roof and energy use before we quote.' },
  { icon: BadgeCheck, title: 'Certified technicians', text: 'Every install is quality-checked against our checklist.' },
  { icon: Wallet, title: 'Flexible payment', text: 'Pay outright or spread the cost with a financed package.' },
  { icon: Headset, title: 'Support after install', text: 'Maintenance, monitoring and a team you can call.' },
]

export function TrustBand() {
  const financing = useFinancing()
  const items = TRUST.map((t) => (financing || !mentionsFinance(t.text) ? t
    : { ...t, title: 'Clear pricing', text: 'A written quote up front, with no hidden costs.' }))
  return (
    <section className="py-16 md:py-20 bg-white">
      <div className="container mx-auto px-4">
        <h2 className="text-center font-heading font-extrabold text-2xl md:text-3xl text-empire-navy mb-12">
          Going solar should feel simple
        </h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-8">
          {items.map(({ icon: Icon, title, text }) => (
            <div key={title} className="text-center px-4">
              <div className="mx-auto w-14 h-14 rounded-full bg-empire-cream flex items-center justify-center mb-4">
                <Icon size={26} className="text-empire-gold" />
              </div>
              <h3 className="font-heading font-bold text-lg text-empire-navy mb-1">{title}</h3>
              <p className="text-gray-600 text-[15px]">{text}</p>
            </div>
          ))}
        </div>
      </div>
    </section>
  )
}

/* ── Plans ──────────────────────────────────────────────────── */
const PLANS = [
  {
    name: 'Buy your system',
    tag: 'Best long-term value',
    text: 'Pay once and own your solar and battery system outright from day one.',
    points: ['Panels, inverter and batteries sized to your needs', 'Professional installation and commissioning', 'Workmanship support after install'],
    featured: false,
  },
  {
    name: 'Finance your system',
    tag: 'Most popular',
    text: 'Start saving now with a deposit, then pay the balance in fixed monthly instalments.',
    points: ['Predictable monthly payments', 'Same equipment and installation quality', 'Track payments in your customer portal'],
    featured: true,
  },
]

export function Plans() {
  const financing = useFinancing()
  // with financing off only the cash plan is shown, as the featured one
  const plans = financing ? PLANS : PLANS.filter((p) => !mentionsFinance(p.name + ' ' + p.text)).map((p) => ({ ...p, featured: true }))
  return (
    <section className="py-20 md:py-28 bg-empire-cream">
      <div className="container mx-auto px-4">
        <div className="max-w-2xl mb-12">
          <p className="text-empire-gold-dark font-semibold mb-2">Plans &amp; payment</p>
          <h2 className="section-title">A way to own your power for every budget</h2>
        </div>
        <div className={cn('grid gap-6', plans.length > 1 ? 'md:grid-cols-2' : 'max-w-xl')}>
          {plans.map((p) => (
            <div
              key={p.name}
              className={cn(
                'rounded-[28px] p-8 md:p-10 flex flex-col',
                p.featured ? 'bg-empire-navy text-white shadow-2xl' : 'bg-white text-empire-navy'
              )}
            >
              <span
                className={cn(
                  'self-start rounded-full px-3 py-1 text-xs font-bold mb-6',
                  p.featured ? 'bg-empire-gold text-empire-navy' : 'bg-empire-cream text-empire-navy'
                )}
              >
                {p.tag}
              </span>
              <h3 className="font-heading font-extrabold text-3xl mb-3">{p.name}</h3>
              <p className={cn('mb-8', p.featured ? 'text-blue-50/80' : 'text-gray-600')}>{p.text}</p>
              <ul className="space-y-3 mb-10">
                {p.points.map((pt) => (
                  <li key={pt} className="flex gap-3">
                    <Check size={20} className={cn('flex-shrink-0 mt-0.5', p.featured ? 'text-empire-sun' : 'text-empire-gold')} />
                    <span>{pt}</span>
                  </li>
                ))}
              </ul>
              <Link
                href="/contact#contact"
                className={cn('mt-auto self-start', p.featured ? 'btn-gold' : 'btn-navy')}
              >
                Get a quote <ArrowRight size={18} />
              </Link>
            </div>
          ))}
        </div>
      </div>
    </section>
  )
}

/* ── Outage / cost callout ──────────────────────────────────── */
export function PowerCallout() {
  return (
    <section className="px-3 md:px-5 py-6 bg-white">
      <div className="relative overflow-hidden rounded-[28px] md:rounded-[40px] bg-gold-gradient">
        <div className="absolute -right-24 -top-24 h-80 w-80 rounded-full bg-white/15 blur-2xl" />
        <div className="relative container mx-auto px-6 md:px-10 py-14 md:py-16 flex flex-col md:flex-row md:items-center justify-between gap-8">
          <div className="max-w-2xl">
            <h2 className="font-heading font-extrabold text-3xl md:text-4xl text-empire-navy mb-3">
              Tired of outages and generator fuel bills?
            </h2>
            <p className="text-empire-navy/80 text-lg">
              Solar with battery storage keeps your home or business running quietly, day and night.
            </p>
          </div>
          <Link href="/solar-energy" className="btn-navy px-8 py-4 flex-shrink-0">
            See how it works <ArrowRight size={18} />
          </Link>
        </div>
      </div>
    </section>
  )
}

/* ── Customer portal ────────────────────────────────────────── */
const PORTAL_POINTS = [
  { icon: CalendarCheck, text: 'Follow your installation from survey to switch-on' },
  { icon: FileSignature, text: 'Review and sign your documents online' },
  { icon: Wallet, text: 'See your plan and payment schedule at a glance' },
]

export function PortalPromo() {
  const img = useSiteImages()
  return (
    <section className="py-20 md:py-28 bg-white">
      <div className="container mx-auto px-4 grid lg:grid-cols-2 gap-14 items-center">
        {/* Admin-chosen picture, or a sample dashboard card */}
        {img('portal_promo') ? (
          <img src={img('portal_promo')} alt="Customer portal" className="order-2 lg:order-1 w-full rounded-[32px] object-cover aspect-[4/3]" />
        ) : (
        <div className="order-2 lg:order-1 rounded-[32px] bg-empire-cream p-6 md:p-10">
          <div className="rounded-3xl bg-white shadow-xl p-6 max-w-sm mx-auto">
            <div className="flex items-center justify-between mb-6">
              <div>
                <p className="text-xs text-gray-500">Your system</p>
                <p className="font-heading font-bold text-empire-navy">Home solar + battery</p>
              </div>
              <span className="rounded-full bg-empire-gold/20 text-empire-gold-dark text-xs font-bold px-3 py-1">Active</span>
            </div>
            <div className="space-y-4">
              {[
                { icon: Sun, label: 'Site survey', done: true },
                { icon: Wrench, label: 'Installation', done: true },
                { icon: Zap, label: 'Switch-on', done: true },
                { icon: BatteryCharging, label: 'Maintenance visit', done: false },
              ].map(({ icon: Icon, label, done }) => (
                <div key={label} className="flex items-center gap-3">
                  <div className={cn('w-9 h-9 rounded-full flex items-center justify-center', done ? 'bg-empire-gold text-empire-navy' : 'bg-gray-100 text-gray-400')}>
                    <Icon size={16} />
                  </div>
                  <span className={cn('text-sm font-medium', done ? 'text-empire-navy' : 'text-gray-400')}>{label}</span>
                  {done && <Check size={16} className="ml-auto text-empire-gold" />}
                </div>
              ))}
            </div>
          </div>
        </div>
        )}

        <div className="order-1 lg:order-2">
          <p className="text-empire-gold-dark font-semibold mb-2">Customer portal</p>
          <h2 className="section-title mb-6">Everything about your system, in one place</h2>
          <ul className="space-y-4 mb-10">
            {PORTAL_POINTS.map(({ icon: Icon, text }) => (
              <li key={text} className="flex gap-4 items-start">
                <div className="w-10 h-10 rounded-full bg-empire-cream flex items-center justify-center flex-shrink-0">
                  <Icon size={18} className="text-empire-gold" />
                </div>
                <span className="text-lg text-gray-700 pt-1.5">{text}</span>
              </li>
            ))}
          </ul>
          <Link href="/portal" className="btn-navy">
            Go to login <ArrowRight size={18} />
          </Link>
        </div>
      </div>
    </section>
  )
}

/* ── FAQ ────────────────────────────────────────────────────── */
const FAQS = [
  {
    q: 'How much does a solar system cost?',
    a: 'It depends on how much power you use, which appliances you want to run on backup, and your roof or site. We start with a free site assessment and then give you a written quote with no obligation.',
  },
  {
    q: 'Can I pay in instalments?',
    a: 'Yes. Alongside paying outright, we offer financed packages with a deposit and fixed monthly payments. Financed packages need two guarantors. Our team will walk you through the requirements.',
  },
  {
    q: 'Will my system work during a power outage?',
    a: 'Yes, if it includes battery storage. Your batteries charge from the sun during the day and take over automatically when grid power goes off.',
  },
  {
    q: 'What happens after installation?',
    a: 'We commission and test your system, show you how to use it, and stay on hand for maintenance and support. You can follow your project and documents in the customer portal.',
  },
]

export function Faq() {
  const [open, setOpen] = useState<number | null>(0)
  const financing = useFinancing()
  const faqs = financing ? FAQS : FAQS.filter((f) => !mentionsFinance(f.q + ' ' + f.a))
  return (
    <section className="py-20 md:py-28 bg-empire-cream">
      <div className="container mx-auto px-4 grid lg:grid-cols-[1fr_1.6fr] gap-12">
        <div>
          <p className="text-empire-gold-dark font-semibold mb-2">FAQ</p>
          <h2 className="section-title mb-4">Questions, answered</h2>
          <p className="text-gray-600 mb-6">Can&apos;t find what you need? Our team is happy to help.</p>
          <Link href="/contact#contact" className="font-semibold text-empire-gold-dark hover:text-empire-navy inline-flex items-center gap-1">
            Contact us <ArrowRight size={16} />
          </Link>
        </div>
        <div className="space-y-3">
          {faqs.map((f, i) => (
            <div key={f.q} className="rounded-2xl bg-white">
              <button
                className="w-full flex items-center justify-between gap-4 text-left px-6 py-5 font-heading font-bold text-empire-navy text-lg"
                onClick={() => setOpen(open === i ? null : i)}
                aria-expanded={open === i}
              >
                {f.q}
                <ChevronDown size={20} className={cn('flex-shrink-0 text-empire-gold transition-transform', open === i && 'rotate-180')} />
              </button>
              {open === i && <p className="px-6 pb-6 -mt-1 text-gray-600 leading-relaxed">{f.a}</p>}
            </div>
          ))}
        </div>
      </div>
    </section>
  )
}

/* ── Explore tiles ──────────────────────────────────────────── */
const TILES = [
  { href: '/solar-energy', icon: Sun, title: 'Solar Energy', text: 'How solar and storage power your home.' },
  { href: '/services', icon: Zap, title: 'Solutions', text: 'Residential, commercial, backup and more.' },
  { href: '/portfolio', icon: Building2, title: 'Projects', text: 'See installations we have delivered.' },
  { href: '/about', icon: BadgeCheck, title: 'Company', text: 'Who we are and what we stand for.' },
]

export function ExploreTiles() {
  return (
    <section className="py-20 md:py-24 bg-white">
      <div className="container mx-auto px-4">
        <h2 className="section-title text-center mb-12">Own your power with Empire</h2>
        <div className="grid sm:grid-cols-2 lg:grid-cols-4 gap-5">
          {TILES.map(({ href, icon: Icon, title, text }) => (
            <Link
              key={href}
              href={href}
              className="group rounded-3xl border border-gray-100 p-7 hover:border-empire-gold hover:shadow-xl transition-all"
            >
              <Icon size={28} className="text-empire-gold mb-6" />
              <h3 className="font-heading font-bold text-xl text-empire-navy mb-2 flex items-center gap-2">
                {title}
                <ArrowRight size={18} className="opacity-0 -translate-x-2 group-hover:opacity-100 group-hover:translate-x-0 transition-all" />
              </h3>
              <p className="text-gray-600">{text}</p>
            </Link>
          ))}
        </div>
      </div>
    </section>
  )
}
