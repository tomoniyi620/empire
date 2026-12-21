'use client'
import { Fragment, useEffect, useState } from 'react'
import { useRouter } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { ScrollText, Search, ChevronLeft, ChevronRight } from 'lucide-react'
import api from '@/lib/api'
import { getAuthUser } from '@/lib/auth'

interface AuditEntry {
  id: number
  at: string
  username: string | null
  role: string | null
  department: string | null
  ip: string | null
  method: string | null
  path: string | null
  action: string
  target: string | null
  details: string | null
  status: number | null
}
interface AuditPage { entries: AuditEntry[]; page: number; pages: number; total: number; users: string[] }

const when = (s: string) => {
  const d = new Date(s)
  return isNaN(d.getTime()) ? s : d.toLocaleString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', second: '2-digit' })
}

/** Every user action: sign-ins, changes to records (before and after), approvals, downloads, user and settings changes. Super admins only. */
export default function AuditLogPage() {
  const router = useRouter()
  const me = getAuthUser()
  const [page, setPage] = useState(0)
  const [user, setUser] = useState('')
  const [q, setQ] = useState('')
  const [text, setText] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [openId, setOpenId] = useState<number | null>(null)

  useEffect(() => { if (me && me.role !== 'SUPER_ADMIN') router.replace('/admin') }, [me, router])
  useEffect(() => { const t = setTimeout(() => { setText(q); setPage(0) }, 400); return () => clearTimeout(t) }, [q])

  const params = { page, size: 50, user: user || undefined, q: text.trim() || undefined, from: from || undefined, to: to || undefined }
  const { data, isLoading, isError } = useQuery({
    queryKey: ['audit', params],
    queryFn: () => api.get<AuditPage>('/super-admin/audit', { params }).then((r) => r.data),
    enabled: me?.role === 'SUPER_ADMIN',
  })

  if (me?.role !== 'SUPER_ADMIN') return null

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-empire-navy flex items-center gap-2"><ScrollText size={22} /> Audit log</h1>
        <p className="text-sm text-gray-500">Every action by every user, newest first: sign-ins, records added, changed (with before and after) or deleted, approvals, downloads and settings.</p>
      </div>

      <div className="admin-card flex flex-wrap gap-2 items-center">
        <select value={user} onChange={(e) => { setUser(e.target.value); setPage(0) }} className="border rounded-md px-2 py-1.5 text-sm" aria-label="User">
          <option value="">All users</option>
          {(data?.users ?? []).map((u) => <option key={u} value={u}>{u}</option>)}
        </select>
        <label className="flex items-center gap-1 border rounded-md px-2 py-1.5 text-sm flex-1 min-w-[12rem]">
          <Search size={14} className="text-gray-400" />
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search action, record, changes…" className="outline-none w-full" />
        </label>
        <label className="text-xs text-gray-500 flex items-center gap-1">From
          <input type="date" value={from} onChange={(e) => { setFrom(e.target.value); setPage(0) }} className="border rounded-md px-2 py-1 text-sm" />
        </label>
        <label className="text-xs text-gray-500 flex items-center gap-1">To
          <input type="date" value={to} onChange={(e) => { setTo(e.target.value); setPage(0) }} className="border rounded-md px-2 py-1 text-sm" />
        </label>
        {data && <span className="text-xs text-gray-500 ml-auto">{data.total.toLocaleString()} entries</span>}
      </div>

      <div className="admin-card overflow-x-auto p-0">
        {isLoading && <p className="p-4 text-sm text-gray-500">Loading…</p>}
        {isError && <p className="p-4 text-sm text-red-600">Could not load the audit log.</p>}
        {data && !data.entries.length && <p className="p-4 text-sm text-gray-500">Nothing matches.</p>}
        {!!data?.entries.length && (
          <table className="w-full text-sm">
            <thead className="bg-gray-50 border-b border-gray-100">
              <tr>{['When', 'User', 'Action', 'Record', 'IP'].map((h) => (
                <th key={h} className="text-left px-4 py-3 text-xs font-semibold text-gray-500 uppercase tracking-wider">{h}</th>
              ))}</tr>
            </thead>
            <tbody className="divide-y divide-gray-50">
              {data.entries.map((e) => {
                const refused = e.status != null && e.status >= 400
                return (
                  <Fragment key={e.id}>
                    <tr onClick={() => setOpenId(openId === e.id ? null : e.id)} className={`cursor-pointer hover:bg-gray-50 ${refused ? 'bg-red-50/40' : ''}`}>
                      <td className="px-4 py-2 whitespace-nowrap text-gray-600">{when(e.at)}</td>
                      <td className="px-4 py-2 whitespace-nowrap">
                        <div className="font-medium text-empire-navy">{e.username || '—'}</div>
                        <div className="text-xs text-gray-400">{[e.role, e.department].filter(Boolean).join(' · ')}</div>
                      </td>
                      <td className={`px-4 py-2 ${refused ? 'text-red-700' : 'text-gray-800'}`}>{e.action}</td>
                      <td className="px-4 py-2 text-gray-600">{e.target || ''}</td>
                      <td className="px-4 py-2 text-xs text-gray-400 whitespace-nowrap">{e.ip}</td>
                    </tr>
                    {openId === e.id && (
                      <tr className="bg-gray-50">
                        <td colSpan={5} className="px-4 py-3 text-xs text-gray-700">
                          {e.details && <pre className="whitespace-pre-wrap font-sans mb-2">{e.details}</pre>}
                          <div className="text-gray-400">{e.method} {e.path}{e.status != null ? ` → ${e.status}` : ''}</div>
                        </td>
                      </tr>
                    )}
                  </Fragment>
                )
              })}
            </tbody>
          </table>
        )}
      </div>

      {data && data.pages > 1 && (
        <div className="flex items-center justify-center gap-3 text-sm">
          <button disabled={page === 0} onClick={() => setPage(page - 1)} className="p-1.5 border rounded disabled:opacity-40" aria-label="Newer"><ChevronLeft size={16} /></button>
          <span>Page {page + 1} of {data.pages}</span>
          <button disabled={page + 1 >= data.pages} onClick={() => setPage(page + 1)} className="p-1.5 border rounded disabled:opacity-40" aria-label="Older"><ChevronRight size={16} /></button>
        </div>
      )}
    </div>
  )
}
