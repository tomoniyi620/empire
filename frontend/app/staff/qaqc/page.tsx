'use client'
import { Suspense, useMemo, useState } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, Camera, ChevronRight, ClipboardCheck, Search } from 'lucide-react'
import { fmtDate, getRows } from '@/lib/ops'
import FormView from '@/app/portal/form/FormView'

/**
 * QA/QC checklist for Operations, filled in on site. Pick a work order; the customer, technician and the serialised
 * equipment issued to it are filled in. Signing off records the result on the work order.
 */
export default function StaffQaqcPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <QaqcScreen />
    </Suspense>
  )
}

function QaqcScreen() {
  const wo = useSearchParams().get('wo')
  if (wo) return (
    <div className="space-y-3">
      <Link href={`/staff/site-photos/?wo=${encodeURIComponent(wo)}`} className="flex items-center justify-between rounded-lg bg-empire-navy px-4 py-3 text-sm text-white">
        <span className="flex items-center gap-2"><Camera size={18} className="text-empire-gold" /> Before and after photos for {wo}</span>
        <ChevronRight size={16} className="text-gray-300" />
      </Link>
      <FormView field />
    </div>
  )
  return <WorkOrderList />
}

function WorkOrderList() {
  const { data: rows = [], isLoading, isError } = useQuery({ queryKey: ['ops-rows', 'Work_Orders'], queryFn: () => getRows('Work_Orders') })
  const [q, setQ] = useState('')
  const [all, setAll] = useState(false)
  const list = useMemo(() => {
    const t = q.trim().toLowerCase()
    return rows
      .filter((w) => w.wo_no && String(w.status || '') !== 'Cancelled')
      .filter((w) => all || !w.qc_result_qc_01)
      .filter((w) => !t || [w.wo_no, w.customer, w.technician, w.site_address].some((v) => String(v ?? '').toLowerCase().includes(t)))
      .sort((a, b) => String(b.scheduled_start ?? b.date_issued ?? '').localeCompare(String(a.scheduled_start ?? a.date_issued ?? '')))
  }, [rows, q, all])

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href="/staff/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div>
          <h1 className="font-semibold text-empire-navy">QA/QC checklist</h1>
          <p className="text-[11px] text-gray-500">Choose the work order you are inspecting. Customer, technician and equipment details are filled in for you.</p>
        </div>
      </div>
      <label className="relative block">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search work order, customer, technician or address"
          className="w-full rounded-md border border-gray-200 bg-white py-2.5 pl-9 pr-3 text-sm focus:border-empire-gold focus:outline-none" />
      </label>
      <label className="flex items-center gap-2 text-xs text-gray-600">
        <input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} /> Include work orders that already have a QC result
      </label>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the work orders.</p>}
      {!isLoading && !isError && list.length === 0 && (
        <p className="rounded-lg border border-gray-100 bg-white p-4 text-sm text-gray-500">No work orders waiting for QA/QC.</p>
      )}
      <div className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {list.map((w) => (
          <Link key={w._key} href={`/staff/qaqc/?wo=${encodeURIComponent(w.wo_no)}`} className="flex items-center gap-3 px-4 py-3">
            <ClipboardCheck size={18} className="shrink-0 text-empire-gold-dark" />
            <span className="min-w-0 flex-1">
              <span className="block text-sm font-medium text-empire-navy">{w.wo_no} · {w.customer}</span>
              <span className="block truncate text-[11px] text-gray-500">
                {[w.package, w.technician, w.status, w.scheduled_start && `start ${fmtDate(w.scheduled_start)}`, w.qc_result_qc_01 && `QC: ${w.qc_result_qc_01}`]
                  .filter(Boolean).join(' · ')}
              </span>
            </span>
            <ChevronRight size={16} className="text-gray-400" />
          </Link>
        ))}
      </div>
    </div>
  )
}
