'use client'
import { useRef, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CheckCircle2, Clock, FileText, Trash2, Upload } from 'lucide-react'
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
  const fileRef = useRef<HTMLInputElement>(null)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    if (!file) { toast.error('Choose the receipt (photo or PDF)'); return }
    if (!f.amount) { toast.error('Type the amount you paid'); return }
    setBusy(true)
    try {
      await sendProof(file, f)
      toast.success('Sent. We will confirm it once it reaches our account.')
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
        <form onSubmit={submit} className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
          <button type="button" onClick={() => fileRef.current?.click()}
            className="w-full border-2 border-dashed border-gray-200 rounded-lg py-5 flex flex-col items-center gap-1 text-sm text-gray-600 hover:border-empire-gold">
            <Upload size={22} className="text-empire-gold" />
            {file ? <span className="text-empire-navy font-medium break-all px-2">{file.name}</span> : 'Take a photo or choose the receipt'}
            <span className="text-[11px] text-gray-400">PDF, JPG or PNG, up to 10 MB</span>
          </button>
          <input ref={fileRef} type="file" accept="application/pdf,image/*" className="hidden"
            onChange={(e) => setFile(e.target.files?.[0] || null)} />
          <div className="grid grid-cols-2 gap-3">
            <label className="text-xs text-gray-600">Amount paid (₦)
              <input inputMode="decimal" value={f.amount} onChange={(e) => setF({ ...f, amount: e.target.value })} className={field} placeholder="e.g. 500000" required />
            </label>
            <label className="text-xs text-gray-600">Date paid
              <input type="date" value={f.date} max={today()} onChange={(e) => setF({ ...f, date: e.target.value })} className={field} />
            </label>
          </div>
          <label className="block text-xs text-gray-600">Transaction ID or reference (optional)
            <input value={f.reference} onChange={(e) => setF({ ...f, reference: e.target.value })} className={field} />
          </label>
          <label className="block text-xs text-gray-600">Note (optional)
            <input value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} className={field} placeholder="e.g. second instalment, balance, car repayment for June" />
          </label>
          <button type="submit" disabled={busy} className="btn-gold w-full py-2.5 text-sm">{busy ? 'Sending…' : 'Send proof of payment'}</button>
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
                  <div className={`text-[11px] flex items-center gap-1 ${p.status === 'Confirmed' ? 'text-green-700' : 'text-gray-500'}`}>
                    {p.status === 'Confirmed' ? <CheckCircle2 size={12} /> : <Clock size={12} />}
                    {p.status}{p.reference ? ` · ref ${p.reference}` : ''}
                  </div>
                </button>
                {p.status !== 'Confirmed' && (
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
