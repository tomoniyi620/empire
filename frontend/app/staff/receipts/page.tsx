'use client'
import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { ArrowLeft, ChevronRight, Receipt, Search } from 'lucide-react'
import { errorMessage, fmtDate, fmtMoney, getMeta, getRows, paymentConfirmed, updateRow, type OpsRow } from '@/lib/ops'

/**
 * Receipts: one for every payment received (Payments tab). Open one to print, save as PDF
 * or send it to the customer. A payment gets its receipt only once its status is Confirmed: a new payment starts as
 * Pending, and the toggle here (or the payment status in the Payments tab) confirms it.
 */
export default function ReceiptsPage() {
  const { data: rows = [], isLoading, isError } = useQuery({ queryKey: ['ops-rows', 'Payments'], queryFn: () => getRows('Payments') })
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const canEdit = !!meta?.sheets.some((s) => s.name === 'Payments' && s.canEdit)
  const qc = useQueryClient()
  const [busy, setBusy] = useState('')
  const [q, setQ] = useState('')

  async function toggle(p: OpsRow) {
    const next = paymentConfirmed(p) ? 'Pending' : 'Confirmed'
    if (next === 'Pending' && !window.confirm(`Set ${p.payment_id} back to Pending? Its receipt will not be available until it is confirmed again.`)) return
    setBusy(p._key)
    try {
      await updateRow('Payments', p._key, { payment_status: next })
      await qc.invalidateQueries({ queryKey: ['ops-rows', 'Payments'] })
      toast.success(next === 'Confirmed' ? `${p.payment_id} confirmed: its receipt is ready` : `${p.payment_id} set to Pending`)
    } catch (e) {
      toast.error(errorMessage(e))
    } finally { setBusy('') }
  }

  const list = useMemo(() => {
    const t = q.trim().toLowerCase()
    return rows
      .filter((p) => p.payment_id)
      .filter((p) => !t || [p.payment_id, p.reference_receipt_no, p.customer, p.sale_id, p.invoice_no]
        .some((v) => String(v ?? '').toLowerCase().includes(t)))
      .sort((a, b) => String(b.date ?? '').localeCompare(String(a.date ?? '')) || b._row - a._row)
  }, [rows, q])

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href="/staff/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div>
          <h1 className="font-semibold text-empire-navy">Receipts</h1>
          <p className="text-[11px] text-gray-500">One for each confirmed payment. Use the switch to confirm a payment once the money is in.</p>
        </div>
      </div>

      <label className="relative block">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search customer, receipt, sale or invoice"
          className="w-full rounded-md border border-gray-200 bg-white py-2.5 pl-9 pr-3 text-sm focus:border-empire-gold focus:outline-none" />
      </label>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load payments. You may not have access to the Payments tab.</p>}
      {!isLoading && !isError && list.length === 0 && (
        <p className="rounded-lg border border-gray-100 bg-white p-4 text-sm text-gray-500">
          {q ? 'No receipts match your search.' : 'No payments yet. When a payment is saved in the Payments tab, its receipt appears here.'}
        </p>
      )}

      <div className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {list.map((p) => {
          const no = p.reference_receipt_no ? String(p.reference_receipt_no) : `RCT-${String(p.payment_id).slice(4)}`
          const ok = paymentConfirmed(p)
          const info = (
            <span className="min-w-0 flex-1">
              <span className="block truncate text-sm font-medium text-empire-navy">{p.customer || p.sale_id}</span>
              <span className="block text-[11px] text-gray-500">
                {ok ? no : p.payment_id} · {fmtDate(p.date)} · {p.payment_type || 'Payment'}{p.sale_id ? ` · ${p.sale_id}` : ''}
              </span>
              {!ok && <span className="block text-[11px] text-amber-700">Not confirmed yet: no receipt until it is confirmed</span>}
            </span>
          )
          return (
            <div key={p._key} className="flex items-center gap-3 px-4 py-3">
              {ok ? (
                <Link href={`/staff/print/?doc=receipt&id=${encodeURIComponent(p.payment_id)}`} className="flex min-w-0 flex-1 items-center gap-3">
                  <Receipt size={18} className="flex-shrink-0 text-empire-gold-dark" />
                  {info}
                  <span className="text-sm font-semibold text-empire-navy">{fmtMoney(p.amount)}</span>
                  <ChevronRight size={16} className="text-gray-400" />
                </Link>
              ) : (
                <div className="flex min-w-0 flex-1 items-center gap-3">
                  <Receipt size={18} className="flex-shrink-0 text-gray-300" />
                  {info}
                  <span className="text-sm font-semibold text-gray-500">{fmtMoney(p.amount)}</span>
                </div>
              )}
              {canEdit ? (
                <button type="button" role="switch" aria-checked={ok} disabled={busy === p._key} onClick={() => toggle(p)}
                  title={ok ? 'Confirmed: tap to set back to Pending' : 'Pending: tap to confirm the payment'}
                  className="flex shrink-0 flex-col items-center gap-0.5 disabled:opacity-50">
                  <span className={`relative inline-flex h-5 w-9 rounded-full transition-colors ${ok ? 'bg-green-600' : 'bg-gray-300'}`}>
                    <span className={`absolute top-0.5 h-4 w-4 rounded-full bg-white shadow transition-all ${ok ? 'left-[18px]' : 'left-0.5'}`} />
                  </span>
                  <span className={`text-[10px] ${ok ? 'text-green-700' : 'text-gray-500'}`}>{ok ? 'Confirmed' : 'Pending'}</span>
                </button>
              ) : (
                <span className={`shrink-0 rounded-full border px-2 py-0.5 text-[10px] ${ok ? 'border-green-200 bg-green-50 text-green-700' : 'border-amber-200 bg-amber-50 text-amber-700'}`}>{ok ? 'Confirmed' : 'Pending'}</span>
              )}
            </div>
          )
        })}
      </div>
    </div>
  )
}
