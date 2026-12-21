'use client'
import { Suspense, useEffect, useState } from 'react'
import { useRouter, useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { TrendingUp } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, getMeta, saveSettings, type OpsMeta } from '@/lib/ops'
import ReportView from '@/components/ops/ReportView'
import OpsSheetTable from '@/components/admin/OpsSheetTable'
import { cn } from '@/lib/utils'

/*
 * Company performance: "Empire International Accounts 2026" worked out live from the solar (Green Energy)
 * and Automobile tabs, plus the company-level entries that are in neither business.
 */

const VIEWS = [
  { id: 'report', label: 'Performance' },
  { id: 'entries', label: 'Other entries', sheet: 'Company_Entries',
    columns: ['entry_no', 'date', 'type', 'category', 'description', 'amount_excl_vat', 'vat', 'total_incl_vat'],
    note: 'Income and costs not already in either business (audit fees, CAC filing, head-office rent, bank interest received). Do not repeat items from the business tabs.' },
  { id: 'vat', label: 'VAT paid to NRS', sheet: 'Company_VAT_Payments',
    columns: ['payment_no', 'vat_month', 'amount_paid', 'date_paid', 'receipt_ref', 'notes'],
    note: 'One VAT return for the whole company: record each payment against the month it pays.' },
  { id: 'tax', label: 'Income tax paid to NRS', sheet: 'Company_Tax_Payments',
    columns: ['payment_no', 'tax_year', 'amount_paid', 'date_paid', 'receipt_ref', 'notes'],
    note: 'Company income tax paid to NRS: record each payment with the tax year (the year of the profits) it pays.' },
  { id: 'assets', label: 'Fixed assets', sheet: 'Company_Fixed_Assets',
    columns: ['asset_no', 'date_acquired', 'description', 'business', 'cost', 'date_disposed', 'notes'],
    note: 'Vehicles, equipment, land and buildings the company owns. Their total cost decides, with turnover, whether the company is small for income tax. Fill in the date sold or written off when an asset goes.' },
  { id: 'cash', label: 'Cash balances', sheet: 'Company_Cash',
    columns: ['entry_no', 'date', 'business', 'kind', 'amount', 'notes'],
    note: 'Bank and cash-in-hand balances for the Position: the latest entry for each business counts.' },
  { id: 'settings', label: 'Settings' },
] as const

export default function PerformancePage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <Performance />
    </Suspense>
  )
}

function Performance() {
  const sp = useSearchParams()
  const router = useRouter()
  const view = VIEWS.find((v) => v.id === sp.get('v')) || VIEWS[0]
  const { data: meta, isLoading, error } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })

  return (
    <div className="space-y-5">
      <div>
        <h1 className="font-heading text-2xl font-bold text-empire-navy flex items-center gap-2"><TrendingUp className="text-empire-gold" /> Company Performance</h1>
        <p className="text-sm text-gray-500">Green Energy and Automobile together, as in the Accounts 2026 workbook: summary, income statement, VAT and financial position.</p>
      </div>

      <div className="flex flex-wrap gap-1 border-b border-gray-200 print:hidden">
        {VIEWS.map((v) => (
          <button key={v.id} onClick={() => router.replace(`/admin/performance/?v=${v.id}`)}
            className={cn('px-3 py-2 text-sm font-medium border-b-2 -mb-px',
              v.id === view.id ? 'border-empire-gold text-empire-navy' : 'border-transparent text-gray-500 hover:text-empire-navy')}>
            {v.label}
          </button>
        ))}
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {error && <p className="text-sm text-red-600">{errorMessage(error, 'Could not load')}</p>}
      {view.id === 'report' && <ReportView id="company_performance" />}
      {meta && 'sheet' in view && <OpsSheetTable meta={meta} sheetName={view.sheet} columns={[...view.columns]} note={view.note} />}
      {meta && view.id === 'settings' && <CompanySettings meta={meta} />}
    </div>
  )
}


const TAX_FIELDS: { key: string; label: string; percent?: boolean; hint?: string }[] = [
  { key: 'citSmallRate', label: 'Small company income tax rate (%)', percent: true, hint: '0% under the Nigeria Tax Act 2025' },
  { key: 'citLargeRate', label: 'Large company income tax rate (%)', percent: true, hint: '30% for every company that is not small' },
  { key: 'citTurnoverLimit', label: 'Small company: gross turnover limit (₦)', hint: 'Small only if the year\'s turnover is at or below this...' },
  { key: 'citFixedAssetsLimit', label: 'Small company: fixed assets limit (₦)', hint: '...and fixed assets (Fixed assets tab, at cost) are at or below this' },
]

function CompanySettings({ meta }: { meta: OpsMeta }) {
  const qc = useQueryClient()
  const [vals, setVals] = useState<Record<string, string>>({})
  const [saving, setSaving] = useState(false)
  useEffect(() => {
    const v: Record<string, string> = { reportingYear: String(meta.settings.reportingYear ?? '') }
    for (const f of TAX_FIELDS) {
      const raw = meta.settings[f.key]
      v[f.key] = raw === undefined || raw === null ? '' : f.percent ? String(+(Number(raw) * 100).toFixed(4)) : String(raw)
    }
    setVals(v)
  }, [meta])

  async function save() {
    const y = Number(vals.reportingYear)
    if (!Number.isInteger(y) || y < 2000) { toast.error('Reporting year must be a year, e.g. 2026'); return }
    const body: Record<string, any> = { reportingYear: y }
    for (const f of TAX_FIELDS) {
      const n = Number(String(vals[f.key] ?? '').replace(/,/g, ''))
      if (vals[f.key] === '' || Number.isNaN(n) || n < 0 || (f.percent && n > 100)) { toast.error(`${f.label}: enter a number`); return }
      body[f.key] = f.percent ? n / 100 : n
    }
    setSaving(true)
    try {
      await saveSettings(body)
      toast.success('Settings saved')
      qc.invalidateQueries({ queryKey: ['ops-meta'] })
      qc.invalidateQueries({ queryKey: ['ops-report'] })
      qc.invalidateQueries({ queryKey: ['admin-alerts'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not save'))
    } finally {
      setSaving(false)
    }
  }

  const input = (key: string, label: string, hint?: string, numeric = false) => (
    <label key={key} className="block">
      <span className="block text-sm font-medium text-gray-700">{label}</span>
      <input value={vals[key] ?? ''} onChange={(e) => setVals({ ...vals, [key]: e.target.value })} inputMode={numeric ? 'numeric' : 'decimal'}
        className="mt-1 w-full border border-gray-200 rounded-md px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
      {hint && <span className="block text-xs text-gray-500 mt-1">{hint}</span>}
    </label>
  )

  return (
    <div className="bg-white rounded-xl border border-gray-100 shadow-sm p-5 max-w-xl space-y-4">
      <h2 className="font-heading font-semibold text-empire-navy">Accounts settings</h2>
      {input('reportingYear', 'Financial (reporting) year', 'Shared with the solar app and Automobile: all three show January to December of this year.', true)}
      <h3 className="font-heading text-sm font-semibold text-empire-navy pt-2">Company income tax (Nigeria Tax Act 2025)</h3>
      {TAX_FIELDS.map((f) => input(f.key, f.label, f.hint))}
      <p className="text-xs text-gray-500">
        The company is small (0%) when both turnover and fixed assets are within the limits; otherwise 30%. Admins are notified
        (bell at the top) when either limit is passed, and from 80% of a limit. Confirm with your tax adviser.
      </p>
      <button onClick={save} disabled={saving} className="bg-empire-navy text-white text-sm font-semibold rounded-md px-4 py-2 disabled:opacity-50">
        {saving ? 'Saving…' : 'Save settings'}
      </button>
    </div>
  )
}
