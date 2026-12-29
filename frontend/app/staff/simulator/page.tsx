'use client'
import { useFinancing } from '@/lib/financing'
import { useEffect, useMemo, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ShoppingCart, ChevronDown, UserPlus } from 'lucide-react'
import ShareButtons from '@/components/share/ShareButtons'
import { getMeta, fmtMoney, fmtDate, saveSettings, errorMessage, vatSuspendedOn } from '@/lib/ops'
import toast from 'react-hot-toast'
import { simulate } from '@/lib/loan'
import SolarNeeds, { type FinancePick, type Simulation } from '@/components/ops/SolarNeeds'
import AttachToLead from '@/components/ops/AttachToLead'
import BackButton from '@/components/BackButton'

const TERMS = [3, 6, 9, 12, 18, 24]
const CUSTOM = '__custom__'

function today() {
  const d = new Date()
  return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10)
}

/** Tools tab: the solar needs simulator, then the loan simulator ("Finance this" carries the price down). */
export default function SimulationPage() {
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const [preset, setPreset] = useState<(FinancePick & { at: number }) | null>(null)
  const canQuote = !!meta?.sheets.find((s) => s.name === 'Quotations')?.canEdit
  const canLead = !!meta?.sheets.find((s) => s.name === 'Leads')?.canEdit
  // Site Settings → Customer financing on: the loan simulator is always shown (its own switch only matters when off)
  const financing = useFinancing()
  const loanOn = financing || String(meta?.settings.loanSimulator ?? 'Yes').toLowerCase() !== 'no'
  const [sim, setSim] = useState<(Simulation & { at: number }) | null>(null)
  const qc = useQueryClient()
  const [switching, setSwitching] = useState(false)
  async function setLoan(on: boolean) {
    setSwitching(true)
    try {
      await saveSettings({ loanSimulator: on ? 'Yes' : 'No' })
      await qc.invalidateQueries({ queryKey: ['ops-meta'] })
      toast.success(on ? 'Loan simulator shown' : 'Loan simulator hidden')
    } catch (e) {
      toast.error(errorMessage(e, 'Could not change it'))
    } finally {
      setSwitching(false)
    }
  }
  const loanSwitch = meta?.user.admin ? financing ? (
    <p className="text-xs text-gray-500">Shown because Customer financing is on (Site Settings).</p>
  ) : (
    <label className="flex items-center gap-2 text-xs text-gray-600">
      <input type="checkbox" checked={loanOn} disabled={switching} onChange={(e) => setLoan(e.target.checked)} className="w-4 h-4 accent-empire-gold" />
      Show the loan simulator (admins)
    </label>
  ) : null
  return (
    <div className="space-y-8">
      <div>
        <BackButton />
        <h1 className="font-heading text-xl font-semibold text-empire-navy">Tools</h1>
        <p className="text-[11px] text-gray-500">Size a solar system from what the customer runs, then see how they can pay for it.</p>
      </div>
      <SolarNeeds canQuote={canQuote} attachText="Save on a lead (new or existing)"
        onAttach={canLead ? (s) => {
          setSim({ ...s, at: Date.now() })
          setTimeout(() => document.getElementById('attach-sim')?.scrollIntoView({ behavior: 'smooth', block: 'center' }), 50)
        } : undefined}
        onFinance={loanOn ? (p) => {
          setPreset({ ...p, at: Date.now() })
          setTimeout(() => document.getElementById('loan-simulator')?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 50)
        } : undefined} />
      {sim && (
        <div id="attach-sim" className="scroll-mt-20">
          <AttachToLead key={sim.at} what="solar energy audit" onClose={() => setSim(null)}
            newLeadExtra={{ package_interest: 'Custom' }}
            fields={{
              simulation: sim.summary.slice(0, 1500),
              load_list: JSON.stringify(sim.loads.slice(0, 80)),
              sim_quote: sim.custom_input ? JSON.stringify(sim.custom_input) : '',
            }} />
        </div>
      )}
      {loanOn ? (
        <div id="loan-simulator" className="scroll-mt-20 border-t border-gray-200 pt-6">
            {loanSwitch && <div className="mb-3">{loanSwitch}</div>}
          <LoanSimulator preset={preset} canLead={canLead} />
        </div>
      ) : (
        <div className="border-t border-gray-200 pt-4 space-y-2">
          <p className="text-[11px] text-gray-500">The loan simulator is turned off. An admin can turn it on here or in Settings (Pricing and finance).</p>
          {loanSwitch}
        </div>
      )}
    </div>
  )
}

function LoanSimulator({ preset, canLead }: { preset: (FinancePick & { at: number }) | null; canLead: boolean }) {
  const { data: meta, isLoading } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })

  const [pkg, setPkg] = useState('')
  const [customPrice, setCustomPrice] = useState('')
  const [discount, setDiscount] = useState('')
  const [depositPct, setDepositPct] = useState('60')
  const [months, setMonths] = useState('12')
  const [apr, setApr] = useState('25')
  const [addMaint, setAddMaint] = useState(true)
  const [maintFee, setMaintFee] = useState('')
  const [start, setStart] = useState(today())
  const [showSchedule, setShowSchedule] = useState(false)
  const [attach, setAttach] = useState<{ text: string; at: number } | null>(null)

  // Start from the company settings and the first package
  useEffect(() => {
    if (!meta) return
    const s = meta.settings
    setDepositPct(String(+(Number(s.minDeposit ?? 0.6) * 100).toFixed(2)))
    setMonths(String(s.termMonths ?? 12))
    setApr(String(+(Number(s.apr ?? 0.25) * 100).toFixed(2)))
    setAddMaint(String(s.maintInLoan ?? 'Yes').toLowerCase() === 'yes')
    if (meta.packages.length) setPkg(meta.packages[0].name)
  }, [meta])

  // "Finance this" in the solar needs simulator: its package, or a custom system at its price
  useEffect(() => {
    if (!preset || !meta) return
    if (preset.pkg && meta.packages.some((p) => p.name === preset.pkg)) setPkg(preset.pkg)
    else { setPkg(CUSTOM); setCustomPrice(String(Math.round(preset.price))) }
  }, [preset, meta])

  const selected = meta?.packages.find((p) => p.name === pkg)
  useEffect(() => {
    if (selected) setMaintFee(String(selected.maintFee ?? 0))
  }, [selected])

  // no VAT on solar equipment while Settings → VAT suspended is on (Nigeria Tax Act 2025), from its start date
  const vatOff = vatSuspendedOn(meta?.settings, today())
  const vatRate = vatOff ? 0 : Number(meta?.settings.vatRate ?? 0.075)
  const minDeposit = Number(meta?.settings.minDeposit ?? 0.6)
  const basePrice = pkg === CUSTOM ? Number(customPrice || 0) : selected?.cashPrice ?? 0
  const price = Math.max(0, basePrice - Number(discount || 0))
  const dep = Number(depositPct || 0) / 100
  const n = Math.min(60, Math.max(1, Math.round(Number(months || 1))))
  const rate = Number(apr || 0) / 100
  const maint = Number(maintFee || 0)

  const result = useMemo(
    () => simulate({ price, depositPct: dep, apr: rate, months: n, vatRate, maintenanceFee: maint, addMaintenance: addMaint, startDate: start }),
    [price, dep, rate, n, vatRate, maint, addMaint, start]
  )
  const compare = useMemo(
    () => TERMS.map((t) => ({ t, r: simulate({ price, depositPct: dep, apr: rate, months: t, vatRate, maintenanceFee: maint, addMaintenance: addMaint }) })),
    [price, dep, rate, vatRate, maint, addMaint]
  )

  if (isLoading || !meta) return <p className="text-sm text-gray-500">Loading…</p>

  const pkgLabel = pkg === CUSTOM ? 'Custom system' : pkg
  const salesSheet = meta.sheets.find((s) => s.name === 'Sales')
  const canStartSale = !!salesSheet?.canEdit && pkg !== '' && price > 0

  function summaryText() {
    return [
      `${meta!.settings.companyName || 'Empire International Limited'}: Own Your Power`,
      `${pkgLabel}: ${fmtMoney(price)} (${vatOff ? 'no VAT on solar equipment' : 'excl. VAT'})`,
      vatOff ? `Pay before installation: ${fmtMoney(result.upfront)} (${+(dep * 100).toFixed(2)}% deposit)`
        : `Pay before installation: ${fmtMoney(result.upfront)} (${+(dep * 100).toFixed(2)}% deposit ${fmtMoney(result.deposit)} + VAT ${fmtMoney(result.vat)})`,
      `Then ${n} monthly payments of ${fmtMoney(result.instalment)}`,
      `Interest: ${+(rate * 100).toFixed(2)}% a year on the reducing balance${result.maintenanceAdded ? `; includes year-1 maintenance ${fmtMoney(result.maintenanceAdded)}` : ''}`,
      `Total you pay: ${fmtMoney(result.totalPayable)} (cash price${vatOff ? '' : ' incl. VAT'}: ${fmtMoney(result.cashTotal)})`,
      'This is an estimate. Final terms depend on approval and the signed agreement.',
    ].join('\n')
  }



  const saleLink = () => {
    const pf: Record<string, any> = {
      sale_type: 'Financed',
      sale_date: today(),
      package: pkg === CUSTOM ? 'Custom' : pkg,
      deposit_override: dep !== minDeposit ? dep : '',
      term_override_months: n !== Number(meta.settings.termMonths ?? 12) ? n : '',
    }
    if (pkg === CUSTOM) pf.price_override_excl_vat = Number(customPrice || 0)
    if (Number(discount || 0) > 0) pf.discount = Number(discount)
    if (selected && maint !== Number(selected.maintFee)) pf.maintenance_fee_override = maint
    return `/staff/sheet/?s=Sales&new=1&pf=${encodeURIComponent(JSON.stringify(pf))}`
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const num = (set: (v: string) => void) => (e: any) => set(e.target.value.replace(/[^0-9.]/g, ''))
  const aprDiffers = Math.abs(rate - Number(meta.settings.apr ?? 0.25)) > 1e-9

  return (
    <div className="space-y-4">
      <div>
        <h2 className="font-heading text-lg font-semibold text-empire-navy">Loan simulator</h2>
        <p className="text-[11px] text-gray-500">Same maths as the Sales tab. Change any figure to see the effect.</p>
      </div>

      <section className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
        <label className="block">
          <span className="block text-xs font-medium text-gray-700 mb-1">Package</span>
          <select value={pkg} onChange={(e) => setPkg(e.target.value)} className={field}>
            {meta.packages.map((p) => <option key={p.name} value={p.name}>{p.name} · {fmtMoney(p.cashPrice)}</option>)}
            <option value={CUSTOM}>Custom system (enter price)</option>
          </select>
        </label>
        {pkg === CUSTOM && (
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">Custom price excl. VAT</span>
            <input inputMode="decimal" value={customPrice} onChange={num(setCustomPrice)} className={field} placeholder="₦" />
          </label>
        )}
        <div className="grid grid-cols-2 gap-3">
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">Discount (₦)</span>
            <input inputMode="decimal" value={discount} onChange={num(setDiscount)} className={field} placeholder="0" />
          </label>
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">Deposit %</span>
            <input inputMode="decimal" value={depositPct} onChange={num(setDepositPct)} className={field} />
          </label>
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">Term (months)</span>
            <input inputMode="numeric" value={months} onChange={num(setMonths)} className={field} />
          </label>
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">Interest % a year (APR)</span>
            <input inputMode="decimal" value={apr} onChange={num(setApr)} className={field} />
          </label>
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">Year-1 maintenance (₦)</span>
            <input inputMode="decimal" value={maintFee} onChange={num(setMaintFee)} className={field} />
          </label>
          <label className="block">
            <span className="block text-xs font-medium text-gray-700 mb-1">First instalment date</span>
            <input type="date" value={start} onChange={(e) => setStart(e.target.value)} className={field} />
          </label>
        </div>
        <label className="flex items-center gap-2 text-sm text-gray-700">
          <input type="checkbox" checked={addMaint} onChange={(e) => setAddMaint(e.target.checked)} className="w-4 h-4 accent-empire-gold" />
          Add year-1 maintenance to the loan
        </label>
        <div className="flex flex-wrap gap-1.5">
          {[0, 15, 20, 25, 30, 35].map((a) => (
            <button key={a} type="button" onClick={() => setApr(String(a))}
              className={`text-xs rounded-full border px-2.5 py-1 ${Number(apr) === a ? 'bg-empire-navy text-white border-empire-navy' : 'bg-white border-gray-200 text-gray-600'}`}>
              {a}% APR
            </button>
          ))}
        </div>
        {dep < minDeposit && (
          <p className="text-xs text-amber-700 bg-amber-50 border border-amber-200 rounded p-2">
            Below the company minimum deposit of {+(minDeposit * 100).toFixed(2)}%. An admin must approve this.
          </p>
        )}
        {aprDiffers && (
          <p className="text-xs text-gray-600 bg-gray-50 border border-gray-200 rounded p-2">
            The company rate is {+(Number(meta.settings.apr) * 100).toFixed(2)}%. Sales are recorded at the company rate unless an admin changes it in Settings.
          </p>
        )}
      </section>

      <section className="bg-empire-navy text-white rounded-lg p-4">
        <div className="text-xs text-gray-300">Monthly instalment</div>
        <div className="text-3xl font-semibold text-empire-gold">{fmtMoney(result.instalment)}</div>
        <div className="text-xs text-gray-300 mt-0.5">for {n} months, from {fmtDate(start)}</div>
        <dl className="mt-4 grid grid-cols-2 gap-x-3 gap-y-2 text-sm">
          <div><dt className="text-[11px] text-gray-300">Pay before installation</dt><dd className="font-semibold">{fmtMoney(result.upfront)}</dd></div>
          {vatOff
            ? <div><dt className="text-[11px] text-gray-300">Deposit (no VAT on solar equipment)</dt><dd>{fmtMoney(result.deposit)}</dd></div>
            : <div><dt className="text-[11px] text-gray-300">Deposit + VAT</dt><dd>{fmtMoney(result.deposit)} + {fmtMoney(result.vat)}</dd></div>}
          <div><dt className="text-[11px] text-gray-300">Amount financed</dt><dd>{fmtMoney(result.financed)}</dd></div>
          <div><dt className="text-[11px] text-gray-300">Total interest</dt><dd>{fmtMoney(result.totalInterest)}</dd></div>
          <div><dt className="text-[11px] text-gray-300">Total customer pays</dt><dd className="font-semibold">{fmtMoney(result.totalPayable)}</dd></div>
          <div><dt className="text-[11px] text-gray-300">{vatOff ? 'Cash price (no VAT)' : 'Cash price incl. VAT'}</dt><dd>{fmtMoney(result.cashTotal)}</dd></div>
        </dl>
        {result.maintenanceAdded > 0 && (
          <p className="text-[11px] text-gray-300 mt-3">Financed amount includes year-1 maintenance of {fmtMoney(result.maintenanceAdded)}.</p>
        )}
      </section>

      <div className="grid grid-cols-2 gap-2">
        <span className="flex items-center text-xs text-gray-600">Send the estimate below by WhatsApp, SMS or email</span>
        {canStartSale ? (
          <Link href={saleLink()} className="flex items-center justify-center gap-2 btn-gold py-2.5 text-sm">
            <ShoppingCart size={16} /> Start sale
          </Link>
        ) : (
          <span className="flex items-center justify-center text-[11px] text-gray-500 text-center">
            Sales staff can turn this into a sale
          </span>
        )}
      </div>

      {canLead && price > 0 && (
        <button type="button" onClick={() => setAttach({ text: summaryText(), at: Date.now() })}
          className="w-full flex items-center justify-center gap-2 rounded-md border border-empire-navy text-empire-navy py-2.5 text-sm font-semibold bg-white">
          <UserPlus size={16} /> Save this loan estimate on a lead
        </button>
      )}
      {attach && (
        <AttachToLead key={attach.at} what="loan simulation" onClose={() => setAttach(null)}
          newLeadExtra={{ package_interest: pkg === CUSTOM ? 'Custom' : pkg }}
          fields={{ loan_simulation: attach.text.slice(0, 1500) }} />
      )}

      <ShareButtons text={summaryText()} subject={`Empire solar finance estimate: ${pkgLabel}`} compact />

      <section>
        <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Compare terms</h2>
        <div className="bg-white rounded-lg border border-gray-100 overflow-hidden">
          <table className="w-full text-sm">
            <thead className="bg-gray-50 text-[11px] text-gray-500">
              <tr><th className="text-left px-3 py-2">Months</th><th className="text-right px-3 py-2">Monthly</th><th className="text-right px-3 py-2">Interest</th><th className="text-right px-3 py-2">Total</th></tr>
            </thead>
            <tbody>
              {compare.map(({ t, r }) => (
                <tr key={t} onClick={() => setMonths(String(t))}
                  className={`border-t border-gray-100 cursor-pointer ${t === n ? 'bg-empire-gold/10 font-semibold' : ''}`}>
                  <td className="px-3 py-2">{t}</td>
                  <td className="px-3 py-2 text-right">{fmtMoney(r.instalment)}</td>
                  <td className="px-3 py-2 text-right">{fmtMoney(r.totalInterest)}</td>
                  <td className="px-3 py-2 text-right">{fmtMoney(r.totalPayable)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className="text-[11px] text-gray-500 mt-1">Tap a row to use that term. The finance policy allows up to {meta.settings.termMonths ?? 12} months unless an admin approves longer.</p>
      </section>

      <section className="bg-white rounded-lg border border-gray-100">
        <button onClick={() => setShowSchedule(!showSchedule)} className="w-full flex items-center justify-between px-3 py-3 text-sm font-medium text-empire-navy">
          Repayment schedule ({result.schedule.length} payments)
          <ChevronDown size={16} className={`transition-transform ${showSchedule ? 'rotate-180' : ''}`} />
        </button>
        {showSchedule && (
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead className="bg-gray-50 text-gray-500">
                <tr><th className="text-left px-2 py-2">#</th><th className="text-left px-2 py-2">Due</th><th className="text-right px-2 py-2">Payment</th><th className="text-right px-2 py-2">Interest</th><th className="text-right px-2 py-2">Principal</th><th className="text-right px-2 py-2">Balance</th></tr>
              </thead>
              <tbody>
                {result.schedule.map((l) => (
                  <tr key={l.no} className="border-t border-gray-100">
                    <td className="px-2 py-1.5">{l.no}</td>
                    <td className="px-2 py-1.5 whitespace-nowrap">{fmtDate(l.date)}</td>
                    <td className="px-2 py-1.5 text-right">{fmtMoney(l.payment)}</td>
                    <td className="px-2 py-1.5 text-right">{fmtMoney(l.interest)}</td>
                    <td className="px-2 py-1.5 text-right">{fmtMoney(l.principal)}</td>
                    <td className="px-2 py-1.5 text-right">{fmtMoney(l.balance)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  )
}
