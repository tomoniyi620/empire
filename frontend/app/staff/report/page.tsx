'use client'
import { Suspense, useRef } from 'react'
import Link from 'next/link'
import { usePathname, useRouter, useSearchParams } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, Printer } from 'lucide-react'
import { errorMessage, fmtDate, getReport } from '@/lib/ops'
import { Block } from '@/components/ops/ReportBlocks'
import { useAppBase } from '@/lib/appBase'
import SendDoc from '@/components/ops/SendDoc'
import Tagline, { TAGLINE } from '@/components/Tagline'

/** Report choices that pick one record (a financed sale, a loan). */
const PARAM_KEYS = ['sale', 'loan', 'client', 'period']
const EMPTY: Record<string, string> = { sale: 'There are no financed sales yet.', loan: 'There are no loans yet.', client: 'There are no fleet clients yet.', period: 'No payments yet.' }

export default function ReportPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <ReportView />
    </Suspense>
  )
}

function ReportView() {
  const sp = useSearchParams()
  const router = useRouter()
  const base = useAppBase()
  // /auto/loans/ is this screen fixed on the Loan schedule
  const onLoans = (usePathname() || '').startsWith('/auto/loans')
  const id = onLoans ? 'auto_loan_schedule' : sp.get('r') || ''
  const paper = useRef<HTMLDivElement>(null)
  const here = onLoans ? '/auto/loans/?' : `${base}/report/?r=${id}&`
  const params: Record<string, string> = {}
  for (const k of PARAM_KEYS) { const v = sp.get(k); if (v) params[k] = v }
  const { data: report, isLoading, error } = useQuery({
    queryKey: ['ops-report', id, JSON.stringify(params)],
    queryFn: () => getReport(id, params),
    enabled: !!id,
  })

  // opened without a report chosen (e.g. a bookmark): send them to the list, not a server error
  if (!id) return <p className="text-sm text-gray-600">No report chosen. <Link href={`${base}/reports/`} className="underline font-medium">Choose one from Reports</Link>.</p>
  if (isLoading) return <p className="text-sm text-gray-500">Working it out…</p>
  if (error || !report) return <p className="text-sm text-red-600">{errorMessage(error, 'Could not load this report.')}</p>

  const pKey = PARAM_KEYS.find((k) => report.params?.[k])
  const param = pKey ? report.params![pKey] : undefined
  const current = pKey ? params[pKey] || '' : ''

  return (
    <div ref={paper} className="space-y-4 report-print">
      <div className="flex flex-wrap items-center justify-between gap-2 print:hidden" data-html2canvas-ignore>
        <Link href={`${base}/reports/`} className="flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Reports</Link>
        <div className="flex flex-wrap gap-2">
          <button onClick={() => window.print()} className="flex items-center gap-1 text-xs text-gray-600 border border-gray-200 bg-white rounded px-2.5 py-1.5">
            <Printer size={14} /> Print
          </button>
          <SendDoc target={paper} fileName={`${report.title}${current ? `-${current}` : ''}-${String(report.asOf).slice(0, 10)}.pdf`}
            subject={`${report.title}${current ? ` (${current})` : ''}`}
            message={`Good day,\nPlease find attached the ${report.title}${current ? ` for ${current}` : ''}, as of ${fmtDate(report.asOf)}.\n\nEmpire International Limited\n${TAGLINE}`} />
        </div>
      </div>

      <div>
        <h1 className="font-heading text-lg font-bold text-empire-navy">{report.title}</h1>
        <p className="text-[11px] text-gray-500">As of {fmtDate(report.asOf)}</p>
        {report.note && <p className="text-xs text-gray-600 mt-1">{report.note}</p>}
      </div>

      {param && pKey && (
        <label className="block print:hidden" data-html2canvas-ignore>
          <span className="block text-xs font-medium text-gray-700 mb-1">{param.label}</span>
          <select
            value={current}
            onChange={(e) => router.replace(e.target.value ? `${here}${pKey}=${encodeURIComponent(e.target.value)}` : here.slice(0, -1))}
            className="w-full sm:max-w-md border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white"
          >
            <option value="">{pKey === 'period' ? 'All time' : 'Choose…'}</option>
            {param.options.map((o) => {
              const v = o.split(' · ')[0]
              return <option key={v} value={v}>{o}</option>
            })}
          </select>
          {param.options.length === 0 && <span className="text-xs text-gray-500">{EMPTY[pKey]}</span>}
        </label>
      )}

      {report.blocks.map((b, i) => <Block key={i} block={b} />)}
      <Tagline />
    </div>
  )
}
