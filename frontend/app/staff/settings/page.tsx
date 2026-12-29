'use client'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { errorMessage, fmtMoney, getMeta, saveSettings } from '@/lib/ops'
import { BooksCard } from '@/components/ops/AccountsPanel'
import RenameEverywhere from '@/components/ops/RenameEverywhere'
import MailboxAdmin from '@/components/mail/MailboxAdmin'

type Field = { key: string; label: string; kind: 'text' | 'number' | 'percent' | 'yesno' | 'date' }

const GROUPS: { title: string; fields: Field[] }[] = [
  {
    title: 'Pricing and finance',
    fields: [
      { key: 'vatRate', label: 'VAT rate', kind: 'percent' },
      { key: 'vatSuspended', label: 'VAT suspended on solar equipment (Nigeria Tax Act 2025): no VAT on equipment and installation; maintenance and extended warranty still carry VAT', kind: 'yesno' },
      { key: 'vatSuspendedFrom', label: 'VAT suspended from (quotes, sales and invoices dated on or after this day)', kind: 'date' },
      { key: 'vatFilingDay', label: 'VAT return filing day (of the following month)', kind: 'number' },
      { key: 'markup', label: 'Markup on cost (cash price)', kind: 'percent' },
      { key: 'priceRounding', label: 'Price rounding (nearest ₦)', kind: 'number' },
      { key: 'minDeposit', label: 'Minimum deposit', kind: 'percent' },
      { key: 'apr', label: 'Interest rate per year (reducing balance)', kind: 'percent' },
      { key: 'termMonths', label: 'Standard loan term (months)', kind: 'number' },
      { key: 'maintInLoan', label: 'Add year-1 maintenance to the financed amount', kind: 'yesno' },
      { key: 'loanSimulator', label: 'Show the loan simulator on the Tools tab (No hides it and its "Finance this" button; saves at once). Always shown while Customer financing is on in Site Settings', kind: 'yesno' },
      { key: 'referralPct', label: 'Referral commission and bonus: rate on a referrer\'s first sales', kind: 'percent' },
      { key: 'referralTier2From', label: 'Referral: second rate starts when their sales total reaches (₦)', kind: 'number' },
      { key: 'referralPct2', label: 'Referral: second rate', kind: 'percent' },
      { key: 'referralTier3From', label: 'Referral: third rate starts when their sales total reaches (₦)', kind: 'number' },
      { key: 'referralPct3', label: 'Referral: third rate', kind: 'percent' },
      { key: 'marketerOverridePct', label: 'Marketer who brought in another marketer: override on the recruit\'s referred sales (on top of the recruit\'s commission)', kind: 'percent' },
      { key: 'paymentReminderDays', label: 'Payment reminders: days before a due date to remind the customer', kind: 'number' },
      { key: 'checkInDays', label: 'Customer check-ins: days after installation is completed (e.g. 7,30,90,180,365)', kind: 'text' },
      { key: 'graceDays', label: 'Late-payment grace period (days)', kind: 'number' },
      { key: 'defaultChargePct', label: 'Default charge per day (of each missed instalment)', kind: 'percent' },
    ],
  },
  {
    title: 'Installation split on customer printouts: the share of installation (SVC-INST / SVC-LO-e) each row takes, shown as free (should add up to 100%)',
    fields: [
      { key: 'installSplitPanels', label: 'Solar panels', kind: 'percent' },
      { key: 'installSplitInverter', label: 'Inverter', kind: 'percent' },
      { key: 'installSplitBattery', label: 'Battery', kind: 'percent' },
      { key: 'installSplitProtective', label: 'Inverter protective devices (lot)', kind: 'percent' },
      { key: 'installSplitCabling', label: 'Cabling (lot)', kind: 'percent' },
      { key: 'installSplitOther', label: 'Other accessories (lot)', kind: 'percent' },
    ],
  },
  {
    title: 'Suppliers and technicians',
    fields: [
      { key: 'supplierDepositPct', label: 'Supplier deposit on release', kind: 'percent' },
      { key: 'supplierCreditDays', label: 'Supplier credit days for the balance', kind: 'number' },
      { key: 'logisticsMin', label: 'PO logistics estimate: small delivery (₦)', kind: 'number' },
      { key: 'logisticsMax', label: 'PO logistics estimate: large delivery (₦)', kind: 'number' },
      { key: 'logisticsSmallUpTo', label: 'Small delivery: goods on the PO up to (₦)', kind: 'number' },
      { key: 'logisticsLargeFrom', label: 'Large delivery: goods on the PO from (₦)', kind: 'number' },
      { key: 'retentionPct', label: 'Technician fee retention', kind: 'percent' },
      { key: 'retentionDays', label: 'Retention period (days)', kind: 'number' },
    ],
  },
  {
    title: 'Bank charges (worked out on each bank transfer out; checked against the monthly bank statement)',
    fields: [
      { key: 'bankChargesFrom', label: 'Charge transfers from (date)', kind: 'date' },
      { key: 'bankFee1', label: 'CBN transfer fee: up to the first limit (₦)', kind: 'number' },
      { key: 'bankFeeTier1Max', label: 'First limit (₦)', kind: 'number' },
      { key: 'bankFee2', label: 'CBN transfer fee: up to the second limit (₦)', kind: 'number' },
      { key: 'bankFeeTier2Max', label: 'Second limit (₦)', kind: 'number' },
      { key: 'bankFee3', label: 'CBN transfer fee: above the second limit (₦)', kind: 'number' },
      { key: 'bankFeeVatRate', label: 'VAT on bank fees', kind: 'percent' },
      { key: 'stampDuty', label: 'Stamp duty per transfer (₦; sender pays, not on salaries)', kind: 'number' },
      { key: 'stampDutyFrom', label: 'Stamp duty on transfers of this amount or more (₦)', kind: 'number' },
      { key: 'cyberLevy', label: 'Cybersecurity Levy on transfers', kind: 'yesno' },
      { key: 'cyberLevyPct', label: 'Cybersecurity Levy rate', kind: 'percent' },
    ],
  },
  {
    title: 'Shutdown boxes (financed solar systems; codes go to each box\'s SIM through Simbase)',
    fields: [
      { key: 'boxAutoSend', label: 'Send power codes to the boxes automatically (every 15 minutes, when what a box should be changes). No: Finance, a manager or an admin presses "Send the power code now" on each box', kind: 'yesno' },
      { key: 'boxDailyCheck', label: 'Ask each box in use its state once a day (from 9am, one SMS per box). A box that lost its power forgets its state: approvers are told, and with automatic sending on the code is sent again', kind: 'yesno' },
    ],
  },
  {
    title: 'Alerts and reporting',
    fields: [
      { key: 'reportingYear', label: 'Reporting year', kind: 'number' },
      { key: 'warrantyAlertDays', label: 'Warranty "expiring soon" alert (days)', kind: 'number' },
      { key: 'maintAlertDays', label: 'Maintenance alert window (days)', kind: 'number' },
      { key: 'pdcAlertDays', label: 'Post-dated cheque alert window (days)', kind: 'number' },
    ],
  },
  {
    title: 'Accounts and Audit department',
    fields: [
      { key: 'accountsPayroll', label: 'Hand payroll to Accounts and Audit (they see and run both payrolls, payslips and the Payroll report)', kind: 'yesno' },
      { key: 'accountsReviewLimit', label: 'Flag expenses of this amount or more for review (₦)', kind: 'number' },
    ],
  },
  {
    title: 'Company details (on documents)',
    fields: [
      { key: 'companyName', label: 'Company name', kind: 'text' },
      { key: 'rcNumber', label: 'RC number', kind: 'text' },
      { key: 'address', label: 'Address', kind: 'text' },
      { key: 'phone', label: 'Phone', kind: 'text' },
      { key: 'email', label: 'Email', kind: 'text' },
      { key: 'bankName', label: 'Bank name', kind: 'text' },
      { key: 'accountName', label: 'Account name', kind: 'text' },
      { key: 'accountNumber', label: 'Account number', kind: 'text' },
    ],
  },
]

export default function SettingsPage() {
  const qc = useQueryClient()
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const [form, setForm] = useState<Record<string, string>>({})
  // Solarcare extended warranty rates (the workbook's Warranty_Rates tab)
  const [pkgRates, setPkgRates] = useState<Record<string, { annual: string; prepaid5: string; prepaid10: string }>>({})
  const [perM, setPerM] = useState<string[]>([])
  const [annualPerM, setAnnualPerM] = useState('')
  const [ewRounding, setEwRounding] = useState('')
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!meta) return
    const f: Record<string, string> = {}
    for (const g of GROUPS) for (const fd of g.fields) {
      const v = meta.settings[fd.key]
      f[fd.key] = v === null || v === undefined ? '' : fd.kind === 'percent' ? String(+(Number(v) * 100).toFixed(4)) : String(v)
    }
    setForm(f)
    const s = meta.settings as Record<string, any>
    const pr: Record<string, { annual: string; prepaid5: string; prepaid10: string }> = {}
    for (const [name, v] of Object.entries((s.ewPackageRates || {}) as Record<string, any>))
      pr[name] = { annual: String(v?.annual ?? ''), prepaid5: String(v?.prepaid5 ?? ''), prepaid10: String(v?.prepaid10 ?? '') }
    setPkgRates(pr)
    setPerM(Array.from({ length: 10 }, (_, i) => String((s.ewPrepaidPerMillion || [])[i] ?? '')))
    setAnnualPerM(String(s.ewAnnualPerMillion ?? ''))
    setEwRounding(String(s.ewRounding ?? ''))
  }, [meta])

  if (!meta) return <p className="text-sm text-gray-500">Loading…</p>
  if (!meta.user.admin) return <p className="text-sm text-gray-600">Only admins can change settings.</p>

  async function save(e: React.FormEvent) {
    e.preventDefault()
    const body: Record<string, any> = {}
    for (const g of GROUPS) for (const fd of g.fields) {
      const s = (form[fd.key] ?? '').trim()
      if (fd.kind === 'percent') body[fd.key] = s === '' ? null : Number(s) / 100
      else if (fd.kind === 'number') body[fd.key] = s === '' ? null : Number(s)
      else body[fd.key] = s
    }
    const n = (v: string) => (v.trim() === '' ? 0 : Number(v.replace(/,/g, '')))
    body.ewPackageRates = Object.fromEntries(Object.entries(pkgRates).map(([name, v]) =>
      [name, { annual: n(v.annual), prepaid5: n(v.prepaid5), prepaid10: n(v.prepaid10) }]))
    body.ewPrepaidPerMillion = perM.map(n)
    body.ewAnnualPerMillion = n(annualPerM)
    body.ewRounding = n(ewRounding) || 100
    setSaving(true)
    try {
      await saveSettings(body)
      await qc.invalidateQueries()
      toast.success('Settings saved. Prices and balances have been recalculated.')
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save settings'))
    } finally {
      setSaving(false)
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'

  return (
    <>
    <form onSubmit={save} className="space-y-5">
      <section>
        <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Package cash prices (now)</h2>
        <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
          {meta.packages.map((p) => (
            <div key={p.name} className="flex items-center justify-between px-4 py-2.5 text-sm">
              <span>{p.name}</span>
              <span className="font-medium text-empire-navy">{fmtMoney(p.cashPrice)}</span>
            </div>
          ))}
        </div>
        <p className="text-xs text-gray-500 mt-1">Worked out from Items costs, the Package BOM and the markup, as in the workbook.</p>
      </section>

      <section>
        <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Closed months</h2>
        <BooksCard />
        <p className="text-xs text-gray-500 mt-1">Accounts and Audit closes each month after checking it. Only admins can reopen a month.</p>
      </section>

      {GROUPS.map((g) => (
        <section key={g.title}>
          <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">{g.title}</h2>
          <div className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
            {g.fields.map((fd) => (
              <label key={fd.key} className="block">
                <span className="block text-xs font-medium text-gray-700 mb-1">{fd.label}</span>
                {fd.kind === 'yesno' ? (
                  <select value={form[fd.key] || ''} className={field} onChange={(e) => {
                    const next = { ...form, [fd.key]: e.target.value }
                    // turning VAT suspension on: start it today unless a day is already set, so documents already sent keep their VAT
                    if (fd.key === 'vatSuspended' && e.target.value === 'Yes' && !next.vatSuspendedFrom) next.vatSuspendedFrom = new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10)
                    setForm(next)
                    // the loan simulator switch takes effect at once, without the Save button
                    if (fd.key === 'loanSimulator') saveSettings({ loanSimulator: e.target.value })
                      .then(() => { qc.invalidateQueries({ queryKey: ['ops-meta'] }); toast.success(`Loan simulator ${e.target.value === 'No' ? 'hidden' : 'shown'} on the Tools tab`) })
                      .catch((err) => toast.error(errorMessage(err, 'Could not change it')))
                  }}>
                    <option value="Yes">Yes</option>
                    <option value="No">No</option>
                  </select>
                ) : fd.kind === 'date' ? (
                  <input type="date" value={form[fd.key] || ''} onChange={(e) => setForm({ ...form, [fd.key]: e.target.value })} className={field} />
                ) : (
                  <div className="relative">
                    <input value={form[fd.key] || ''} onChange={(e) => setForm({ ...form, [fd.key]: e.target.value })}
                      inputMode={fd.kind === 'text' ? undefined : 'decimal'} className={`${field} ${fd.kind === 'percent' ? 'pr-8' : ''}`} />
                    {fd.kind === 'percent' && <span className="absolute right-3 top-1/2 -translate-y-1/2 text-gray-400 text-sm">%</span>}
                  </div>
                )}
              </label>
            ))}
          </div>
        </section>
      ))}

      <section>
        <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Extended warranty (Solarcare) rates</h2>
        <div className="bg-white rounded-lg border border-gray-100 p-3 space-y-4">
          <p className="text-xs text-gray-500">Prices excl. VAT, as on the workbook&apos;s Warranty_Rates tab. A standard package uses its own row; a Custom system, a typed covered value or any other prepaid term uses the rates per ₦1m below.</p>
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead><tr className="text-left text-gray-500">
                <th className="py-1 pr-2 font-medium">Package</th><th className="py-1 px-1 font-medium">Annual (year 1) ₦</th>
                <th className="py-1 px-1 font-medium">Prepaid 5 years ₦</th><th className="py-1 px-1 font-medium">Prepaid 10 years ₦</th>
              </tr></thead>
              <tbody>
                {Object.entries(pkgRates).map(([name, v]) => (
                  <tr key={name}>
                    <td className="py-1 pr-2 whitespace-nowrap">{name}</td>
                    {(['annual', 'prepaid5', 'prepaid10'] as const).map((k) => (
                      <td key={k} className="py-1 px-1">
                        <input inputMode="numeric" value={v[k]} className={field}
                          onChange={(e) => setPkgRates({ ...pkgRates, [name]: { ...v, [k]: e.target.value.replace(/[^0-9.]/g, '') } })} />
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div>
            <span className="block text-xs font-medium text-gray-700 mb-1">Prepaid price per ₦1m of covered value, by term (₦)</span>
            <div className="grid grid-cols-5 gap-2">
              {perM.map((v, i) => (
                <label key={i} className="block">
                  <span className="block text-[11px] text-gray-500">{i + 1} yr{i ? 's' : ''}</span>
                  <input inputMode="numeric" value={v} className={field}
                    onChange={(e) => setPerM(perM.map((x, j) => (j === i ? e.target.value.replace(/[^0-9.]/g, '') : x)))} />
                </label>
              ))}
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <label className="block"><span className="block text-xs font-medium text-gray-700 mb-1">Annual (year 1) price per ₦1m (₦)</span>
              <input inputMode="numeric" value={annualPerM} onChange={(e) => setAnnualPerM(e.target.value.replace(/[^0-9.]/g, ''))} className={field} />
            </label>
            <label className="block"><span className="block text-xs font-medium text-gray-700 mb-1">Round warranty prices up to the nearest (₦)</span>
              <input inputMode="numeric" value={ewRounding} onChange={(e) => setEwRounding(e.target.value.replace(/[^0-9.]/g, ''))} className={field} />
            </label>
          </div>
        </div>
      </section>

      <button type="submit" disabled={saving} className="btn-gold w-full">{saving ? 'Saving…' : 'Save settings'}</button>
    </form>
    <RenameEverywhere />
    <div className="mt-5"><MailboxAdmin /></div>
    </>
  )
}
