'use client'
import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ChevronLeft, ChevronRight, History, Search } from 'lucide-react'
import { getAuditTrail, getMeta, isAccounts } from '@/lib/ops'
import BackButton from '@/components/BackButton'

const when = (s: string) => {
  const d = new Date(s)
  return isNaN(d.getTime()) ? s : d.toLocaleString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })
}

/** Accounts and Audit: who added, changed or deleted which row (with before and after), settings and month closing. */
export default function AuditTrailPage() {
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const [page, setPage] = useState(0)
  const [user, setUser] = useState('')
  const [q, setQ] = useState('')
  const [text, setText] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [openId, setOpenId] = useState<number | null>(null)
  useEffect(() => { const t = setTimeout(() => { setText(q); setPage(0) }, 400); return () => clearTimeout(t) }, [q])

  const allowed = !!meta && isAccounts(meta)
  const params: Record<string, string | number> = { page, size: 30 }
  if (user) params.user = user
  if (text.trim()) params.q = text.trim()
  if (from) params.from = from
  if (to) params.to = to
  const { data, isLoading, isError } = useQuery({
    queryKey: ['ops-audit-trail', params],
    queryFn: () => getAuditTrail(params),
    enabled: allowed,
  })

  if (!meta) return <p className="text-sm text-gray-500">Loading…</p>
  if (!allowed) return <p className="text-sm text-gray-600">The audit trail is for the Accounts and Audit department and admins.</p>
  const field = 'border border-gray-200 rounded-md px-2 py-1.5 text-sm bg-white'

  return (
    <div className="space-y-3">
      <div>
        <BackButton />
        <h1 className="text-base font-semibold text-empire-navy flex items-center gap-2"><History size={18} /> Audit trail</h1>
        <p className="text-xs text-gray-500">Every row added, changed (before and after) or deleted on the tabs you can see, settings changes and month closing. Newest first. Read only.</p>
      </div>

      <div className="bg-white rounded-lg border border-gray-100 p-3 grid grid-cols-2 gap-2">
        <label className={`${field} col-span-2 flex items-center gap-1`}>
          <Search size={14} className="text-gray-400" />
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search: tab, record no., amount…" className="outline-none w-full" />
        </label>
        <select value={user} onChange={(e) => { setUser(e.target.value); setPage(0) }} className={`${field} col-span-2`} aria-label="User">
          <option value="">Everyone</option>
          {(data?.users ?? []).map((u) => <option key={u} value={u}>{u}</option>)}
        </select>
        <label className="text-[11px] text-gray-500">From
          <input type="date" value={from} onChange={(e) => { setFrom(e.target.value); setPage(0) }} className={`${field} w-full`} />
        </label>
        <label className="text-[11px] text-gray-500">To
          <input type="date" value={to} onChange={(e) => { setTo(e.target.value); setPage(0) }} className={`${field} w-full`} />
        </label>
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the audit trail.</p>}
      {data && (
        <>
          <p className="text-xs text-gray-500">{data.total.toLocaleString()} change{data.total === 1 ? '' : 's'}</p>
          <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
            {data.entries.length === 0 && <p className="p-3 text-sm text-gray-500">Nothing found.</p>}
            {data.entries.map((e) => (
              <button key={e.id} type="button" onClick={() => setOpenId(openId === e.id ? null : e.id)} className="w-full text-left px-3 py-2.5">
                <div className="flex items-start justify-between gap-2">
                  <span className="text-sm text-empire-navy">{e.action}</span>
                  <span className="text-[11px] text-gray-500 shrink-0">{when(e.at)}</span>
                </div>
                <div className="text-xs text-gray-600">{e.target} · {e.username || 'system'}</div>
                {openId === e.id && e.details && (
                  <pre className="mt-1.5 text-[11px] text-gray-700 whitespace-pre-wrap break-words bg-gray-50 rounded p-2 font-sans">{e.details}</pre>
                )}
              </button>
            ))}
          </div>
          {data.pages > 1 && (
            <div className="flex items-center justify-between text-sm">
              <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} className="flex items-center gap-1 disabled:opacity-40"><ChevronLeft size={16} /> Newer</button>
              <span className="text-xs text-gray-500">Page {page + 1} of {data.pages}</span>
              <button type="button" disabled={page + 1 >= data.pages} onClick={() => setPage(page + 1)} className="flex items-center gap-1 disabled:opacity-40">Older <ChevronRight size={16} /></button>
            </div>
          )}
        </>
      )}
    </div>
  )
}
