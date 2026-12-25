'use client'
import { useRef, useState } from 'react'
import MoneyInput from '@/components/MoneyInput'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, FileText, Trash2, Upload } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'
import { getAuthUser } from '@/lib/auth'
import {
  BUSINESS_LABEL, CLAIM_STATUS, decideClaim, getClaims, openClaim, submitClaim, withdrawClaim, type Claim,
} from '@/lib/paydocs'
import { confirmDelete } from '@/lib/confirm'

const today = () => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10) }
const TONE: Record<string, string> = {
  SUBMITTED: 'bg-amber-50 text-amber-700', APPROVED: 'bg-blue-50 text-blue-700', REJECTED: 'bg-red-50 text-red-700', PAID: 'bg-green-50 text-green-700',
}

/**
 * Expense claims: an employee who paid for something for the company out of their own pocket uploads the receipt;
 * Finance (Automobile staff for the Automobile business) or an admin approves it and records the pay-back.
 */
export default function Claims({ base }: { base: '/staff' | '/auto' }) {
  const qc = useQueryClient()
  const { data, isLoading, isError } = useQuery({ queryKey: ['claims'], queryFn: getClaims })
  const [tab, setTab] = useState<'mine' | 'review'>('mine')
  const [file, setFile] = useState<File | null>(null)
  const [f, setF] = useState({ business: '', amount: '', date: today(), vendor: '', description: '', reference: '' })
  const [busy, setBusy] = useState(false)
  const fileRef = useRef<HTMLInputElement>(null)

  const businesses = data?.businesses || []
  const business = f.business || (base === '/auto' && businesses.includes('AUTOMOBILE') ? 'AUTOMOBILE' : businesses[0] || '')
  const refresh = () => qc.invalidateQueries({ queryKey: ['claims'] })

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    if (!file) { toast.error('Choose the receipt (photo or PDF)'); return }
    setBusy(true)
    try {
      await submitClaim(file, { ...f, business })
      toast.success('Claim sent for approval')
      setFile(null)
      setF({ business: f.business, amount: '', date: today(), vendor: '', description: '', reference: '' })
      if (fileRef.current) fileRef.current.value = ''
      refresh()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not send the claim'))
    } finally {
      setBusy(false)
    }
  }

  async function decide(c: Claim, action: 'approve' | 'reject' | 'paid') {
    let body: Parameters<typeof decideClaim>[1] = { action }
    if (action === 'reject') {
      const note = window.prompt(`Why is ${c.employee}'s claim not approved?`)
      if (!note) return
      body.note = note
    }
    if (action === 'paid') {
      const ref = window.prompt(`Paid ${fmtMoney(c.amount)} back to ${c.employee}. Transfer reference (optional):`, '')
      if (ref === null) return
      body = { ...body, paidRef: ref, paidOn: today() }
    }
    try {
      await decideClaim(c.id, body)
      toast.success(action === 'approve' ? 'Approved' : action === 'reject' ? 'Not approved' : 'Marked as paid back')
      refresh()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save'))
    }
  }

  const superAdmin = getAuthUser()?.role === 'SUPER_ADMIN'
  async function withdraw(c: Claim, asSuperAdmin = false) {
    if (!(await confirmDelete(asSuperAdmin ? 'Delete this claim for good? It is recorded in the audit log.' : 'Withdraw this claim?', asSuperAdmin ? {} : { title: 'Withdraw claim', yes: 'Withdraw' }))) return
    try {
      await withdrawClaim(c.id)
      refresh()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not withdraw'))
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white'
  const list = tab === 'mine' ? data?.mine || [] : data?.review || []

  return (
    <div className="space-y-4">
      <div className="flex items-center gap-2">
        <Link href={`${base}/tabs/`} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div>
                    <h1 className="font-heading text-lg font-semibold text-empire-navy">Expense claims</h1>
          <p className="text-[11px] text-gray-500">Paid for something for the company yourself? Upload the receipt to be paid back.</p>
        </div>
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load claims.</p>}

      {data?.reviewer && (
        <div className="flex gap-1 bg-gray-100 rounded-lg p-1 w-fit">
          {(['mine', 'review'] as const).map((t) => (
            <button key={t} onClick={() => setTab(t)}
              className={`px-4 py-1.5 rounded-md text-sm ${tab === t ? 'bg-white shadow-sm text-empire-navy font-medium' : 'text-gray-500'}`}>
              {t === 'mine' ? 'My claims' : `To approve and pay${data.waiting ? ` (${data.waiting})` : ''}`}
            </button>
          ))}
        </div>
      )}

      {tab === 'mine' && data && businesses.length > 0 && (
        <form onSubmit={submit} className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
          <h2 className="text-sm font-semibold text-empire-navy">New claim</h2>
          <button type="button" onClick={() => fileRef.current?.click()}
            className="w-full border-2 border-dashed border-gray-200 rounded-lg py-4 flex flex-col items-center gap-1 text-sm text-gray-600 hover:border-empire-gold">
            <Upload size={20} className="text-empire-gold" />
            {file ? <span className="text-empire-navy font-medium break-all px-2">{file.name}</span> : 'Take a photo or choose the receipt'}
          </button>
          <input ref={fileRef} type="file" accept="application/pdf,image/*" className="hidden" onChange={(e) => setFile(e.target.files?.[0] || null)} />
          <div className="grid grid-cols-2 gap-3">
            <label className="text-xs text-gray-600">Amount (₦)
              <MoneyInput required value={f.amount} onChange={(v) => setF({ ...f, amount: v })} className={field} />
            </label>
            <label className="text-xs text-gray-600">Date paid
              <input type="date" value={f.date} max={today()} onChange={(e) => setF({ ...f, date: e.target.value })} className={field} />
            </label>
            <label className="text-xs text-gray-600">Paid to (shop or person)
              <input value={f.vendor} onChange={(e) => setF({ ...f, vendor: e.target.value })} className={field} />
            </label>
            {businesses.length > 1 ? (
              <label className="text-xs text-gray-600">For
                <select value={business} onChange={(e) => setF({ ...f, business: e.target.value })} className={field}>
                  {businesses.map((b) => <option key={b} value={b}>{BUSINESS_LABEL[b]}</option>)}
                </select>
              </label>
            ) : (
              <label className="text-xs text-gray-600">Receipt no. (optional)
                <input value={f.reference} onChange={(e) => setF({ ...f, reference: e.target.value })} className={field} />
              </label>
            )}
          </div>
          <label className="block text-xs text-gray-600">What it was for
            <input required value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} className={field}
              placeholder="e.g. fuel for site visit to Asokoro, WO-0012" />
          </label>
          <button type="submit" disabled={busy} className="btn-gold w-full py-2.5 text-sm">{busy ? 'Sending…' : 'Send claim'}</button>
        </form>
      )}

      {data && list.length === 0 && (
        <p className="text-sm text-gray-500">{tab === 'mine' ? 'No claims yet.' : 'Nothing to approve.'}</p>
      )}
      {list.length > 0 && (
        <ul className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
          {list.map((c) => (
            <li key={c.id} className="px-3 py-2.5 space-y-1.5">
              <div className="flex items-start justify-between gap-2">
                <button onClick={() => openClaim(c).catch((e) => toast.error(errorMessage(e, 'Could not open')))} className="text-left min-w-0">
                  <div className="text-sm text-empire-navy flex items-center gap-1.5">
                    <FileText size={14} className="text-gray-400 shrink-0" />
                    <b>{fmtMoney(c.amount)}</b>{c.vendor ? ` · ${c.vendor}` : ''}
                  </div>
                  <div className="text-[12px] text-gray-600">{c.description}</div>
                  <div className="text-[11px] text-gray-500">
                    {tab === 'review' && `${c.employee} · `}{BUSINESS_LABEL[c.business]} · {fmtDate(c.date || c.uploadedAt)}
                    {c.status === 'PAID' && ` · paid ${fmtDate(c.paidOn)}${c.paidRef ? ` ref ${c.paidRef}` : ''}`}
                    {c.decisionNote && ` · “${c.decisionNote}”`}
                  </div>
                </button>
                <span className={`shrink-0 text-[11px] rounded-full px-2 py-0.5 ${TONE[c.status]}`}>{CLAIM_STATUS[c.status]}</span>
              </div>
              <div className="flex gap-1.5 justify-end">
                {tab === 'mine' && (c.status === 'SUBMITTED' || c.status === 'REJECTED') && (
                  <button onClick={() => withdraw(c)} className="text-xs border border-gray-200 rounded px-2 py-1 flex items-center gap-1"><Trash2 size={12} /> Withdraw</button>
                )}
                {tab === 'review' && c.canReview && (
                  <>
                    {(c.status === 'SUBMITTED' || c.status === 'REJECTED') && <button onClick={() => decide(c, 'approve')} className="text-xs border border-gray-200 rounded px-2 py-1">Approve</button>}
                    {c.status !== 'PAID' && c.status !== 'REJECTED' && <button onClick={() => decide(c, 'reject')} className="text-xs border border-gray-200 rounded px-2 py-1">Not approved</button>}
                    {c.status === 'APPROVED' && <button onClick={() => decide(c, 'paid')} className="text-xs btn-gold px-2 py-1">Mark paid back</button>}
                  </>
                )}
                {superAdmin && !(tab === 'mine' && (c.status === 'SUBMITTED' || c.status === 'REJECTED')) && (
                  <button onClick={() => withdraw(c, true)} className="text-xs border border-red-200 text-red-700 rounded px-2 py-1 flex items-center gap-1"><Trash2 size={12} /> Delete</button>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
      {tab === 'review' && (
        <p className="text-[11px] text-gray-500">
          Claims are also in <Link href={`${base}/payment-documents/`} className="underline">Payment documents</Link> (filter: Expense claims),
          where you can match each one to its Expenses record.
        </p>
      )}
    </div>
  )
}
