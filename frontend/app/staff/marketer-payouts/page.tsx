'use client'
// Marketers owed money (commission, override and bonuses): pay each one and upload the transfer receipt, which the
// marketer then sees in their portal. Admins also award bonuses here (e.g. ₦10,000 to every eligible marketer).
import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { Gift, Upload } from 'lucide-react'
import api from '@/lib/api'
import BackButton from '@/components/BackButton'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'

type Row = { payment_no: string; payment_for: string; date_due: string; amount_due: number; amount_paid: number; still_due: number; sale_id: string; notes: string; payout_status: string; proof: boolean }
type Marketer = { marketer_id: string; name: string; type: string; phone: string; bank_name: string; account_name: string; account_no: string; balance_owed: number; bonus_owed: number; rows: Row[] }
type Data = { marketers: Marketer[]; total: number; bonusTotal: number; canPay: boolean; canAward: boolean }

const today = () => new Date(Date.now() + 3600_000).toISOString().slice(0, 10)

export default function MarketerPayoutsPage() {
  const q = useQuery({ queryKey: ['marketer-payouts'], queryFn: async () => (await api.get<Data>('/ops/marketer-payouts')).data })
  const [type, setType] = useState<'all' | 'Freelance' | 'Paid (on salary)'>('all')
  if (q.isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (q.isError || !q.data) return <p className="text-sm text-gray-600">{errorMessage(q.error, 'You cannot open marketer payouts.')}</p>
  const d = q.data
  const list = d.marketers.filter((m) => type === 'all' || m.type === type)
  return (
    <div className="max-w-4xl mx-auto space-y-5">
      <BackButton fallback="/staff/tabs/" />
      <div>
        <h1 className="text-xl font-semibold text-empire-navy">Marketers owed money</h1>
        <p className="text-sm text-gray-600">Commission, override and bonuses still to pay. Pay each one by transfer, then tap <b>Paid + proof</b> and upload the receipt: the marketer sees it in their portal and is told.</p>
      </div>
      <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
        <Tile label="Owed to marketers" value={fmtMoney(d.total)} />
        <Tile label="Of which bonuses" value={fmtMoney(d.bonusTotal)} />
        <Tile label="Marketers owed" value={String(d.marketers.length)} />
      </div>

      {d.canAward && <AwardBonus />}

      <div className="flex flex-wrap gap-2 text-sm">
        {(['all', 'Freelance', 'Paid (on salary)'] as const).map((t) => (
          <button key={t} onClick={() => setType(t)} className={`rounded-full border px-3 py-1 ${type === t ? 'bg-empire-navy text-white border-empire-navy' : ''}`}>
            {t === 'all' ? 'All marketers' : t === 'Freelance' ? 'Freelance' : 'Paid (on salary)'} ({d.marketers.filter((m) => t === 'all' || m.type === t).length})
          </button>
        ))}
      </div>

      {list.length === 0 && <p className="text-sm text-gray-500">Nobody is owed money.</p>}
      {list.map((m) => <MarketerCard key={m.name} m={m} canPay={d.canPay} />)}
    </div>
  )
}

function Tile({ label, value }: { label: string; value: string }) {
  return <div className="bg-white rounded-lg border p-3"><div className="text-xs text-gray-500">{label}</div><div className="text-lg font-semibold text-empire-navy">{value}</div></div>
}

function MarketerCard({ m, canPay }: { m: Marketer; canPay: boolean }) {
  return (
    <section className="bg-white rounded-lg border p-3 space-y-2">
      <div className="flex flex-wrap justify-between gap-2">
        <div className="min-w-0">
          <div className="font-medium text-empire-navy">{m.name} <span className="text-xs text-gray-500">{m.marketer_id}</span></div>
          <div className="text-xs text-gray-500">
            <span className={`mr-1 rounded-full border px-2 py-0.5 ${m.type === 'Freelance' ? 'bg-amber-50 border-amber-200 text-amber-800' : 'bg-blue-50 border-blue-200 text-blue-800'}`}>{m.type}</span>
            {m.bank_name || m.account_no ? `${m.bank_name} · ${m.account_no} · ${m.account_name}` : <span className="text-red-600">No bank details</span>}
            {m.phone ? ` · ${m.phone}` : ''}
          </div>
        </div>
        <div className="text-right">
          <div className="text-xs text-gray-500">Owed</div>
          <div className="font-semibold text-empire-navy">{fmtMoney(m.balance_owed)}</div>
        </div>
      </div>
      {m.rows.length === 0 && <p className="text-xs text-amber-700">Owed on the books but no payment due row yet (the app adds them as customers pay).</p>}
      <ul className="divide-y">
        {m.rows.map((r) => <PayRow key={r.payment_no} r={r} canPay={canPay} />)}
      </ul>
    </section>
  )
}

function PayRow({ r, canPay }: { r: Row; canPay: boolean }) {
  const qc = useQueryClient()
  const [open, setOpen] = useState(false)
  const [file, setFile] = useState<File | null>(null)
  const [amount, setAmount] = useState(String(r.still_due))
  const [date, setDate] = useState(today())
  const [ref, setRef] = useState('')
  const [busy, setBusy] = useState(false)

  async function pay() {
    if (!file) return toast.error('Choose the transfer receipt (photo or PDF)')
    const amt = Number(amount)
    if (!(amt > 0)) return toast.error('Give the amount paid')
    setBusy(true)
    try {
      const fd = new FormData()
      fd.append('file', file)
      fd.append('business', 'SOLAR')
      const doc = (await api.post('/payment-docs', fd, { headers: { 'Content-Type': 'multipart/form-data' } })).data
      await api.put(`/ops/sheets/Referral_Payments/${r.payment_no}`, {
        amount_paid: Number(r.amount_paid || 0) + amt, date_paid: date, payment_method: 'Bank transfer', ...(ref ? { reference: ref } : {}),
      })
      await api.post(`/payment-docs/${doc.id}/link`, { sheet: 'Referral_Payments', key: r.payment_no, fill: true })
      toast.success('Paid, and the receipt is in their portal')
      setOpen(false)
      qc.invalidateQueries({ queryKey: ['marketer-payouts'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not record the payment'))
    } finally { setBusy(false) }
  }

  const what = r.payment_for === 'Bonus' ? (r.notes.replace(/^Bonus:\s*/, '') || 'Bonus') : r.payment_for === 'Override' ? `Override on ${r.sale_id}` : `Commission${r.sale_id ? ` on ${r.sale_id}` : ''}`
  return (
    <li className="py-2 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="min-w-0">
          <div className="text-gray-800">{r.payment_for === 'Bonus' && <Gift size={14} className="inline mr-1 text-empire-gold-dark" />}{what}</div>
          <div className="text-xs text-gray-500">{r.payment_no} · due {fmtDate(r.date_due)} · {r.payout_status || 'Due'}</div>
        </div>
        <div className="flex items-center gap-2">
          <span className="font-medium">{fmtMoney(r.still_due)}</span>
          {canPay && !open && <button onClick={() => setOpen(true)} className="inline-flex items-center gap-1 rounded-lg bg-empire-gold text-empire-navy font-semibold px-3 py-1.5 text-xs"><Upload size={14} /> Paid + proof</button>}
        </div>
      </div>
      {open && (
        <div className="mt-2 rounded border bg-gray-50 p-2 space-y-2">
          <input type="file" accept="image/*,application/pdf" onChange={(e) => setFile(e.target.files?.[0] || null)} className="block w-full text-xs" />
          <div className="flex flex-wrap gap-2">
            <label className="text-xs">Amount paid (₦)<input inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} className="block w-32 rounded border px-2 py-1 text-sm" /></label>
            <label className="text-xs">Date paid<input type="date" value={date} onChange={(e) => setDate(e.target.value)} className="block rounded border px-2 py-1 text-sm" /></label>
            <label className="text-xs">Transfer reference (optional)<input value={ref} onChange={(e) => setRef(e.target.value)} className="block w-44 rounded border px-2 py-1 text-sm" /></label>
          </div>
          <div className="flex gap-2">
            <button onClick={pay} disabled={busy} className="rounded bg-empire-navy text-white px-3 py-1.5 text-xs disabled:opacity-50">{busy ? 'Saving…' : 'Save payment and receipt'}</button>
            <button onClick={() => setOpen(false)} disabled={busy} className="rounded border px-3 py-1.5 text-xs">Cancel</button>
          </div>
        </div>
      )}
    </li>
  )
}

type Prev = { eligible: { name: string; marketer_id: string; type: string; already: boolean }[]; notEligible: { name: string; marketer_id: string; type: string; reason: string }[] }

/** Admins: give a bonus to every eligible marketer at once. It shows in each one's portal as owed to them. */
function AwardBonus() {
  const qc = useQueryClient()
  const [open, setOpen] = useState(false)
  const [amount, setAmount] = useState('10000')
  const [reason, setReason] = useState('Signed in to the portal and added bank details by 23 December 2026')
  const [due, setDue] = useState(today())
  const [includePaid, setIncludePaid] = useState(false)
  const [prev, setPrev] = useState<Prev | null>(null)
  const [pick, setPick] = useState<string[]>([])
  const [busy, setBusy] = useState(false)

  async function check() {
    try {
      const p = (await api.get<Prev>('/ops/marketer-bonus/preview', { params: { includePaid, reason } })).data
      setPrev(p); setPick(p.eligible.filter((x) => !x.already).map((x) => x.name))
    } catch (e) { toast.error(errorMessage(e)) }
  }
  async function award() {
    if (!pick.length) return toast.error('Tick the marketers')
    if (!confirm(`Award ₦${Number(amount).toLocaleString()} to ${pick.length} marketers? It shows in each one's portal as owed to them, and Finance is told to pay.`)) return
    setBusy(true)
    try {
      const r = (await api.post('/ops/marketer-bonus', { amount: Number(amount), reason, dateDue: due, includePaid, marketers: pick })).data
      toast.success(`Bonus added for ${r.awarded.length} marketers${r.skipped.length ? `; ${r.skipped.length} skipped` : ''}`)
      setPrev(null); setOpen(false)
      qc.invalidateQueries({ queryKey: ['marketer-payouts'] })
    } catch (e) { toast.error(errorMessage(e)) } finally { setBusy(false) }
  }

  if (!open) return <button onClick={() => setOpen(true)} className="inline-flex items-center gap-1.5 rounded-lg border border-empire-navy text-empire-navy px-4 py-2 text-sm"><Gift size={16} /> Award a bonus to marketers</button>
  return (
    <section className="bg-white rounded-lg border-2 border-empire-gold/60 p-4 space-y-3 text-sm">
      <h2 className="font-semibold text-empire-navy">Award a bonus</h2>
      <p className="text-xs text-gray-500">Eligible: active marketers who have signed in to the portal and have bank details on file{includePaid ? '' : ', freelance only'}. Approve any waiting profile forms first so their bank details are on file.</p>
      <div className="flex flex-wrap gap-3">
        <label>Amount (₦)<input inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} className="block w-32 rounded border px-2 py-1" /></label>
        <label>Due<input type="date" value={due} onChange={(e) => setDue(e.target.value)} className="block rounded border px-2 py-1" /></label>
        <label className="flex-1 min-w-[16rem]">What it is for (marketers see this)<input value={reason} maxLength={120} onChange={(e) => setReason(e.target.value)} className="block w-full rounded border px-2 py-1" /></label>
      </div>
      <label className="flex items-center gap-2"><input type="checkbox" checked={includePaid} onChange={(e) => { setIncludePaid(e.target.checked); setPrev(null) }} /> Include paid marketers (on salary)</label>
      <div className="flex gap-2">
        <button onClick={check} className="rounded border border-empire-navy text-empire-navy px-3 py-1.5">Check who is eligible</button>
        <button onClick={() => { setOpen(false); setPrev(null) }} className="rounded border px-3 py-1.5">Close</button>
      </div>
      {prev && (
        <div className="space-y-3">
          <div>
            <div className="font-medium">Eligible ({prev.eligible.length})</div>
            <div className="grid sm:grid-cols-2 gap-1 mt-1">
              {prev.eligible.map((x) => (
                <label key={x.name} className={`flex items-center gap-2 ${x.already ? 'text-gray-400' : ''}`}>
                  <input type="checkbox" disabled={x.already} checked={pick.includes(x.name)} onChange={(e) => setPick(e.target.checked ? [...pick, x.name] : pick.filter((n) => n !== x.name))} />
                  {x.name} <span className="text-xs text-gray-500">{x.marketer_id} · {x.type}{x.already ? ' · already has this bonus' : ''}</span>
                </label>
              ))}
            </div>
          </div>
          {prev.notEligible.length > 0 && (
            <details>
              <summary className="cursor-pointer font-medium">Not eligible ({prev.notEligible.length})</summary>
              <ul className="mt-1 text-xs text-gray-600 grid sm:grid-cols-2 gap-1">
                {prev.notEligible.map((x) => <li key={x.name}>{x.name} · {x.type}: <span className="text-red-600">{x.reason}</span></li>)}
              </ul>
            </details>
          )}
          <button onClick={award} disabled={busy || !pick.length} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 disabled:opacity-40">
            <Gift size={16} /> {busy ? 'Adding…' : `Award ₦${Number(amount || 0).toLocaleString()} to ${pick.length}`}
          </button>
        </div>
      )}
    </section>
  )
}
