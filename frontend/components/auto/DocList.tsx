'use client'
import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useQueries } from '@tanstack/react-query'
import { ArrowLeft, ChevronRight, Search } from 'lucide-react'
import { fmtDate, fmtMoney, getRows, type OpsRow } from '@/lib/ops'

/** Where a document comes from: a tab, its number column and how to show each row. */
export type DocSource = {
  sheet: string
  idKey: string
  kind: string
  who: (r: OpsRow) => string
  date: (r: OpsRow) => string
  amount: (r: OpsRow) => any
  detail: (r: OpsRow) => string
}

/** A list of printable documents built from one or more Automobile tabs, newest first. */
export default function DocList({ title, hint, doc, sources, icon: Icon, empty }: {
  title: string; hint: string; doc: string; sources: DocSource[]; icon: React.ElementType; empty: string
}) {
  const results = useQueries({ queries: sources.map((s) => ({ queryKey: ['ops-rows', s.sheet], queryFn: () => getRows(s.sheet) })) })
  const [q, setQ] = useState('')
  const loading = results.some((r) => r.isLoading)
  const failed = results.some((r) => r.isError)

  const list = useMemo(() => {
    const t = q.trim().toLowerCase()
    const all = sources.flatMap((s, i) => (results[i].data || []).filter((r) => r[s.idKey]).map((r) => ({ s, r })))
    return all
      .filter(({ s, r }) => !t || [r[s.idKey], s.who(r), s.detail(r), s.kind].some((v) => String(v ?? '').toLowerCase().includes(t)))
      .sort((a, b) => String(b.s.date(b.r)).localeCompare(String(a.s.date(a.r))))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [results.map((r) => r.dataUpdatedAt).join(), q])

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href="/auto/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div>
          <h1 className="font-semibold text-empire-navy">{title}</h1>
          <p className="text-[11px] text-gray-500">{hint}</p>
        </div>
      </div>
      <label className="relative block">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search name, number or car"
          className="w-full rounded-md border border-gray-200 bg-white py-2.5 pl-9 pr-3 text-sm focus:border-empire-gold focus:outline-none" />
      </label>
      {loading && <p className="text-sm text-gray-500">Loading…</p>}
      {failed && <p className="text-sm text-red-600">Could not load the list. Check your connection and try again.</p>}
      {!loading && !failed && list.length === 0 && (
        <p className="rounded-lg border border-gray-100 bg-white p-4 text-sm text-gray-500">{q ? 'Nothing matches your search.' : empty}</p>
      )}
      <div className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {list.map(({ s, r }) => (
          <Link key={`${s.sheet}-${r._key}`} href={`/auto/print/?doc=${doc}&id=${encodeURIComponent(r[s.idKey])}`} className="flex items-center gap-3 px-4 py-3">
            <Icon size={18} className="flex-shrink-0 text-empire-gold-dark" />
            <span className="min-w-0 flex-1">
              <span className="block truncate text-sm font-medium text-empire-navy">{s.who(r) || '—'}</span>
              <span className="block truncate text-[11px] text-gray-500">
                {r[s.idKey]} · {fmtDate(s.date(r))} · {s.kind}{s.detail(r) ? ` · ${s.detail(r)}` : ''}
              </span>
            </span>
            <span className="text-sm font-semibold text-empire-navy">{fmtMoney(s.amount(r))}</span>
            <ChevronRight size={16} className="text-gray-400" />
          </Link>
        ))}
      </div>
    </div>
  )
}
