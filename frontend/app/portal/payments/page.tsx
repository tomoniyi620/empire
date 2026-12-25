'use client'
import { useRef, useState } from 'react'
import MoneyInput from '@/components/MoneyInput'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, ArrowLeft, CheckCircle2, Clock, FileText, Trash2, Upload } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'
import { getProofs, openProof, sendProof, withdrawProof } from '@/lib/portal'
import { confirmDelete } from '@/lib/confirm'

const today = () => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10) }

/* Customers, car buyers, car owners and fleet operators send their transfer receipt or teller; Finance checks it
   against the payment and confirms it. */
export default function PortalPayments() {
  const qc = useQueryClient()
  const { data, isLoading, isError } = useQuery({ queryKey: ['portal-proofs'], queryFn: getProofs, retry: false })
  const [file, setFile] = useState<File | null>(null)
  const [f, setF] = useState({ amount: '', date: today(), reference: '', note: '' })
  const [busy, setBusy] = useState(false)
  // more proof for a payment we could not confirm (e.g. a bank statement): it goes back to Finance for another look
  const [more, setMore] = useState<any | null>(null)
  const formRef = useRef<HTMLFormElement>(null)
  const fileRef = useRef<HTMLInputElement>(null)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    if (!file) { toast.error('Choose the receipt (photo or PDF)'); return }
    if (!f.amount && !more) { toast.error('Type the amount you paid'); return }
    if (more && !f.note.trim()) { toast.error('Tell us what this shows, e.g. my bank statement with the transfer'); return }
    setBusy(true)
    try {
      await sendProof(file, more ? { ...f, amount: '', date: '', forProof: String(more.id) } : f)
      toast.success(more ? 'Sent. Finance will look at your payment again.' : 'Sent. We will confirm it once it reaches our account.')
      setMore(null)
      setFile(null)
      setF({ amount: '', date: today(), reference: '', note: '' })
      if (fileRef.current) fileRef.current.value = ''
      qc.invalidateQueries({ queryKey: ['portal-proofs'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not send'))
    } finally {
      setBusy(false)
    }
  }

  async function withdraw(id: number) {
    if (!(await confirmDelete('Remove this proof of payment? Send it again if you made a mistake.', { yes: 'Remove' }))) return
    try {
      await withdrawProof(id)
      qc.invalidateQueries({ queryKey: ['portal-proofs'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not remove'))
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white'
  const proofs = data?.proofs || []

  return (
    <div className="space-y-4">
      <div className="flex items-center gap-2">
        <Link href="/portal/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div>
          <h1 className="font-heading text-lg font-semibold text-empire-navy">Proof of payment</h1>
          <p className="text-[11px] text-gray-500">Send your transfer receipt, teller or POS slip after you pay.</p>
        </div>
      </div>

      {isError && <p className="text-sm text-red-600">This portal does not send payments.</p>}

      {!isError && (
        <form ref={formRef} onSubmit={submit} className={`bg-white rounded-lg border p-3 space-y-3 ${more ? 'border-amber-300' : 'border-gray-100'}`}>
          {more && (
            <div className="text-xs bg-amber-50 text-amber-900 rounded p-2 space-y-1">
              <p><b>More proof for your payment of {more.amount != null ? fmtMoney(more.amount) : '—'}</b>{more.date ? ` on ${fmtDate(more.date)}` : ''}.</p>
              {more.reason && <p>Why it was not accepted: {more.reason}</p>}
              <p>Send your bank statement page showing the transfer, or the bank&apos;s own receipt, and say what it shows.</p>
              <button type="button" onClick={() => setMore(null)} className="underline">Cancel</button>
            </div>
          )}
          <button type="button" onClick={() => fileRef.current?.click()}
            className="w-full border-2 border-dashed border-gray-200 rounded-lg py-5 flex flex-col items-center gap-1 text-sm text-gray-600 hover:border-empire-gold">
            <Upload size={22} className="text-empire-gold" />
            {file ? <span className="text-empire-navy font-medium break-all px-2">{file.name}</span> : 'Take a photo or choose the receipt'}
            <span className="text-[11px] text-gray-400">PDF, JPG or PNG, up to 10 MB</span>
          </button>
          <input ref={fileRef} type="file" accept="application/pdf,image/*" className="hidden"
            onChange={(e) => setFile(e.target.files?.[0] || null)} />
          {!more && <div className="grid grid-cols-2 gap-3">
            <label className="text-xs text-gray-600">Amount paid (₦)
              <MoneyInput required value={f.amount} onChange={(v) => setF({ ...f, amount: v })} className={field} placeholder="e.g. 500,000" />
            </label>
            <label className="text-xs text-gray-600">Date paid
              <input type="date" value={f.date} max={today()} onChange={(e) => setF({ ...f, date: e.target.value })} className={field} />
            </label>
          </div>}
          <label className="block text-xs text-gray-600">Transaction ID or reference (optional)
            <input value={f.reference} onChange={(e) => setF({ ...f, reference: e.target.value })} className={field} />
          </label>
          <label className="block text-xs text-gray-600">{more ? 'What does this show?' : 'Note (optional)'}
            <input value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} className={field} placeholder="e.g. second instalment, balance, car repayment for June" />
          </label>
          <button type="submit" disabled={busy} className="btn-gold w-full py-2.5 text-sm">{busy ? 'Sending…' : more ? 'Send more proof' : 'Send proof of payment'}</button>
        </form>
      )}

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {proofs.length > 0 && (
        <section>
          <h2 className="text-sm font-semibold text-empire-navy mb-2">Sent</h2>
          <ul className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
            {proofs.map((p) => (
              <li key={p.id} className="px-3 py-2.5 flex items-start justify-between gap-2">
                <button onClick={() => openProof(p.id).catch((e) => toast.error(errorMessage(e, 'Could not open')))} className="text-left min-w-0">
                  <div className="text-sm text-empire-navy flex items-center gap-1.5">
                    <FileText size={14} className="text-gray-400 shrink-0" />
                    {p.amount != null ? fmtMoney(p.amount) : '—'} · {p.date ? fmtDate(p.date) : fmtDate(p.uploadedAt)}
                  </div>
                  <div className={`text-[11px] flex items-center gap-1 ${p.status === 'Confirmed' ? 'text-green-700' : p.canSendMore ? 'text-red-700' : 'text-gray-500'}`}>
                    {p.status === 'Confirmed' ? <CheckCircle2 size={12} /> : p.canSendMore ? <AlertTriangle size={12} /> : <Clock size={12} />}
                    {p.status}{p.reference ? ` · ref ${p.reference}` : ''}
                  </div>
                  {p.reason && <div className="text-[11px] text-red-700 mt-0.5">Reason: {p.reason}</div>}
                </button>
                {p.canSendMore && (
                  <button onClick={() => { setMore(p); setF({ amount: '', date: today(), reference: '', note: '' }); formRef.current?.scrollIntoView({ behavior: 'smooth' }) }}
                    className="shrink-0 text-xs bg-empire-navy text-white rounded px-2 py-1">Send more proof</button>
                )}
                {p.status !== 'Confirmed' && !p.canSendMore && (
                  <button onClick={() => withdraw(p.id)} aria-label="Remove" className="p-1 text-gray-400 hover:text-red-600"><Trash2 size={16} /></button>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}
