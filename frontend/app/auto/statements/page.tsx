'use client'
import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useRouter } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CheckCircle2, ChevronRight, FileText } from 'lucide-react'
import toast from 'react-hot-toast'
import { createRow, errorMessage, fmtDate, fmtMoney, getRows, updateRow } from '@/lib/ops'

const lastMonth = () => { const d = new Date(); d.setDate(1); d.setMonth(d.getMonth() - 1); return d.toISOString().slice(0, 7) }

/**
 * Monthly statements for fleet clients (car owners). One is made for each client at the end of every month
 * and admins are notified; open it to print, save as PDF or send it, then mark it sent.
 */
export default function ClientStatementsPage() {
  const qc = useQueryClient()
  const router = useRouter()
  const { data: rows = [], isLoading, isError } = useQuery({ queryKey: ['ops-rows', 'Auto_Client_Statements'], queryFn: () => getRows('Auto_Client_Statements') })
  const { data: clients = [] } = useQuery({ queryKey: ['ops-rows', 'Auto_Clients'], queryFn: () => getRows('Auto_Clients') })
  const [client, setClient] = useState('')
  const [month, setMonth] = useState(lastMonth())
  const [busy, setBusy] = useState(false)

  const list = useMemo(() => [...rows].filter((r) => r.statement_no)
    .sort((a, b) => String(b.month ?? '').localeCompare(String(a.month ?? '')) || String(a.client).localeCompare(String(b.client))), [rows])
  const waiting = list.filter((r) => r.status === 'Ready to send').length

  async function markSent(key: string) {
    try {
      await updateRow('Auto_Client_Statements', key, { sent: 'Yes', sent_on: new Date().toISOString().slice(0, 10) })
      qc.invalidateQueries({ queryKey: ['ops-rows', 'Auto_Client_Statements'] })
      qc.invalidateQueries({ queryKey: ['admin-alerts'] })
      toast.success('Marked as sent. The client can now see it in their portal')
    } catch (e) { toast.error(errorMessage(e, 'Could not save')) }
  }

  async function makeNow(e: React.FormEvent) {
    e.preventDefault()
    if (!client || !month) { toast.error('Choose a client and a month'); return }
    const existing = list.find((r) => String(r.client).toLowerCase() === client.toLowerCase() && String(r.month ?? '').slice(0, 7) === month)
    if (existing) { router.push(`/auto/print/?doc=auto_statement&id=${encodeURIComponent(existing.statement_no)}`); return }
    setBusy(true)
    try {
      const [y, m] = month.split('-').map(Number)
      const end = new Date(Date.UTC(y, m, 0)).toISOString().slice(0, 10)
      const res = await createRow('Auto_Client_Statements', { client, month: end, sent: 'No' })
      qc.invalidateQueries({ queryKey: ['ops-rows', 'Auto_Client_Statements'] })
      router.push(`/auto/print/?doc=auto_statement&id=${encodeURIComponent(res.key)}`)
    } catch (err) { toast.error(errorMessage(err, 'Could not make the statement')) } finally { setBusy(false) }
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center gap-2">
        <Link href="/auto/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div>
          <h1 className="font-semibold text-empire-navy">Client statements</h1>
          <p className="text-[11px] text-gray-500">Made for every fleet client at the end of each month. Open one to check, print or send it, then mark it sent: it then also appears in the client's portal.</p>
        </div>
      </div>

      {waiting > 0 && (
        <p className="rounded-lg border border-amber-300 bg-amber-50 px-3 py-2 text-sm text-amber-900">
          {waiting} statement{waiting === 1 ? ' is' : 's are'} ready to send.
        </p>
      )}

      <form onSubmit={makeNow} className="rounded-lg border border-gray-100 bg-white p-3 space-y-2">
        <p className="text-sm font-semibold text-empire-navy">Make a statement now</p>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
          <select value={client} onChange={(e) => setClient(e.target.value)} className="border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white">
            <option value="">Choose a client…</option>
            {clients.filter((c) => c.client_name).map((c) => <option key={c._key} value={c.client_name}>{c.client_name}</option>)}
          </select>
          <input type="month" value={month} onChange={(e) => setMonth(e.target.value)} className="border border-gray-200 rounded-md px-3 py-2.5 text-sm" />
          <button disabled={busy} className="bg-empire-navy text-white text-sm font-semibold rounded-md px-4 py-2.5 disabled:opacity-50">
            {busy ? 'Making…' : 'Open statement'}
          </button>
        </div>
      </form>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the statements.</p>}
      {!isLoading && !isError && list.length === 0 && (
        <p className="rounded-lg border border-gray-100 bg-white p-4 text-sm text-gray-500">No statements yet. They are made at the end of each month.</p>
      )}

      <div className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {list.map((r) => (
          <div key={r._key} className="flex items-center gap-3 px-4 py-3">
            <FileText size={18} className="flex-shrink-0 text-empire-gold-dark" />
            <Link href={`/auto/print/?doc=auto_statement&id=${encodeURIComponent(r.statement_no)}`} className="min-w-0 flex-1">
              <span className="block truncate text-sm font-medium text-empire-navy">{r.client}</span>
              <span className="block truncate text-[11px] text-gray-500">
                {r.statement_no} · {fmtDate(r.month).replace(/^\d+ /, '')} · owed to them {fmtMoney(r.owed_to_client)} · they owe us {fmtMoney(r.loan_balance)}
              </span>
            </Link>
            {r.status === 'Sent'
              ? <span className="flex items-center gap-1 text-[11px] text-green-700"><CheckCircle2 size={14} /> Sent {fmtDate(r.sent_on)}</span>
              : <button onClick={() => markSent(r._key)} className="text-[11px] border border-gray-200 rounded px-2 py-1 text-empire-navy">Mark sent</button>}
            <ChevronRight size={16} className="text-gray-400" />
          </div>
        ))}
      </div>
    </div>
  )
}
