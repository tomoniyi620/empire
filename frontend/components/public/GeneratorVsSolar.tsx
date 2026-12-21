'use client'
import { useQuery } from '@tanstack/react-query'
import Link from 'next/link'
import { ArrowRight, Fuel, Sun } from 'lucide-react'
import { getGeneratorVsSolar } from '@/lib/api'

const naira = (n: number) => `₦${Math.round(n).toLocaleString('en-NG')}`

/**
 * "Generator or solar?": what the typical generator for each home costs to run, at today's fuel prices (Market figures,
 * updated daily), against the Home Series package for the same home. Hidden when there are no fuel prices yet.
 */
export default function GeneratorVsSolar() {
  const { data } = useQuery({ queryKey: ['generator-vs-solar'], queryFn: getGeneratorVsSolar, retry: false, staleTime: 600_000 })
  if (!data?.available || !data.packages?.length) return null
  return (
    <section id="generator-vs-solar" className="bg-empire-cream py-20 md:py-28">
      <div className="container mx-auto px-4">
        <div className="mb-10 max-w-2xl">
          <p className="mb-2 font-semibold text-empire-gold-dark">Generator or solar?</p>
          <h2 className="section-title">What your generator really costs</h2>
          <p className="mt-3 text-gray-600">
            Fuel and servicing for the generator a home of each size usually runs, at today&apos;s fuel prices
            {data.petrol ? ` (petrol ₦${Math.round(data.petrol).toLocaleString('en-NG')}` : ''}
            {data.diesel ? `${data.petrol ? ', ' : ' ('}diesel ₦${Math.round(data.diesel).toLocaleString('en-NG')}` : ''}
            {data.petrol || data.diesel ? ' a litre)' : ''}, against the solar package for the same home.
          </p>
        </div>
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {data.packages.map((p) => (
            <article key={p.name} className="rounded-2xl border border-gray-200 bg-white p-5 shadow-sm">
              <h3 className="font-heading text-lg font-bold text-empire-navy">{p.name}</h3>
              <div className="mt-3 rounded-xl bg-red-50 p-3">
                <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-red-700"><Fuel size={14} /> {p.generator} generator</p>
                <p className="mt-1 text-2xl font-extrabold text-red-700">{naira(p.gen_month)}<span className="text-sm font-semibold"> / month</span></p>
                <p className="text-xs text-red-700/80">{naira(p.gen_five_years)} over 5 years, and still paying</p>
              </div>
              <div className="mt-3 rounded-xl bg-emerald-50 p-3">
                <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-emerald-700"><Sun size={14} /> {p.name} solar package</p>
                {p.payback_months ? (
                  <>
                    <p className="mt-1 text-2xl font-extrabold text-emerald-700">Pays for itself in about {p.payback_months} months</p>
                    {p.five_year_saving && p.five_year_saving > 0 ? <p className="text-xs text-emerald-700/80">About {naira(p.five_year_saving)} saved over 5 years</p> : null}
                  </>
                ) : <p className="mt-1 text-sm text-emerald-700">One payment, free power from the sun after that.</p>}
              </div>
            </article>
          ))}
        </div>
        {data.basis && <p className="mt-6 max-w-3xl text-xs text-gray-500">{data.basis}</p>}
        <Link href="/services/#cost-calculator" className="btn-navy mt-6">
          Work out your own costs <ArrowRight size={18} aria-hidden="true" />
        </Link>
      </div>
    </section>
  )
}
