'use client'
// Technician performance and bonuses: each technician's record over a period (jobs finished, QC, on time, customer
// rating, callbacks) with a score, so an admin can award a performance bonus; and the bonuses still owed, which
// Finance pays here with the transfer receipt (the technician sees it in their portal).
import { useMemo, useState } from 'react'
import MoneyInput from '@/components/MoneyInput'
import ClearDate from '@/components/ClearDate'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import Link from 'next/link'
import { ArrowDown, ArrowUp, Award, Copy, Pencil, Upload } from 'lucide-react'
import api from '@/lib/api'
import BackButton from '@/components/BackButton'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'
import { confirmDelete } from '@/lib/confirm'

type Tech = {
  technician_id: string; name: string; role: string; jobs: number; qc_clean: number; qc_punch: number; qc_rejected: number
  on_time: number; timed: number; rating: number | null; ratings: number; callbacks: number; score: number | null
  bonuses_in_period: number; work_orders: string[]; suggested: boolean
}
type Owed = { bonus_no: string; technician: string; reason: string; details?: string; wo_no_optional?: string; date_awarded: string; date_due: string; amount_awarded: number; amount_paid?: number; still_owed: number; status: string; proof: boolean
  technician_id?: string; bank_name: string; account_name: string; account_no: string; bank_ok: boolean }
type Data = { from: string; to: string; technicians: Tech[]; owed: Owed[]; owedTotal: number; canAward: boolean; canPay: boolean; canEditBank: boolean }

const REASONS = ['Excellent QC result', 'Top customer rating', 'Finished on time', 'No callbacks', 'Safety', 'Training others', 'Other']
const iso = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10)
const today = () => iso(new Date())

function period(p: string): [string, string] {
  const n = new Date(), y = n.getFullYear(), m = n.getMonth()
  if (p === 'month') return [iso(new Date(y, m, 1)), today()]
  if (p === 'last') return [iso(new Date(y, m - 1, 1)), iso(new Date(y, m, 0))]
  if (p === 'quarter') return [iso(new Date(y, Math.floor(m / 3) * 3, 1)), today()]
  return [iso(new Date(y, 0, 1)), today()]
}

export default function TechnicianBonusPage() {
  const [p, setP] = useState('year')
  const [custom, setCustom] = useState<[string, string]>(period('year'))
  const [from, to] = p === 'custom' ? custom : period(p)
  const q = useQuery({
    queryKey: ['technician-performance', from, to],
    queryFn: async () => (await api.get<Data>('/ops/technician-performance', { params: { from, to } })).data,
  })
  const [pick, setPick] = useState<string[]>([])
  const [sort, setSort] = useState<{ k: keyof Tech; dir: 1 | -1 }>({ k: 'score', dir: -1 })

  const rows = useMemo(() => {
    const list = [...(q.data?.technicians || [])]
    return list.sort((a, b) => {
      const x = a[sort.k] as any, y = b[sort.k] as any
      if (x == null && y != null) return 1
      if (y == null && x != null) return -1
      return (typeof x === 'number' ? x - y : String(x).localeCompare(String(y))) * sort.dir
    })
  }, [q.data, sort])

  if (q.isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (q.isError || !q.data) return <p className="text-sm text-gray-600">{errorMessage(q.error, 'You cannot open technician bonuses.')}</p>
  const d = q.data
  const head = (k: keyof Tech, label: string, right = true) => (
    <th className={`px-2 py-2 font-medium whitespace-nowrap ${right ? 'text-right' : 'text-left'}`}>
      <button type="button" onClick={() => setSort((s) => s.k === k ? { k, dir: (s.dir * -1) as 1 | -1 } : { k, dir: right ? -1 : 1 })} className="tap inline-flex items-center gap-0.5">
        {label}{sort.k === k && (sort.dir === 1 ? <ArrowUp size={11} /> : <ArrowDown size={11} />)}
      </button>
    </th>
  )

  return (
    <div className="max-w-5xl mx-auto space-y-5 pb-20">
      <BackButton fallback="/staff/tabs/" />
      <div>
        <h1 className="text-xl font-semibold text-empire-navy">Technician performance and bonuses</h1>
        <p className="text-sm text-gray-600">
          Each technician&apos;s jobs finished in the period, how they did, and a score out of 100. {d.canAward ? 'Tick the technicians and award a performance bonus: they see it in their portal, and Finance is told to pay.' : ''}
          {d.canPay ? ' Pay each bonus by transfer, then tap Paid + proof and upload the receipt.' : ''}
        </p>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
        <Tile label="Bonuses still owed" value={fmtMoney(d.owedTotal)} />
        <Tile label="Bonuses to pay" value={String(d.owed.length)} />
        <Tile label="Awarded in this period" value={fmtMoney(d.technicians.reduce((s, t) => s + t.bonuses_in_period, 0))} />
      </div>

      <section className="bg-white rounded-lg border">
        <div className="p-3 flex flex-wrap items-end gap-2 text-sm">
          {[['month', 'This month'], ['last', 'Last month'], ['quarter', 'This quarter'], ['year', 'This year'], ['custom', 'Choose dates']].map(([k, l]) => (
            <button key={k} onClick={() => { setP(k); setPick([]) }} className={`rounded-full border px-3 py-1 ${p === k ? 'bg-empire-navy text-white border-empire-navy' : ''}`}>{l}</button>
          ))}
          {p === 'custom' && (
            <span className="flex gap-2">
              <input type="date" value={custom[0]} onChange={(e) => setCustom([e.target.value, custom[1]])} className="rounded border px-2 py-1" />
              <input type="date" value={custom[1]} onChange={(e) => setCustom([custom[0], e.target.value])} className="rounded border px-2 py-1" />
            </span>
          )}
          <span className="text-xs text-gray-500 w-full">{fmtDate(d.from)} to {fmtDate(d.to)}. Tap a column heading to sort.</span>
        </div>
        <div className="overflow-x-auto">
          <table className="min-w-full text-xs">
            <thead className="bg-empire-cream text-gray-600">
              <tr>
                {d.canAward && <th className="px-2 py-2" />}
                {head('name', 'Technician', false)}
                {head('score', 'Score')}
                {head('jobs', 'Jobs done')}
                {head('qc_clean', 'QC accepted')}
                {head('on_time', 'On time')}
                {head('rating', 'Rating')}
                {head('callbacks', 'Callbacks')}
                {head('bonuses_in_period', 'Bonus this period')}
              </tr>
            </thead>
            <tbody className="divide-y">
              {rows.length === 0 && <tr><td colSpan={9} className="p-3 text-gray-500">No active technicians.</td></tr>}
              {rows.map((t) => (
                <tr key={t.name} className={t.suggested ? 'bg-green-50/50' : ''}>
                  {d.canAward && (
                    <td className="px-2 py-1.5"><input type="checkbox" aria-label={`Choose ${t.name}`} checked={pick.includes(t.name)}
                      onChange={(e) => setPick(e.target.checked ? [...pick, t.name] : pick.filter((n) => n !== t.name))} /></td>
                  )}
                  <td className="px-2 py-1.5 whitespace-nowrap">
                    <div className="font-medium text-empire-navy">{t.name}</div>
                    <div className="text-[11px] text-gray-500">{t.technician_id}{t.role ? ` · ${t.role}` : ''}{t.suggested ? ' · ' : ''}{t.suggested && <span className="text-green-700 font-medium">Top performer</span>}</div>
                  </td>
                  <td className="px-2 py-1.5 text-right font-semibold">{t.score ?? <span className="text-gray-400 font-normal">No jobs</span>}</td>
                  <td className="px-2 py-1.5 text-right">{t.jobs}</td>
                  <td className="px-2 py-1.5 text-right whitespace-nowrap">{t.jobs ? `${t.qc_clean}/${t.jobs}` : '-'}{t.qc_punch ? <span className="text-amber-700"> +{t.qc_punch} punch</span> : ''}{t.qc_rejected ? <span className="text-red-600"> {t.qc_rejected} rejected</span> : ''}</td>
                  <td className="px-2 py-1.5 text-right">{t.timed ? `${t.on_time}/${t.timed}` : '-'}</td>
                  <td className="px-2 py-1.5 text-right whitespace-nowrap">{t.rating != null ? `${t.rating} ★ (${t.ratings})` : '-'}</td>
                  <td className={`px-2 py-1.5 text-right ${t.callbacks ? 'text-red-600 font-medium' : ''}`}>{t.callbacks}</td>
                  <td className="px-2 py-1.5 text-right">{t.bonuses_in_period ? fmtMoney(t.bonuses_in_period) : '-'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className="px-3 py-2 text-[11px] text-gray-500">
          Score: QC accepted first time 40 points (a punch list counts half), finished by the target date 30, customer rating 30 (no ratings counts as 3.5 out of 5), minus 10 for each warranty callback. 80 or more is marked Top performer.
        </p>
      </section>

      {d.canAward && <AwardBox pick={pick} techs={d.technicians} done={() => setPick([])} />}

      <section className="space-y-2">
        <h2 className="font-semibold text-empire-navy">Bonuses still to pay</h2>
        {d.owed.length === 0 && <p className="text-sm text-gray-500">No technician bonus is waiting to be paid.</p>}
        <ul className="bg-white rounded-lg border divide-y">
          {d.owed.map((o) => <PayRow key={o.bonus_no} o={o} canPay={d.canPay} canEditBank={d.canEditBank} />)}
        </ul>
      </section>
    </div>
  )
}

function Tile({ label, value }: { label: string; value: string }) {
  return <div className="bg-white rounded-lg border p-3"><div className="text-xs text-gray-500">{label}</div><div className="text-lg font-semibold text-empire-navy">{value}</div></div>
}

function AwardBox({ pick, techs, done }: { pick: string[]; techs: Tech[]; done: () => void }) {
  const qc = useQueryClient()
  const [amount, setAmount] = useState('20000')
  const [reason, setReason] = useState(REASONS[0])
  const [details, setDetails] = useState('')
  const [wo, setWo] = useState('')
  const [due, setDue] = useState(today())
  const [busy, setBusy] = useState(false)
  const one = pick.length === 1 ? techs.find((t) => t.name === pick[0]) : undefined

  async function award() {
    const amt = Number(amount)
    if (!pick.length) return toast.error('Tick the technicians in the table first')
    if (!(amt >= 1)) return toast.error('Give the bonus amount')
    if (reason === 'Other' && !details.trim()) return toast.error('Say what the bonus is for')
    const ok = await confirmDelete(`Award ₦${amt.toLocaleString()} to ${pick.length === 1 ? pick[0] : `${pick.length} technicians`} for "${reason}"? They see it in their portal, and Finance is told to pay.`,
      { title: 'Award performance bonus', yes: 'Award bonus', danger: false })
    if (!ok) return
    setBusy(true)
    try {
      const r = (await api.post('/ops/technician-bonus', { amount: amt, reason, details: details.trim(), wo: one ? wo : '', dateDue: due, technicians: pick })).data
      toast.success(`Bonus awarded to ${r.awarded.length}${r.skipped.length ? `; ${r.skipped.length} skipped` : ''}`)
      setDetails(''); setWo(''); done()
      qc.invalidateQueries({ queryKey: ['technician-performance'] })
    } catch (e) { toast.error(errorMessage(e)) } finally { setBusy(false) }
  }

  return (
    <section className="bg-white rounded-lg border-2 border-empire-gold/60 p-4 space-y-3 text-sm">
      <h2 className="font-semibold text-empire-navy flex items-center gap-1.5"><Award size={18} /> Award a performance bonus</h2>
      <p className="text-xs text-gray-600">{pick.length ? `For: ${pick.join(', ')}` : 'Tick one or more technicians in the table above.'}</p>
      <div className="flex flex-wrap gap-3">
        <label>Amount each (₦)<MoneyInput value={amount} onChange={setAmount} className="block w-32 rounded border px-2 py-1" /></label>
        <label>What it is for
          <select value={reason} onChange={(e) => setReason(e.target.value)} className="block rounded border px-2 py-1 bg-white">{REASONS.map((r) => <option key={r}>{r}</option>)}</select>
        </label>
        <label>Pay by<span className="flex items-stretch gap-1"><input type="date" value={due} onChange={(e) => setDue(e.target.value)} className="block rounded border px-2 py-1" /><ClearDate value={due} onClear={() => setDue('')} /></span></label>
        {one && one.work_orders.length > 0 && (
          <label>For a job (optional)
            <select value={wo} onChange={(e) => setWo(e.target.value)} className="block rounded border px-2 py-1 bg-white">
              <option value="">Not one job</option>{one.work_orders.map((w) => <option key={w}>{w}</option>)}
            </select>
          </label>
        )}
        <label className="flex-1 min-w-[16rem]">Details (the technician sees this){reason === 'Other' ? '' : ' (optional)'}
          <input value={details} maxLength={300} onChange={(e) => setDetails(e.target.value)} placeholder="e.g. Five installs in December, all accepted first time" className="block w-full rounded border px-2 py-1" />
        </label>
      </div>
      <button onClick={award} disabled={busy || !pick.length} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 disabled:opacity-40">
        <Award size={16} /> {busy ? 'Adding…' : `Award ₦${Number(amount || 0).toLocaleString()}${pick.length > 1 ? ` to each of ${pick.length}` : ''}`}
      </button>
    </section>
  )
}

function PayRow({ o, canPay, canEditBank }: { o: Owed; canPay: boolean; canEditBank: boolean }) {
  const [editing, setEditing] = useState(false)
  const qc = useQueryClient()
  const [open, setOpen] = useState(false)
  const [file, setFile] = useState<File | null>(null)
  const [amount, setAmount] = useState(String(o.still_owed))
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
      await api.put(`/ops/sheets/Technician_Bonuses/${o.bonus_no}`, {
        amount_paid: Number(o.amount_paid || 0) + amt, date_paid: date, payment_method: 'Bank transfer', ...(ref ? { reference: ref } : {}),
      })
      await api.post(`/payment-docs/${doc.id}/link`, { sheet: 'Technician_Bonuses', key: o.bonus_no, fill: true })
      toast.success('Paid, and the receipt is in their portal')
      setOpen(false)
      qc.invalidateQueries({ queryKey: ['technician-performance'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not record the payment'))
    } finally { setBusy(false) }
  }

  return (
    <li className="p-3 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="min-w-0">
          <div className="font-medium text-empire-navy">{o.technician}</div>
          <div className="text-gray-700">{o.reason}{o.details ? `: ${o.details}` : ''}{o.wo_no_optional ? ` (${o.wo_no_optional})` : ''}</div>
          <div className="text-xs text-gray-500">{o.bonus_no} · awarded {fmtDate(o.date_awarded)} · pay by {fmtDate(o.date_due)} · {o.status}{o.proof ? ' · receipt attached' : ''}</div>
          <BankLine o={o} canPay={canPay} />
        </div>
        <div className="flex items-center gap-2">
          <span className="font-semibold">{fmtMoney(o.still_owed)}</span>
          {(canPay || (canEditBank && o.technician_id)) && !open && !editing && <button onClick={() => setEditing(true)} className="inline-flex items-center gap-1 rounded-lg border px-3 py-1.5 text-xs"><Pencil size={14} /> Edit</button>}
          {canPay && !open && !editing && <button onClick={() => setOpen(true)} className="inline-flex items-center gap-1 rounded-lg bg-empire-gold text-empire-navy font-semibold px-3 py-1.5 text-xs"><Upload size={14} /> Paid + proof</button>}
        </div>
      </div>
      {editing && <EditBox o={o} canPay={canPay} canEditBank={canEditBank} close={() => setEditing(false)} />}
      {open && (
        <div className="mt-2 rounded border bg-gray-50 p-2 space-y-2">
          <input type="file" accept="image/*,application/pdf" onChange={(e) => setFile(e.target.files?.[0] || null)} className="block w-full text-xs" />
          <div className="flex flex-wrap gap-2">
            <label className="text-xs">Amount paid (₦)<MoneyInput value={amount} onChange={setAmount} className="block w-32 rounded border px-2 py-1 text-sm" /></label>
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

/** Where to send the bonus: the technician's bank details from the Technicians tab. */
function BankLine({ o, canPay }: { o: Owed; canPay: boolean }) {
  const edit = `/staff/sheet/?s=Technicians${o.technician_id ? `&k=${encodeURIComponent(o.technician_id)}` : ''}`
  if (!o.bank_ok) return (
    <div className="mt-1 text-xs rounded border border-amber-300 bg-amber-50 text-amber-800 px-2 py-1">
      {o.bank_name || o.account_no ? 'Bank details look incomplete (the account number must be 10 digits).' : 'No bank details on file for this technician.'}{' '}
      {o.technician_id ? 'Tap Edit to add them, or ' : ''}<Link href={edit} className="underline font-medium">{o.technician_id ? 'open the technician' : 'Add them in Technicians'}</Link>
    </div>
  )
  return (
    <div className="mt-1 text-xs rounded border bg-empire-cream/60 px-2 py-1 inline-flex flex-wrap items-center gap-x-2">
      <span className="font-medium text-empire-navy">Pay to:</span>
      <span>{o.bank_name}</span>
      <span>{o.account_name || 'No account name'}</span>
      <span className="font-mono">{o.account_no}</span>
      {canPay && <button type="button" onClick={() => { navigator.clipboard?.writeText(o.account_no); toast.success('Account number copied') }} className="inline-flex items-center gap-0.5 underline"><Copy size={12} /> Copy</button>}
      {canPay && <Link href={edit} className="underline text-gray-500">Change</Link>}
    </div>
  )
}

/**
 * Edit a bonus still to pay: the technician's bank details (saved on their Technicians record) and the bonus itself
 * (amount, reason, details, pay-by date; saved on the Technician Bonuses row). Each part shows only to whoever may edit
 * that tab.
 */
function EditBox({ o, canPay, canEditBank, close }: { o: Owed; canPay: boolean; canEditBank: boolean; close: () => void }) {
  const qc = useQueryClient()
  const bankHere = canEditBank && !!o.technician_id
  // someone who cannot pay sees the account number masked, so they type it fresh
  const [bank, setBank] = useState({ bank_name: o.bank_name || '', account_name: o.account_name || '', account_no: o.account_no?.includes('•') ? '' : (o.account_no || '') })
  const [b, setB] = useState({ amount: String(o.amount_awarded ?? ''), reason: o.reason || REASONS[0], details: o.details || '', date_due: o.date_due || '' })
  const [busy, setBusy] = useState(false)
  const paid = Number(o.amount_paid || 0)

  async function save() {
    const bankChanged = bankHere && (bank.bank_name !== (o.bank_name || '') || bank.account_name !== (o.account_name || '')
      || (bank.account_no !== '' && bank.account_no !== o.account_no))
    if (bankChanged) {
      const no = bank.account_no.replace(/\s/g, '')
      if (!bank.bank_name.trim() || !bank.account_name.trim()) return toast.error('Give the bank and the account name')
      if (!/^\d{10}$/.test(no)) return toast.error('The account number must be 10 digits')
    }
    const amt = Number(b.amount)
    const bonusChanged = canPay && (amt !== Number(o.amount_awarded) || b.reason !== o.reason || b.details !== (o.details || '') || b.date_due !== (o.date_due || ''))
    if (bonusChanged) {
      if (!(amt >= 1)) return toast.error('Give the bonus amount')
      if (amt < paid) return toast.error(`The bonus cannot be less than what was already paid (${fmtMoney(paid)})`)
      if (b.reason === 'Other' && !b.details.trim()) return toast.error('Say what the bonus is for')
      if (!b.date_due) return toast.error('Give the pay-by date')
    }
    if (!bankChanged && !bonusChanged) { close(); return }
    setBusy(true)
    try {
      if (bankChanged) await api.put(`/ops/sheets/Technicians/${encodeURIComponent(o.technician_id!)}`, {
        bank_name: bank.bank_name.trim(), account_name: bank.account_name.trim(), account_no: bank.account_no.replace(/\s/g, ''),
      })
      if (bonusChanged) await api.put(`/ops/sheets/Technician_Bonuses/${encodeURIComponent(o.bonus_no)}`, {
        amount_awarded: amt, reason: b.reason, details: b.details.trim(), date_due: b.date_due,
      })
      toast.success('Saved')
      close()
      qc.invalidateQueries({ queryKey: ['technician-performance'] })
    } catch (e) { toast.error(errorMessage(e, 'Could not save')) } finally { setBusy(false) }
  }

  const input = 'block w-full rounded border px-2 py-1 text-sm'
  return (
    <div className="mt-2 rounded border bg-gray-50 p-3 space-y-3 text-xs">
      {bankHere && (
        <fieldset className="space-y-2">
          <legend className="font-semibold text-empire-navy">Bank details for {o.technician}</legend>
          <div className="grid sm:grid-cols-3 gap-2">
            <label>Bank<input value={bank.bank_name} onChange={(e) => setBank({ ...bank, bank_name: e.target.value })} placeholder="e.g. First Bank of Nigeria" className={input} /></label>
            <label>Account name<input value={bank.account_name} onChange={(e) => setBank({ ...bank, account_name: e.target.value })} className={input} /></label>
            <label>Account number (10 digits)<input inputMode="numeric" maxLength={14} value={bank.account_no} onChange={(e) => setBank({ ...bank, account_no: e.target.value })}
              placeholder={o.account_no?.includes('•') ? `Now ${o.account_no}; type the new one to change it` : ''} className={`${input} font-mono`} /></label>
          </div>
          <p className="text-[11px] text-gray-500">Saved on the technician&apos;s record, so it is used for all their bonuses and fees.</p>
        </fieldset>
      )}
      {canPay && (
        <fieldset className="space-y-2">
          <legend className="font-semibold text-empire-navy">The bonus ({o.bonus_no})</legend>
          <div className="grid sm:grid-cols-3 gap-2">
            <label>Amount (₦)<MoneyInput value={b.amount} onChange={(v) => setB({ ...b, amount: v })} className={input} /></label>
            <label>What it is for
              <select value={b.reason} onChange={(e) => setB({ ...b, reason: e.target.value })} className={`${input} bg-white`}>{REASONS.map((r) => <option key={r}>{r}</option>)}</select>
            </label>
            <label>Pay by<span className="flex items-stretch gap-1"><input type="date" value={b.date_due} onChange={(e) => setB({ ...b, date_due: e.target.value })} className={input} /><ClearDate value={b.date_due} onClear={() => setB({ ...b, date_due: '' })} /></span></label>
          </div>
          <label className="block">Details (the technician sees this)<input value={b.details} maxLength={300} onChange={(e) => setB({ ...b, details: e.target.value })} className={input} /></label>
          {paid > 0 && <p className="text-[11px] text-gray-500">{fmtMoney(paid)} already paid; the amount cannot go below that.</p>}
        </fieldset>
      )}
      <div className="flex gap-2">
        <button onClick={save} disabled={busy} className="rounded bg-empire-navy text-white px-3 py-1.5 disabled:opacity-50">{busy ? 'Saving…' : 'Save changes'}</button>
        <button onClick={close} disabled={busy} className="rounded border px-3 py-1.5">Cancel</button>
      </div>
    </div>
  )
}
