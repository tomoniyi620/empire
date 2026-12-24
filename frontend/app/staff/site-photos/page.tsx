'use client'
import { Suspense, useMemo, useState } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, Camera, ChevronRight, Search } from 'lucide-react'
import { fmtDate, getRows } from '@/lib/ops'
import SitePhotos from '@/components/SitePhotos'

/** Before and after installation photos: choose a work order, then follow the steps. */
export default function SitePhotosPage() {
  return <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}><Screen /></Suspense>
}

function Screen() {
  const wo = useSearchParams().get('wo')
  if (wo) return (
    <div className="space-y-2 pb-6">
      <Link href="/staff/site-photos/" className="inline-flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Work orders</Link>
      <SitePhotos wo={wo} />
    </div>
  )
  return <List />
}

function List() {
  const { data: rows = [], isLoading, isError } = useQuery({ queryKey: ['ops-rows', 'Work_Orders'], queryFn: () => getRows('Work_Orders') })
  const [q, setQ] = useState('')
  const list = useMemo(() => {
    const t = q.trim().toLowerCase()
    return rows.filter((w) => w.wo_no && String(w.status || '') !== 'Cancelled')
      .filter((w) => !t || [w.wo_no, w.customer, w.technician, w.site_address].some((v) => String(v ?? '').toLowerCase().includes(t)))
      .sort((a, b) => String(b.date_issued || '').localeCompare(String(a.date_issued || '')))
  }, [rows, q])
  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href="/staff/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div>
          <h1 className="font-semibold text-empire-navy">Before and after photos</h1>
          <p className="text-[11px] text-gray-500">Choose the work order. The app tells you each photo to take, before the job starts and after it is finished.</p>
        </div>
      </div>
      <label className="relative block">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search work order, customer, technician or address"
          className="w-full rounded-md border border-gray-200 bg-white py-2.5 pl-9 pr-3 text-sm focus:border-empire-gold focus:outline-none" />
      </label>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the work orders.</p>}
      <div className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {list.map((w) => (
          <Link key={w._key} href={`/staff/site-photos/?wo=${encodeURIComponent(w.wo_no)}`} className="flex items-center gap-3 px-4 py-3">
            <Camera size={18} className="shrink-0 text-empire-gold-dark" />
            <span className="min-w-0 flex-1">
              <span className="block text-sm font-medium text-empire-navy">{w.wo_no} · {w.customer}</span>
              <span className="block truncate text-[11px] text-gray-500">{[w.package, w.technician, w.status, w.scheduled_start && `start ${fmtDate(w.scheduled_start)}`].filter(Boolean).join(' · ')}</span>
            </span>
            <ChevronRight size={16} className="text-gray-400" />
          </Link>
        ))}
      </div>
    </div>
  )
}
