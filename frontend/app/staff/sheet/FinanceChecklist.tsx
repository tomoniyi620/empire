'use client'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, Circle } from 'lucide-react'
import api from '@/lib/api'

type Readiness = {
  ready: boolean; missing: string[]; done: string[]; verifiedBy: string[]; approved: boolean
  canRecordStandingOrder?: boolean; standingOrder?: { details: string; verified: boolean }
}

/**
 * A finance customer's checklist before the manager's approval: the customer's application and both guarantors' forms
 * verified, the standing order, each guarantor's post-dated cheques and balance, and the 60% deposit confirmed.
 * Finance records and verifies the standing order here (Customers is otherwise Sales' tab).
 */
export default function FinanceChecklist({ customer }: { customer: string }) {
  const qc = useQueryClient()
  const { data } = useQuery({ queryKey: ['finance-readiness', customer], queryFn: () => api.get<Readiness>('/finance/readiness', { params: { customer } }).then((r) => r.data),
    enabled: !!customer, staleTime: 15_000 })
  const [details, setDetails] = useState('')
  const [verified, setVerified] = useState(false)
  const [busy, setBusy] = useState(false)
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null)
  useEffect(() => {
    if (data?.standingOrder) { setDetails(data.standingOrder.details); setVerified(data.standingOrder.verified) }
  }, [data?.standingOrder?.details, data?.standingOrder?.verified])
  if (!data) return null

  async function save() {
    setBusy(true); setMsg(null)
    try {
      const r = await api.post<Readiness>('/finance/standing-order', { customer, details, verified })
      qc.setQueryData(['finance-readiness', customer], r.data)
      qc.invalidateQueries({ queryKey: ['ops-rows', 'Customers'] })
      setMsg({ ok: true, text: verified ? 'Standing order saved as verified.' : 'Standing order saved (not verified yet).' })
    } catch (e: unknown) {
      const m = (e as { response?: { data?: { message?: string } } })?.response?.data?.message
      setMsg({ ok: false, text: m || 'Could not save the standing order' })
    } finally { setBusy(false) }
  }

  const changed = !!data.standingOrder && (details.trim() !== data.standingOrder.details || verified !== data.standingOrder.verified)
  return (
    <div className="rounded-md border border-gray-200 bg-white px-3 py-2.5 space-y-1.5">
      <div className="text-sm font-medium text-empire-navy">
        Finance checklist {data.approved ? '· approved' : data.ready ? '· ready for the manager\u2019s approval' : `· ${data.missing.length} to do`}
      </div>
      {data.done.map((d) => <p key={d} className="flex gap-1.5 text-xs text-green-800"><CheckCircle2 size={14} className="mt-px shrink-0" /> {d}</p>)}
      {data.missing.map((m) => <p key={m} className="flex gap-1.5 text-xs text-gray-700"><Circle size={14} className="mt-px shrink-0 text-gray-400" /> {m.charAt(0).toUpperCase() + m.slice(1)}</p>)}
      {data.verifiedBy.length > 0 && <p className="text-[11px] text-gray-500">Verified by {data.verifiedBy.join(', ')}: the manager&apos;s approval must come from someone else.</p>}
      {data.canRecordStandingOrder && !data.approved && (
        <div className="border-t border-gray-100 pt-2 mt-1 space-y-1.5">
          <label className="block text-xs font-medium text-gray-700">Standing order (bank, amount, day of month, reference)</label>
          <input value={details} onChange={(e) => setDetails(e.target.value)} maxLength={300}
            placeholder="e.g. Bank name, ₦ amount monthly on the 1st, ref ..." className="w-full rounded border border-gray-300 px-2 py-1 text-sm" />
          <label className="flex items-center gap-1.5 text-xs text-gray-700">
            <input type="checkbox" checked={verified} onChange={(e) => setVerified(e.target.checked)} />
            Confirmed with the customer&apos;s bank that the standing order is set up
          </label>
          <div className="flex items-center gap-2">
            <button type="button" onClick={save} disabled={busy || !changed || (verified && !details.trim())}
              className="rounded bg-empire-navy px-2.5 py-1 text-xs font-medium text-white disabled:opacity-40">
              {busy ? 'Saving…' : 'Save standing order'}
            </button>
            {msg && <span className={`text-xs ${msg.ok ? 'text-green-700' : 'text-red-700'}`}>{msg.text}</span>}
          </div>
        </div>
      )}
    </div>
  )
}
