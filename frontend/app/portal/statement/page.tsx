'use client'
import { Suspense } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, Printer } from 'lucide-react'
import { errorMessage, type ReportBlock } from '@/lib/ops'
import { getMyStatement } from '@/lib/portal'
import { Block } from '@/components/ops/ReportBlocks'
import Tagline from '@/components/Tagline'

/** A fleet client's monthly statement (Automobile), as Empire sent it. */
export default function StatementPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <Statement />
    </Suspense>
  )
}

function Statement() {
  const month = useSearchParams().get('m') || ''
  const { data, isLoading, isError, error } = useQuery({ queryKey: ['portal-statement', month], queryFn: () => getMyStatement(month), enabled: !!month })

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2 print:hidden">
        <Link href="/portal/" aria-label="Back" className="flex items-center gap-1 text-sm text-gray-600"><ArrowLeft size={18} /> Back</Link>
        {data && (
          <button onClick={() => window.print()} className="flex items-center gap-1 text-xs border border-gray-200 bg-white rounded px-2.5 py-1.5">
            <Printer size={14} /> Print or save PDF
          </button>
        )}
      </div>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">{errorMessage(error, 'Could not load this statement.')}</p>}
      {data && (
        <>
          <h1 className="font-heading text-lg font-semibold text-empire-navy">{data.title}</h1>
          <div className="space-y-4">
            {((data.blocks || []) as ReportBlock[]).map((b, i) => <Block key={i} block={b} />)}
          </div>
          <p className="text-[11px] text-gray-500">Please check this statement and message us within 14 days if anything is not right.</p>
          <Tagline />
        </>
      )}
    </div>
  )
}
