'use client'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, Download, FileText } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { errorMessage, fmtDate } from '@/lib/ops'
import { blobTo } from '@/lib/paydocs'

type Doc = { id: number; docName: string; number: string; date: string; fileName: string; business: string }

/* Documents from Empire, to read, download and print: a customer's quotations, invoices and receipts, a supplier's
   purchase orders, a technician's work orders, and the car buyers', owners' and fleet operators' quotations, invoices
   and receipts. The latest copy of each, as staff last printed or sent it. */
export default function PortalDocuments() {
  const { data = [], isLoading, isError, error } = useQuery({
    queryKey: ['portal-empire-docs'], queryFn: () => api.get<Doc[]>('/portal/empire-documents').then((r) => r.data), retry: false,
  })
  const open = (d: Doc, download: boolean) =>
    blobTo(`/portal/empire-documents/${d.id}/file`, download ? { download: 1 } : undefined, !download, d.fileName || `${d.number}.pdf`)
      .catch((e) => toast.error(errorMessage(e, 'Could not open it')))
  const groups = Array.from(new Set(data.map((d) => d.docName)))
  return (
    <div className="space-y-3 pb-6">
      <Link href="/portal/" className="inline-flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Back</Link>
      <div>
        <h1 className="font-heading text-lg font-semibold text-empire-navy">Your documents</h1>
        <p className="text-[11px] text-gray-500">Open, download or print your documents from Empire. Each is the latest copy.</p>
      </div>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">{errorMessage(error, 'Could not open your documents')}</p>}
      {!isLoading && !isError && data.length === 0 && <p className="text-sm text-gray-500">No document from Empire yet. They appear here once we issue them to you.</p>}
      {groups.map((g) => (
        <section key={g}>
          <h2 className="text-sm font-semibold text-empire-navy mb-1">{g}s</h2>
          <ul className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
            {data.filter((d) => d.docName === g).map((d) => (
              <li key={d.id} className="px-3 py-2.5 flex items-center justify-between gap-2">
                <button onClick={() => open(d, false)} className="text-left min-w-0 flex items-center gap-2">
                  <FileText size={16} className="text-gray-400 shrink-0" />
                  <span className="min-w-0">
                    <span className="block text-sm text-empire-navy truncate">{d.docName} {d.number}</span>
                    <span className="block text-[11px] text-gray-500">{fmtDate(d.date)}</span>
                  </span>
                </button>
                <button onClick={() => open(d, true)} aria-label={`Download ${d.docName} ${d.number}`}
                  className="shrink-0 flex items-center gap-1 text-xs border border-gray-200 rounded-md px-2 py-1 text-empire-navy">
                  <Download size={14} /> Download
                </button>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  )
}
