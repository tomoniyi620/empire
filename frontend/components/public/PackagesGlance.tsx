'use client'
import { useEffect, useRef, useState } from 'react'
import Link from 'next/link'
import { ArrowRight, Eye } from 'lucide-react'
import { cn } from '@/lib/utils'
import { CampaignMoreInfo } from '@/components/public/Campaign'
import api from '@/lib/api'

/* "All packages at a glance", as in the Own Your Power booklet, cheapest first. Naira, excluding VAT. */
export const PACKAGES = [
  { name: 'Basic Lite', fits: '', panels: 'None', array: '-', inverter: '1 × 3 kVA', battery: '1 × 5 kWh', maint: '₦100,000', price: '₦2,622,000' },
  { name: 'Basic Plus', fits: '', panels: 'None', array: '-', inverter: '1 × 6 kVA', battery: '1 × 10 kWh', maint: '₦150,000', price: '₦3,900,000' },
  { name: 'Basic Max', fits: '', panels: 'None', array: '-', inverter: '1 × 6 kVA', battery: '1 × 15 kWh', maint: '₦180,000', price: '₦4,464,000' },
  { name: 'Starter', fits: '1 bed', panels: '6 × 620W', array: '3,720W', inverter: '1 × 6 kVA', battery: '1 × 10 kWh', maint: '₦210,000', price: '₦5,904,000' },
  { name: 'Standard', fits: '2 bed', panels: '10 × 620W', array: '6,200W', inverter: '1 × 10 kVA', battery: '1 × 15 kWh', maint: '₦250,000', price: '₦7,506,000' },
  { name: 'Premium', fits: '3 bed', panels: '12 × 620W', array: '7,440W', inverter: '1 × 10 kVA', battery: '2 × 15 kWh', maint: '₦320,000', price: '₦10,830,000' },
  { name: 'Heavy', fits: '4 bed', panels: '16 × 620W', array: '9,920W', inverter: '2 × 10 kVA', battery: '3 × 15 kWh', maint: '₦450,000', price: '₦16,374,000' },
  { name: 'Heavy', fits: '5 bed', panels: '24 × 620W', array: '14,880W', inverter: '2 × 10 kVA', battery: '4 × 15 kWh', maint: '₦550,000', price: '₦20,832,000' },
]

type Pkg = (typeof PACKAGES)[number]
let live: Record<string, number> | null = null
let loading: Promise<Record<string, number> | null> | null = null

/**
 * The packages with today's prices from the app (the owner's approved price changes included); the prices above
 * until they arrive, or if the app cannot be reached.
 */
export function useLivePackages(): Pkg[] {
  const [prices, setPrices] = useState<Record<string, number> | null>(live)
  useEffect(() => {
    if (live) return
    loading ??= api.get('/public/package-prices').then((r) => (live = r.data?.prices || null)).catch(() => null)
    let on = true
    loading.then((p) => { if (on && p) setPrices(p) })
    return () => { on = false }
  }, [])
  if (!prices) return PACKAGES
  return PACKAGES.map((p) => {
    const v = prices[p.fits ? `${p.name} (${p.fits})` : p.name]
    return v && v > 0 ? { ...p, price: '₦' + Math.round(v).toLocaleString('en-NG') } : p
  })
}

const COLS: { key: keyof (typeof PACKAGES)[number]; label: string }[] = [
  { key: 'panels', label: 'Panels' },
  { key: 'array', label: 'Array output' },
  { key: 'inverter', label: 'Inverter' },
  { key: 'battery', label: 'Battery' },
  { key: 'maint', label: 'Maint. / year (optional)' },
]

const SHOW_FOR_MS = 6000

/** Prices (package and yearly maintenance) stay hidden until the visitor asks to see them. */
function PriceButton({ onClick, small }: Readonly<{ onClick: () => void; small?: boolean }>) {
  return (
    <button type="button" onClick={onClick}
      className={cn('inline-flex items-center gap-1 rounded-full border border-empire-gold/60 bg-empire-gold/10 font-semibold text-empire-gold-dark hover:bg-empire-gold/20 whitespace-nowrap',
        small ? 'px-2.5 py-0.5 text-xs' : 'px-3 py-1 text-xs')}>
      <Eye size={13} /> Show price
    </button>
  )
}

export default function PackagesGlance({ className }: { className?: string }) {
  // one package's price at a time, hidden again after a few seconds
  const [open, setOpen] = useState<string | null>(null)
  const timer = useRef<ReturnType<typeof setTimeout>>()
  const show = (id: string) => {
    clearTimeout(timer.current)
    setOpen(id)
    timer.current = setTimeout(() => setOpen(null), SHOW_FOR_MS)
  }
  useEffect(() => () => clearTimeout(timer.current), [])
  const packages = useLivePackages()
  const shown: Record<string, boolean> = open ? { [open]: true } : {}
  return (
    <section id="packages" className={cn('py-20 md:py-28 bg-white', className)}>
      <div className="container mx-auto px-4">
        <div className="max-w-2xl mb-10">
          <p className="text-empire-gold-dark font-semibold mb-2">Packages &amp; prices</p>
          <h2 className="section-title">All packages at a glance</h2>
          <p className="text-gray-600 mt-3">Naira (₦), excluding VAT. Supply, installation and set-up included.</p>
        </div>

        {/* wide screens: the booklet's table */}
        <div className="hidden md:block overflow-hidden rounded-[20px] border border-gray-100 shadow-sm">
          <table className="w-full text-sm">
            <thead className="bg-empire-navy text-white">
              <tr>
                <th className="text-left px-4 py-3 font-semibold">Package</th>
                {COLS.map((c) => <th key={c.key} className="text-left px-4 py-3 font-semibold">{c.label}</th>)}
                <th className="text-right px-4 py-3 font-semibold">Price</th>
              </tr>
            </thead>
            <tbody>
              {packages.map((p, i) => (
                <tr key={p.name + p.fits} className={i % 2 ? 'bg-empire-cream/60' : 'bg-white'}>
                  <td className="px-4 py-3 font-semibold text-empire-navy">{p.name}{p.fits && <span className="font-normal text-gray-500"> ({p.fits})</span>}</td>
                  {COLS.map((c) => (
                    <td key={c.key} className="px-4 py-3 text-gray-700">
                      {c.key === 'maint' && !shown[p.name + p.fits] ? <span className="text-gray-400">—</span> : p[c.key]}
                    </td>
                  ))}
                  <td className="px-4 py-3 text-right font-bold text-empire-navy whitespace-nowrap">
                    {shown[p.name + p.fits] ? p.price : <PriceButton onClick={() => show(p.name + p.fits)} />}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {/* phones: one card per package */}
        <div className="md:hidden grid gap-3">
          {packages.map((p) => (
            <div key={p.name + p.fits} className="rounded-2xl border border-gray-100 bg-empire-cream/50 p-4">
              <div className="flex items-baseline justify-between gap-2">
                <h3 className="font-heading font-bold text-empire-navy">{p.name}{p.fits && <span className="font-normal text-gray-500 text-sm"> ({p.fits})</span>}</h3>
                {shown[p.name + p.fits]
                  ? <span className="font-bold text-empire-navy">{p.price}</span>
                  : <PriceButton small onClick={() => show(p.name + p.fits)} />}
              </div>
              <dl className="mt-2 grid grid-cols-2 gap-x-3 gap-y-1 text-[13px]">
                {COLS.map((c) => (
                  <div key={c.key} className="contents">
                    <dt className="text-gray-500">{c.label}</dt>
                    <dd className="text-gray-800">{c.key === 'maint' && !shown[p.name + p.fits] ? '—' : p[c.key]}</dd>
                  </div>
                ))}
              </dl>
            </div>
          ))}
        </div>

        <CampaignMoreInfo />

        <div className="mt-8 flex flex-col sm:flex-row sm:items-center gap-4">
          <Link href="/contact#contact" className="btn-gold self-start">Get a quote <ArrowRight size={18} /></Link>
          <p className="text-sm text-gray-600">Need something different? We design custom systems for homes, shops, offices and other businesses.</p>
        </div>
      </div>
    </section>
  )
}
