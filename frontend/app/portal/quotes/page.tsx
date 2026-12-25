'use client'
import { useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, CheckCircle2, FileText, Loader2, XCircle } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'

type Quote = { quote_no: string; quote_date?: string; package?: string; sale_type?: string; status: string; valid_until?: string; validity?: string; total_incl_vat?: number; view?: string }

const TONE: Record<string, string> = { Sent: 'bg-amber-100 text-amber-800', Accepted: 'bg-green-100 text-green-800', Rejected: 'bg-gray-100 text-gray-600' }

/* The customer's solar quotations, once sent to them: read each one, then accept it (the sale is made and we call to
   take the deposit and plan the installation) or reject it, saying why. */
export default function PortalQuotes() {
  const qc = useQueryClient()
  const { data = [], isLoading, isError, error } = useQuery({ queryKey: ['portal-quotes'], queryFn: () => api.get<Quote[]>('/portal/quotes').then((r) => r.data), retry: false })
  const [busy, setBusy] = useState('')
  const [rejecting, setRejecting] = useState('')
  const [why, setWhy] = useState('')

  async function decide(q: Quote, decision: 'Accepted' | 'Rejected') {
    if (decision === 'Accepted' && !window.confirm(`Accept quotation ${q.quote_no} for ${fmtMoney(q.total_incl_vat)}?`)) return
    if (decision === 'Rejected' && !why.trim()) { toast.error('Please tell us why, so we can help'); return }
    setBusy(q.quote_no)
    try {
      await api.post(`/portal/quotes/${encodeURIComponent(q.quote_no)}/decision`, { decision, note: decision === 'Rejected' ? why.trim() : '' })
      toast.success(decision === 'Accepted' ? 'Thank you. We will call you to take the deposit and plan the installation.' : 'Thank you. We will be in touch.', { duration: 7000 })
      setRejecting(''); setWhy('')
      await qc.invalidateQueries({ queryKey: ['portal-quotes'] })
      await qc.invalidateQueries({ queryKey: ['portal-me'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not save'))
    } finally { setBusy('') }
  }

  return (
    <div className="space-y-3 pb-6">
      <Link href="/portal/" className="inline-flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Back</Link>
      <h1 className="font-heading text-lg font-semibold text-empire-navy">Your quotations</h1>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">{errorMessage(error, 'Could not open your quotations')}</p>}
      {!isLoading && !isError && data.length === 0 && <p className="text-sm text-gray-500">No quotation has been sent to you yet.</p>}
      <ul className="space-y-2">
        {data.map((q) => {
          const expired = q.status === 'Sent' && q.validity === 'Expired'
          return (
            <li key={q.quote_no} className="rounded-lg border border-gray-200 bg-white p-3 space-y-2">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <div className="font-semibold text-empire-navy">{q.quote_no}{q.package ? ` · ${q.package}` : ''}</div>
                  <div className="text-xs text-gray-500">{[q.quote_date && fmtDate(q.quote_date), q.sale_type, q.valid_until && `valid until ${fmtDate(q.valid_until)}`].filter(Boolean).join(' · ')}</div>
                </div>
                <span className={`shrink-0 rounded-full px-2 py-0.5 text-[11px] font-medium ${expired ? 'bg-red-100 text-red-700' : TONE[q.status] || 'bg-gray-100 text-gray-600'}`}>{expired ? 'Expired' : q.status === 'Sent' ? 'Waiting for you' : q.status}</span>
              </div>
              <div className="text-sm font-semibold text-empire-navy">{fmtMoney(q.total_incl_vat)} <span className="font-normal text-xs text-gray-500">incl. VAT</span></div>
              {q.view && <a href={q.view} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 text-sm text-empire-navy underline"><FileText size={15} /> Read the quotation</a>}
              {expired && <p className="text-xs text-red-700">This quotation has expired. Message us for a new one: prices may have changed.</p>}
              {q.status === 'Sent' && !expired && (
                rejecting === q.quote_no ? (
                  <div className="space-y-2">
                    <textarea rows={2} value={why} onChange={(e) => setWhy(e.target.value)} placeholder="Why? e.g. the price, the size of the system, the timing"
                      className="w-full rounded-md border border-gray-200 px-3 py-2 text-sm" />
                    <div className="flex gap-2">
                      <button onClick={() => { setRejecting(''); setWhy('') }} className="flex-1 rounded-md border border-gray-300 py-2.5 text-sm">Back</button>
                      <button onClick={() => decide(q, 'Rejected')} disabled={!!busy} className="flex-1 rounded-md border border-red-200 py-2.5 text-sm text-red-700">
                        {busy === q.quote_no ? 'Saving…' : 'Reject the quotation'}
                      </button>
                    </div>
                  </div>
                ) : (
                  <div className="flex gap-2">
                    <button onClick={() => setRejecting(q.quote_no)} disabled={!!busy} className="flex-1 inline-flex items-center justify-center gap-1 rounded-md border border-gray-300 py-2.5 text-sm text-gray-700">
                      <XCircle size={16} /> Reject
                    </button>
                    <button onClick={() => decide(q, 'Accepted')} disabled={!!busy} className="flex-1 btn-gold inline-flex items-center justify-center gap-1 py-2.5 text-sm">
                      {busy === q.quote_no ? <Loader2 size={16} className="animate-spin" /> : <CheckCircle2 size={16} />} Accept
                    </button>
                  </div>
                )
              )}
            </li>
          )
        })}
      </ul>
    </div>
  )
}
