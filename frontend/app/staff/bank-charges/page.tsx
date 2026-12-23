'use client'
import { Suspense, useEffect, useRef, useState } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, CheckCircle2, ChevronDown, FileText, Landmark, RefreshCw, Upload } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'
import { getBankMonths, getBankTransfers, openStatement, refreshBankCharges, submitStatement, type BankMonth } from '@/lib/bankCharges'
import BackButton from '@/components/BackButton'

const SHEET_TITLE: Record<string, string> = {
  Expenses: 'Expenses', Misc_Costs: 'Misc costs', Referral_Payments: 'Referral Payments', Payroll: 'Payroll',
  Loan_Payments: 'Loan repayments', Purchase_Orders: 'Purchase Orders',
}

function monthName(m: string) {
  const [y, mo] = m.split('-').map(Number)
  return new Date(y, mo - 1, 1).toLocaleDateString('en-GB', { month: 'long', year: 'numeric' })
}

export default function BankChargesPage() {
  return <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}><BankCharges /></Suspense>
}

/** Bank charges: what the app worked out each month, the bank statement Accounts submits, and the difference. */
function BankCharges() {
  const params = useSearchParams()
  const want = params.get('m') || ''
  const qc = useQueryClient()
  const q = useQuery({ queryKey: ['bank-charges'], queryFn: getBankMonths, retry: false })
  const [open, setOpen] = useState<string>('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!q.data || open) return
    const due = q.data.months.find((m) => m.statementDue)
    setOpen(want || due?.month || q.data.months[0]?.month || '')
  }, [q.data, want, open])

  if (q.isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (q.isError) return <p className="text-sm text-gray-600 bg-white border rounded-lg p-3">{errorMessage(q.error, 'Bank charges are for Accounts, Finance and admins.')}</p>
  const { months, from, rules } = q.data!
  const due = months.filter((m) => m.statementDue)

  async function refresh() {
    setBusy(true)
    try {
      const r = await refreshBankCharges()
      toast.success(r.added ? `${r.added} new transfer${r.added === 1 ? '' : 's'} charged` : 'Up to date: no new transfers')
      qc.invalidateQueries({ queryKey: ['bank-charges'] })
      qc.invalidateQueries({ queryKey: ['bank-transfers'] })
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not refresh'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex items-start justify-between gap-3">
        <div>
          <BackButton />
          <h1 className="font-heading text-xl font-semibold text-empire-navy flex items-center gap-2"><Landmark size={20} /> Bank charges</h1>
          <p className="text-[11px] text-gray-500">
            The app charges every bank transfer out from {fmtDate(from)} and books it under Expenses (category Bank charges), or on a
            Bank charges misc cost for the same job. Each month, upload the bank statement and type its charges: the books then follow the statement.
          </p>
        </div>
        <button type="button" onClick={refresh} disabled={busy}
          className="shrink-0 flex items-center gap-1.5 text-xs font-semibold border border-gray-200 bg-white rounded-md px-2.5 py-1.5 text-empire-navy disabled:opacity-50">
          <RefreshCw size={13} className={busy ? 'animate-spin' : ''} /> Refresh
        </button>
      </div>

      {due.length > 0 && (
        <div className="flex items-start gap-2 bg-amber-50 border border-amber-200 rounded-lg p-3 text-sm text-amber-800">
          <AlertTriangle size={16} className="mt-0.5 shrink-0" />
          <span>Bank statement due for {due.map((m) => monthName(m.month)).join(', ')}. Open the month below and upload it.</span>
        </div>
      )}

      <div className="space-y-2">
        {months.map((m) => (
          <MonthCard key={m.month} m={m} open={open === m.month} onToggle={() => setOpen(open === m.month ? '' : m.month)} />
        ))}
        {months.length === 0 && <p className="text-sm text-gray-500">No months yet.</p>}
      </div>

      <section className="bg-white rounded-lg border border-gray-100 p-3 text-[11px] text-gray-600 space-y-1">
        <p className="font-semibold text-empire-navy text-xs">How the app works out a transfer&apos;s charges</p>
        <p>CBN transfer fee: {fmtMoney(rules.fee1)} up to {fmtMoney(rules.tier1Max)}, {fmtMoney(rules.fee2)} up to {fmtMoney(rules.tier2Max)}, {fmtMoney(rules.fee3)} above. VAT of {+(rules.vatRate * 100).toFixed(2)}% on the fee.</p>
        <p>Stamp duty: {fmtMoney(rules.stamp)} on transfers of {fmtMoney(rules.stampFrom)} or more, paid by the sender (not on salaries).</p>
        <p>Cybersecurity Levy: {rules.levyOn ? `on, ${+(rules.levyPct * 100).toFixed(2)}% of each transfer` : 'off'}.</p>
        <p>Counted: bank transfers on Expenses, Misc costs (paid), Referral Payments, Payroll (paid) and Loan repayments, and Purchase Order deposits and balances. An admin can change these figures in Settings.</p>
      </section>
    </div>
  )
}

function MonthCard({ m, open, onToggle }: { m: BankMonth; open: boolean; onToggle: () => void }) {
  const st = m.statement
  const diff = m.difference ?? 0
  return (
    <section className={`bg-white rounded-lg border ${m.statementDue ? 'border-amber-300' : 'border-gray-100'}`}>
      <button type="button" onClick={onToggle} className="w-full flex items-center justify-between gap-2 px-3 py-3 text-left">
        <div className="min-w-0">
          <div className="font-semibold text-empire-navy text-sm">{monthName(m.month)}</div>
          <div className="text-[11px] text-gray-500">
            {m.transfers} transfer{m.transfers === 1 ? '' : 's'} · estimate {fmtMoney(m.estimate)}
            {st ? ` · statement ${fmtMoney(st.total)}` : ''}
          </div>
        </div>
        <div className="flex items-center gap-2 shrink-0">
          {st ? (
            <span className={`text-[11px] font-semibold rounded-full px-2 py-0.5 ${Math.abs(diff) < 1 ? 'bg-emerald-50 text-emerald-700' : 'bg-blue-50 text-blue-700'}`}>
              {Math.abs(diff) < 1 ? 'Matches' : `${diff > 0 ? '+' : ''}${fmtMoney(diff)}`}
            </span>
          ) : m.statementDue ? (
            <span className="text-[11px] font-semibold rounded-full px-2 py-0.5 bg-amber-100 text-amber-800">Statement due</span>
          ) : (
            <span className="text-[11px] text-gray-500">Month open</span>
          )}
          <ChevronDown size={16} className={`text-gray-400 transition-transform ${open ? 'rotate-180' : ''}`} />
        </div>
      </button>
      {open && <MonthBody m={m} />}
    </section>
  )
}

function MonthBody({ m }: { m: BankMonth }) {
  const st = m.statement
  const [showTx, setShowTx] = useState(false)
  const tx = useQuery({ queryKey: ['bank-transfers', m.month], queryFn: () => getBankTransfers(m.month), enabled: showTx })
  const row = (label: string, est: number, stmt?: number) => (
    <tr className="border-t border-gray-100">
      <td className="px-2 py-1.5">{label}</td>
      <td className="px-2 py-1.5 text-right">{fmtMoney(est)}</td>
      <td className="px-2 py-1.5 text-right">{stmt === undefined ? '–' : fmtMoney(stmt)}</td>
    </tr>
  )
  return (
    <div className="border-t border-gray-100 p-3 space-y-3">
      <table className="w-full text-sm">
        <thead className="text-[11px] text-gray-500"><tr><th className="text-left px-2">Charge</th><th className="text-right px-2">App estimate</th><th className="text-right px-2">Statement</th></tr></thead>
        <tbody>
          {row('Transfer fees', m.fee, st?.fees)}
          {row('VAT on fees', m.vat, st?.vat)}
          {row('Stamp duty', m.stamp, st?.stamp)}
          {row('Cybersecurity Levy', m.levy, st?.levy)}
          <tr className="border-t border-gray-200 font-semibold">
            <td className="px-2 py-1.5">Total</td>
            <td className="px-2 py-1.5 text-right">{fmtMoney(m.estimate)}</td>
            <td className="px-2 py-1.5 text-right">{st ? fmtMoney(st.total) : '–'}</td>
          </tr>
        </tbody>
      </table>
      {st && (
        <p className={`text-xs rounded p-2 ${Math.abs(m.difference ?? 0) < 1 ? 'bg-emerald-50 text-emerald-800' : 'bg-blue-50 text-blue-800'}`}>
          {Math.abs(m.difference ?? 0) < 1
            ? 'The statement matches the app estimate.'
            : `The statement is ${fmtMoney(Math.abs(m.difference ?? 0))} ${(m.difference ?? 0) > 0 ? 'more' : 'less'} than the app estimate. The books follow the statement; check for transfers recorded with the wrong payment method or not recorded at all.`}
        </p>
      )}
      <p className="text-[11px] text-gray-500">
        {m.onMisc > 0 && <>{fmtMoney(m.onMisc)} of it is on Bank charges misc costs (with their jobs). </>}
        {m.expenseKey
          ? <>The rest is on expense <Link className="underline" href={`/staff/sheet/?s=Expenses&k=${encodeURIComponent(m.expenseKey)}`}>{m.expenseKey}</Link>.</>
          : 'No expense booked for this month yet.'}
      </p>

      <Statement m={m} />

      <button type="button" onClick={() => setShowTx(!showTx)} className="w-full flex items-center justify-between text-sm font-medium text-empire-navy py-1">
        Transfers charged ({m.transfers})
        <ChevronDown size={16} className={`transition-transform ${showTx ? 'rotate-180' : ''}`} />
      </button>
      {showTx && (
        tx.isLoading ? <p className="text-xs text-gray-500">Loading…</p> : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead className="bg-gray-50 text-gray-500">
                <tr><th className="text-left px-2 py-1.5">Date</th><th className="text-left px-2 py-1.5">Transfer</th><th className="text-right px-2 py-1.5">Amount</th><th className="text-right px-2 py-1.5">Charges</th></tr>
              </thead>
              <tbody>
                {(tx.data ?? []).map((t, i) => (
                  <tr key={i} className="border-t border-gray-100 align-top">
                    <td className="px-2 py-1.5 whitespace-nowrap">{t.date ? fmtDate(t.date) : ''}</td>
                    <td className="px-2 py-1.5">
                      <Link className="underline" href={`/staff/sheet/?s=${t.sheet}&k=${encodeURIComponent(t.key)}`}>{t.label}</Link>
                      <div className="text-gray-500">{SHEET_TITLE[t.sheet] || t.sheet}{t.chargedTo ? ` · booked on ${t.chargedTo}` : ''}</div>
                    </td>
                    <td className="px-2 py-1.5 text-right">{fmtMoney(t.amount)}</td>
                    <td className="px-2 py-1.5 text-right" title={`fee ${t.fee} + VAT ${t.vat} + stamp ${t.stamp} + levy ${t.levy}`}>{fmtMoney(t.total)}</td>
                  </tr>
                ))}
                {tx.data?.length === 0 && <tr><td colSpan={4} className="px-2 py-2 text-gray-500">No bank transfers out this month.</td></tr>}
              </tbody>
            </table>
          </div>
        )
      )}
    </div>
  )
}

function Statement({ m }: { m: BankMonth }) {
  const qc = useQueryClient()
  const st = m.statement
  const input = useRef<HTMLInputElement>(null)
  const [editing, setEditing] = useState(!st)
  const [file, setFile] = useState<File | null>(null)
  const [fees, setFees] = useState(st ? String(st.fees) : '')
  const [vat, setVat] = useState(st ? String(st.vat) : '')
  const [stamp, setStamp] = useState(st ? String(st.stamp) : '')
  const [levy, setLevy] = useState(st ? String(st.levy) : '0')
  const [notes, setNotes] = useState(st?.notes || '')
  const [busy, setBusy] = useState(false)

  async function save() {
    if (!file && !st?.hasFile) { toast.error('Choose the bank statement file'); return }
    if (fees === '' || vat === '' || stamp === '') { toast.error('Type the fees, VAT and stamp duty from the statement (0 where none)'); return }
    setBusy(true)
    try {
      const r = await submitStatement(m.month, { file, fees, vat, stamp, levy, notes })
      const d = r.difference ?? 0
      toast.success(Math.abs(d) < 1 ? 'Statement saved: it matches the estimate' : `Statement saved: ${fmtMoney(Math.abs(d))} ${d > 0 ? 'more' : 'less'} than the estimate`)
      qc.invalidateQueries({ queryKey: ['bank-charges'] })
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
      setEditing(false)
      setFile(null)
    } catch (e) {
      toast.error(errorMessage(e, 'Could not save the statement'))
    } finally {
      setBusy(false)
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const num = (set: (v: string) => void) => (e: React.ChangeEvent<HTMLInputElement>) => set(e.target.value.replace(/[^0-9.]/g, ''))

  if (st && !editing) {
    return (
      <div className="rounded-md border border-emerald-200 bg-emerald-50 p-2.5 text-sm space-y-1">
        <div className="flex items-center justify-between gap-2">
          <span className="flex items-center gap-1.5 font-semibold text-emerald-800"><CheckCircle2 size={15} /> Statement submitted</span>
          <button type="button" onClick={() => setEditing(true)} className="text-xs underline text-empire-navy">Change</button>
        </div>
        <p className="text-[11px] text-gray-600">By {st.submittedBy} on {fmtDate(st.submittedAt)}{st.notes ? ` · ${st.notes}` : ''}</p>
        {st.hasFile && (
          <button type="button" onClick={() => openStatement(m.month).catch((e) => toast.error(errorMessage(e, 'Could not open it')))}
            className="flex items-center gap-1.5 text-xs text-emerald-800 underline"><FileText size={13} /> {st.fileName}</button>
        )}
      </div>
    )
  }

  return (
    <div className="rounded-md border border-empire-gold/60 bg-empire-gold/10 p-3 space-y-2.5">
      <p className="text-sm font-semibold text-empire-navy">Bank statement for {monthName(m.month)}</p>
      <div className="flex items-center gap-2">
        <button type="button" onClick={() => input.current?.click()}
          className="flex items-center gap-1.5 text-xs font-semibold bg-empire-navy text-white rounded-md px-2.5 py-1.5">
          <Upload size={13} /> {file || st?.hasFile ? 'Choose another file' : 'Upload statement'}
        </button>
        <span className="text-xs text-gray-600 truncate">{file ? file.name : st?.fileName || 'PDF, photo, CSV or Excel, up to 10 MB'}</span>
        <input ref={input} type="file" className="hidden" accept="application/pdf,image/*,.csv,.xls,.xlsx"
          onChange={(e) => { const f = e.target.files?.[0]; if (f && f.size > 10 * 1024 * 1024) toast.error('That file is over 10 MB'); else setFile(f || null); e.target.value = '' }} />
      </div>
      <p className="text-[11px] text-gray-600">Add up the month&apos;s charges on the statement and type the totals:</p>
      <div className="grid grid-cols-2 gap-2">
        <label className="block"><span className="block text-[11px] text-gray-600 mb-0.5">Transfer fees (₦)</span><input inputMode="decimal" value={fees} onChange={num(setFees)} className={field} placeholder={String(m.fee)} /></label>
        <label className="block"><span className="block text-[11px] text-gray-600 mb-0.5">VAT on fees (₦)</span><input inputMode="decimal" value={vat} onChange={num(setVat)} className={field} placeholder={String(m.vat)} /></label>
        <label className="block"><span className="block text-[11px] text-gray-600 mb-0.5">Stamp duty (₦)</span><input inputMode="decimal" value={stamp} onChange={num(setStamp)} className={field} placeholder={String(m.stamp)} /></label>
        <label className="block"><span className="block text-[11px] text-gray-600 mb-0.5">Cybersecurity Levy (₦)</span><input inputMode="decimal" value={levy} onChange={num(setLevy)} className={field} /></label>
      </div>
      <input value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Notes (optional), e.g. SMS alert fees not included" className={field} />
      <div className="flex gap-2">
        <button type="button" onClick={save} disabled={busy} className="btn-gold flex-1 justify-center py-2 text-sm disabled:opacity-50">{busy ? 'Saving…' : 'Submit statement'}</button>
        {st && <button type="button" onClick={() => setEditing(false)} className="text-sm px-3 text-gray-600">Cancel</button>}
      </div>
    </div>
  )
}
