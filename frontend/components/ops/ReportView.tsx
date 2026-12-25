'use client'
import { useRef } from 'react'
import { useQuery } from '@tanstack/react-query'
import SendDoc from '@/components/ops/SendDoc'
import { AlertTriangle, Printer } from 'lucide-react'
import { errorMessage, fmtDate, getReport } from '@/lib/ops'
import { Block } from '@/components/ops/ReportBlocks'
import Tagline, { TAGLINE } from '@/components/Tagline'

/** A server-built report (Automobile dashboard, Company performance ...) with its title, note and blocks. */
/**
 * blocks: show only blocks whose title starts with one of these; adviceAreas: in the Advice table, only these areas.
 */
export default function ReportView({ id, blocks, adviceAreas }: { id: string; blocks?: string[]; adviceAreas?: string[] }) {
  const paper = useRef<HTMLDivElement>(null)
  const { data: report, isLoading, error } = useQuery({ queryKey: ['ops-report', id], queryFn: () => getReport(id) })
  if (isLoading) return <p className="text-sm text-gray-500">Working it out…</p>
  if (error || !report) return <p className="text-sm text-red-600">{errorMessage(error, 'Could not load this report.')}</p>
  return (
    <div ref={paper} className="space-y-4 report-print">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h2 className="font-heading text-lg font-bold text-empire-navy">{report.title}</h2>
          <p className="text-[11px] text-gray-500">As of {fmtDate(report.asOf)}</p>
          {report.note && <p className="text-xs text-gray-600 mt-1 max-w-3xl">{report.note}</p>}
        </div>
        <div className="flex flex-wrap gap-2 print:hidden" data-html2canvas-ignore>
          <button onClick={() => window.print()} className="flex items-center gap-1 text-xs text-gray-600 border border-gray-200 bg-white rounded px-2.5 py-1.5">
            <Printer size={14} /> Print
          </button>
          <SendDoc target={paper} fileName={`${report.title}-${String(report.asOf).slice(0, 10)}.pdf`} subject={report.title}
            message={`Good day,\nPlease find attached the ${report.title}, as of ${fmtDate(report.asOf)}.\n\nEmpire International Limited\n${TAGLINE}`} />
        </div>
      </div>
      {(report.alerts || []).map((a) => (
        <div key={a} className="flex items-start gap-2 rounded-lg border border-amber-300 bg-amber-50 px-3 py-2 text-sm text-amber-900">
          <AlertTriangle size={16} className="mt-0.5 shrink-0" /> {a}
        </div>
      ))}
      {report.blocks.filter((b: any) => !blocks || blocks.some((t) => String(b.title || '').startsWith(t)))
        .map((b: any) => adviceAreas && b.title === 'Advice' && Array.isArray(b.rows) ? { ...b, rows: b.rows.filter((r: any) => adviceAreas.includes(r.area)) } : b)
        .map((b, i) => <Block key={i} block={b} />)}
      <Tagline />
    </div>
  )
}
