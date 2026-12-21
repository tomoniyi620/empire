'use client'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { errorMessage, getMeta, saveSettings, type OpsMeta } from '@/lib/ops'

/** Settings tab of the Empire Auto workbook: rates, terms and the company details printed on documents. */
type Field = { key: string; label: string; kind: 'number' | 'percent' | 'text' | 'yesno' | 'date'; hint?: string }

const GROUPS: { title: string; fields: Field[] }[] = [
  {
    title: 'Rates and terms', fields: [
      { key: 'autoFxRate', label: 'Default exchange rate (₦ per $1)', kind: 'number', hint: 'Used when a car or supplier payment has no rate of its own' },
      { key: 'autoVatRate', label: 'VAT rate (%)', kind: 'percent' },
      { key: 'autoVatOff', label: 'Stop charging VAT (car sales, quotations, invoices and fleet management fees)', kind: 'yesno', hint: 'Each row can still be switched on or off, and a super admin can still type a VAT override on any row' },
      { key: 'autoVatOffFrom', label: 'No VAT from (documents dated on or after this day; blank = all)', kind: 'date' },
      { key: 'autoQuoteValidDays', label: 'Quote valid for (days)', kind: 'number' },
      { key: 'autoInvoiceTermsDays', label: 'Invoice payment terms (days)', kind: 'number' },
      { key: 'autoDepreciationPct', label: 'Car depreciation a year (%, reducing balance)', kind: 'percent', hint: 'Used by Business insights for fleet cars and cars in stock' },
      { key: 'autoNormalKmPerMonth', label: 'Normal use (km a month)', kind: 'number', hint: 'Kilometres above this add wear to depreciation' },
      { key: 'autoExtraKmCost', label: 'Wear for each km above normal use (₦)', kind: 'number' },
      { key: 'autoSlowCarDays', label: 'A car for sale is slow after (days in stock)', kind: 'number' },
      { key: 'autoMoneyCostPct', label: 'Cost of money tied up in a car (% a year)', kind: 'percent', hint: 'What the money could earn or costs to borrow: counted while a car waits to be sold' },
      { key: 'reportingYear', label: 'Reporting year', kind: 'number', hint: 'Shared with the solar app: profitability and VAT show January to December of this year' },
    ],
  },
  {
    title: 'Company details (printed on quotes, invoices and receipts)', fields: [
      { key: 'autoCompanyName', label: 'Company name', kind: 'text' },
      { key: 'autoRcNumber', label: 'RC number', kind: 'text' },
      { key: 'autoAddress', label: 'Address', kind: 'text' },
      { key: 'autoPhone', label: 'Phone', kind: 'text' },
      { key: 'autoEmail', label: 'Email', kind: 'text' },
      { key: 'autoBankName', label: 'Bank', kind: 'text' },
      { key: 'autoAccountName', label: 'Account name', kind: 'text' },
      { key: 'autoAccountNumber', label: 'Account number', kind: 'text' },
    ],
  },
]
const FIELDS = GROUPS.flatMap((g) => g.fields)

export default function AutoSettingsPage() {
  const { data: meta, isLoading } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  if (isLoading || !meta) return <p className="text-sm text-gray-500">Loading…</p>
  return <SettingsForm meta={meta} />
}

function SettingsForm({ meta }: { meta: OpsMeta }) {
  const qc = useQueryClient()
  const [vals, setVals] = useState<Record<string, string>>({})
  const [saving, setSaving] = useState(false)
  useEffect(() => {
    const v: Record<string, string> = {}
    for (const f of FIELDS) {
      const raw = meta.settings[f.key]
      v[f.key] = raw === undefined || raw === null ? '' : f.kind === 'percent' ? String(+(Number(raw) * 100).toFixed(4)) : String(raw)
    }
    setVals(v)
  }, [meta])

  async function save(e: React.FormEvent) {
    e.preventDefault()
    const body: Record<string, any> = {}
    for (const f of FIELDS) {
      const raw = (vals[f.key] ?? '').trim()
      if (f.kind === 'text' || f.kind === 'yesno' || f.kind === 'date') { body[f.key] = f.kind === 'yesno' ? (raw || 'No') : raw; continue }
      const n = Number(raw)
      if (raw === '' || Number.isNaN(n)) { toast.error(`${f.label} must be a number`); return }
      body[f.key] = f.kind === 'percent' ? n / 100 : n
    }
    setSaving(true)
    try {
      await saveSettings(body)
      toast.success('Settings saved')
      qc.invalidateQueries({ queryKey: ['ops-meta'] })
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
      qc.invalidateQueries({ queryKey: ['ops-report'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save'))
    } finally {
      setSaving(false)
    }
  }

  return (
    <form onSubmit={save} className="space-y-5">
      {GROUPS.map((g) => (
        <section key={g.title} className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
          <h2 className="text-sm font-semibold text-empire-navy">{g.title}</h2>
          {g.fields.map((f) => (
            <label key={f.key} className="block">
              <span className="block text-xs font-medium text-gray-700 mb-1">{f.label}</span>
              {f.kind === 'yesno' ? (
                <select value={vals[f.key] || 'No'} onChange={(e) => {
                  const next = { ...vals, [f.key]: e.target.value }
                  // switching VAT off starts today unless a day is already set
                  if (f.key === 'autoVatOff' && e.target.value === 'Yes' && !next.autoVatOffFrom)
                    next.autoVatOffFrom = new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10)
                  setVals(next)
                }}
                  className="w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold">
                  <option>No</option><option>Yes</option>
                </select>
              ) : (
                <input value={vals[f.key] ?? ''} onChange={(e) => setVals({ ...vals, [f.key]: e.target.value })}
                  type={f.kind === 'date' ? 'date' : 'text'} inputMode={f.kind === 'text' || f.kind === 'date' ? undefined : 'decimal'}
                  className="w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold" />
              )}
              {f.hint && <span className="block text-[11px] text-gray-500 mt-1">{f.hint}</span>}
            </label>
          ))}
        </section>
      ))}
      <button type="submit" disabled={saving}
        className="w-full bg-empire-navy text-white text-sm font-semibold rounded-md px-4 py-3 disabled:opacity-50">
        {saving ? 'Saving…' : 'Save settings'}
      </button>
    </form>
  )
}
