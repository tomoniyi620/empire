'use client'
import { Suspense, useEffect, useState } from 'react'
import { useRouter, useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Lightbulb } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, getMeta, saveSettings, type OpsMeta } from '@/lib/ops'
import ReportView from '@/components/ops/ReportView'
import OpsSheetTable from '@/components/admin/OpsSheetTable'
import PricingPanel from '@/components/admin/PricingPanel'
import { cn } from '@/lib/utils'
import api from '@/lib/api'

/*
 * Business insights and projections: sales trend, what to focus on, money that is late, the market and the
 * next 3 months, for the solar and automobile businesses. Its switches and the monthly market figures live here too.
 */

const VIEWS = [
  { id: 'insights', label: 'Insights and projections' },
  { id: 'market', label: 'Market figures', sheet: 'Market_Indicators',
    columns: ['entry_no', 'month', 'usd_rate', 'rate_date', 'inflation_pct', 'petrol_price', 'diesel_price', 'figures_source', 'notes'],
    note: 'One row a month, filled in by itself each morning: the naira to dollar rate from the CBN; inflation and petrol and diesel prices from the NBS releases as reported in the news (and NNPC pump price changes in Abuja). A figure you type is never replaced. If a month is still missing on the 18th, you get a reminder.' },
  { id: 'power', label: 'Solar and power sector', sheet: 'Power_Sector_Watch',
    columns: ['date', 'headline', 'topic', 'impact', 'advice', 'status', 'source', 'link', 'notes'],
    note: 'Headlines from news feeds each morning (Nairametrics energy, Premium Times business), kept when they touch solar, renewable energy, electricity tariffs or the grid, with what they mean for us. Set the status once read; add your own items too.' },
  { id: 'pricing', label: 'Pricing' },
  { id: 'competitors', label: 'Competitor prices', sheet: 'Competitor_Prices',
    columns: ['competitor_no', 'date_seen', 'competitor', 'location', 'what_it_is', 'inverter_kva', 'battery_kwh', 'panels_kwp', 'price', 'price_vat', 'closest_package', 'our_build', 'our_price', 'we_are', 'their_per_kwh', 'our_per_kwh', 'source', 'source_link'],
    note: 'Found by themselves every 4 weeks, on a Monday (or press Find prices now): listings from Nigerian installers and shops near our package sizes, each kept only when its price is on the page itself. Add prices you see elsewhere too (Instagram, a flier, what a customer told you): type the system size and the price as listed. The app prices the same size as a custom quote (the inverter, batteries and panels for that size, plus the other parts of our closest package, installation and markup) and compares on the same VAT basis; the Pricing tab and the advice use the last 6 months.' },
  { id: 'staff', label: 'Who is working' },
  { id: 'settings', label: 'Settings' },
] as const

const eqNo = (v: any) => String(v ?? '').trim().toLowerCase() === 'no'

/** Figures the market advice works with. */
const NUMBERS: { key: string; label: string; hint: string }[] = [
  { key: 'costsAtUsdRate', label: 'Naira to $1 when standard costs were last priced', hint: '0 = compare with 3 months ago. Set it when you update Items costs.' },
  { key: 'genHoursPerDay', label: 'Generator hours a day (typical customer)', hint: 'For the generator-cost and payback figures.' },
  { key: 'genPetrolLitresPerHour', label: 'Petrol generator, litres an hour', hint: 'A small home generator burns about 1 litre an hour.' },
  { key: 'genDieselLitresPerHour', label: 'Diesel generator, litres an hour', hint: 'A business generator burns about 2 to 3 litres an hour.' },
  { key: 'genServicePerMonth', label: 'Generator servicing a month (₦)', hint: 'Oil, plugs, filters and repairs, for the quote comparison.' },
  { key: 'gridTariffPerKwh', label: 'Grid tariff, ₦ per kWh (Band A)', hint: 'For the grid bill on the quote comparison.' },
]

/** The Business insights switches: the dashboard, which business it covers, and its market and projection parts. */
const SWITCHES: { key: string; label: string }[] = [
  { key: 'insightsOn', label: 'Business insights dashboard' },
  { key: 'insightsSolar', label: 'Include the solar business' },
  { key: 'insightsAuto', label: 'Include the automobile business' },
  { key: 'insightsMarketOn', label: 'Market: inflation, naira to dollar and fuel prices, and what they mean for us' },
  { key: 'marketFeedOn', label: 'Fill in the naira to dollar rate every morning (CBN)' },
  { key: 'powerWatchOn', label: 'Solar and power sector watch (news each morning, with advice)' },
  { key: 'quoteRunningCostsOn', label: 'On quotes: what the customer spends on a generator and the grid, and when solar pays for itself' },
  { key: 'insightsProjectionsOn', label: 'Projections: sales and money due in over the next 3 months' },
  { key: 'competitorAutoOn', label: 'Find competitor prices on the web every 4 weeks (Claude; the price is checked on each page)' },
  { key: 'competitivenessOn', label: 'Pricing and competitiveness: markup, market prices, when to raise or cut prices and when to run a promotion' },
  { key: 'staffCheckInOn', label: 'Staff check-in: who is working (and a message to admins on the 1st of each month)' },
  { key: 'followUpRemindersOn', label: 'Morning reminder to each person with follow-ups due (leads, quotes, prospects, maintenance)' },
]

export default function InsightsPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <Insights />
    </Suspense>
  )
}

function Insights() {
  const sp = useSearchParams()
  const router = useRouter()
  const view = VIEWS.find((v) => v.id === sp.get('v')) || VIEWS[0]
  const { data: meta, isLoading, error } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })

  return (
    <div className="space-y-5">
      <div>
        <h1 className="font-heading text-2xl font-bold text-empire-navy flex items-center gap-2"><Lightbulb className="text-empire-gold" /> Business Insights and Projections</h1>
        <p className="text-sm text-gray-500">Sales trend, what to focus on, money that is late, the market and the next 3 months, worked out live from both businesses.</p>
      </div>

      <div className="flex flex-wrap gap-1 border-b border-gray-200 print:hidden">
        {VIEWS.map((v) => (
          <button key={v.id} onClick={() => router.replace(`/admin/insights/?v=${v.id}`)}
            className={cn('px-3 py-2 text-sm font-medium border-b-2 -mb-px',
              v.id === view.id ? 'border-empire-gold text-empire-navy' : 'border-transparent text-gray-500 hover:text-empire-navy')}>
            {v.label}
          </button>
        ))}
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {error && <p className="text-sm text-red-600">{errorMessage(error, 'Could not load')}</p>}
      {meta && view.id === 'insights' && (eqNo(meta.settings.insightsOn)
        ? <p className="text-sm text-gray-600 bg-white border rounded-lg p-4">The dashboard is switched off. Turn it on in Settings.</p>
        : <ReportView id="business_insights" />)}
      {meta && view.id === 'pricing' && <PricingPanel />}
      {meta && view.id === 'staff' && <ReportView id="staff_checkin" />}
      {meta && view.id === 'competitors' && <FindPrices meta={meta} />}
      {meta && 'sheet' in view && <OpsSheetTable meta={meta} sheetName={view.sheet} columns={[...view.columns]} note={view.note} />}
      {meta && view.id === 'settings' && <Switches meta={meta} />}
    </div>
  )
}

type ScoutStatus = { on: boolean; configured: boolean; running: boolean; next?: string; last: { at?: string; message?: string } }

/** Competitor prices found on the web: the last search and a button to search now. */
function FindPrices({ meta }: { meta: OpsMeta }) {
  const qc = useQueryClient()
  const mondayOn = !eqNo(meta.settings.competitorAutoOn)
  const [toggling, setToggling] = useState(false)
  async function toggleAuto() {
    setToggling(true)
    try {
      await saveSettings({ competitorAutoOn: mondayOn ? 'No' : 'Yes' })
      toast.success(mondayOn ? 'The 4-weekly search is switched off' : 'The 4-weekly search is switched on')
      await qc.invalidateQueries({ queryKey: ['ops-meta'] })
      refetch()
    } catch (e) {
      toast.error(errorMessage(e, 'Could not save'))
    } finally {
      setToggling(false)
    }
  }
  const { data, refetch } = useQuery({
    queryKey: ['competitor-scout'],
    queryFn: async () => (await api.get<ScoutStatus>('/assistant/competitor-prices')).data,
    refetchInterval: (q) => (q.state.data?.running ? 15000 : false),
  })
  const [busy, setBusy] = useState(false)
  const wasRunning = data?.running
  useEffect(() => {
    if (wasRunning === false) qc.invalidateQueries({ queryKey: ['ops-rows'] })
  }, [wasRunning, qc])
  async function find() {
    setBusy(true)
    try {
      await api.post('/assistant/competitor-prices/find')
      toast.success('Looking for prices: this takes a few minutes, and you will get a notice')
      refetch()
    } catch (e) {
      toast.error(errorMessage(e, 'Could not start the search'))
    } finally {
      setBusy(false)
    }
  }
  if (!data) return null
  return (
    <div className="bg-white rounded-xl border border-gray-100 shadow-sm p-4 flex flex-wrap items-center gap-3 text-sm">
      <div className="flex-1 min-w-[16rem] text-gray-600">
        {!data.configured ? 'Needs the super intelligence key to search the web.'
          : data.running ? 'Looking for prices now…'
          : data.last?.message ? <>Last search {data.last.at?.replace('T', ' ')}: {data.last.message}</>
          : data.on ? 'Searches by itself every 4 weeks.' : 'The 4-weekly search is switched off; you can still search now.'}
        {data.on && data.configured && !data.running && data.next && <> Next search: Monday {data.next}.</>}
      </div>
      <label className="flex items-center gap-2 text-gray-700">
        <span>Search every 4 weeks</span>
        <button type="button" role="switch" aria-checked={mondayOn} aria-label="Search every 4 weeks"
          onClick={toggleAuto} disabled={toggling}
          className={cn('relative inline-flex h-6 w-11 shrink-0 rounded-full transition-colors disabled:opacity-50', mondayOn ? 'bg-empire-gold' : 'bg-gray-300')}>
          <span className={cn('absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition-transform', mondayOn ? 'translate-x-5' : 'translate-x-0.5')} />
        </button>
      </label>
      <button onClick={find} disabled={busy || data.running || !data.configured}
        className="px-3 py-2 rounded-lg bg-empire-navy text-white font-medium disabled:opacity-50">
        {data.running ? 'Searching…' : 'Find prices now'}
      </button>
    </div>
  )
}

function Switches({ meta }: { meta: OpsMeta }) {
  const qc = useQueryClient()
  const [vals, setVals] = useState<Record<string, string>>({})
  const [saving, setSaving] = useState(false)
  useEffect(() => {
    const v: Record<string, string> = {}
    for (const s of SWITCHES) v[s.key] = eqNo(meta.settings[s.key]) ? 'No' : 'Yes'
    for (const n of NUMBERS) v[n.key] = String(meta.settings[n.key] ?? '')
    setVals(v)
  }, [meta])

  async function save() {
    const body: Record<string, any> = {}
    for (const s of SWITCHES) body[s.key] = vals[s.key] === 'No' ? 'No' : 'Yes'
    for (const n of NUMBERS) {
      const x = Number(vals[n.key])
      if (vals[n.key] === '' || !Number.isFinite(x) || x < 0) { toast.error(`Check: ${n.label}`); return }
      body[n.key] = x
    }
    setSaving(true)
    try {
      await saveSettings(body)
      toast.success('Settings saved')
      qc.invalidateQueries({ queryKey: ['ops-meta'] })
      qc.invalidateQueries({ queryKey: ['ops-report'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not save'))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="bg-white rounded-xl border border-gray-100 shadow-sm p-5 max-w-xl space-y-4">
      <h2 className="font-heading font-semibold text-empire-navy">What the dashboard covers</h2>
      {SWITCHES.map((s) => {
        const isOn = vals[s.key] !== 'No'
        return (
          <div key={s.key} className="flex items-center justify-between gap-3">
            <span className="text-sm text-gray-700">{s.label}</span>
            <button type="button" role="switch" aria-checked={isOn} aria-label={s.label}
              onClick={() => setVals({ ...vals, [s.key]: isOn ? 'No' : 'Yes' })}
              className={cn('relative inline-flex h-6 w-11 shrink-0 rounded-full transition-colors', isOn ? 'bg-empire-gold' : 'bg-gray-300')}>
              <span className={cn('absolute top-0.5 h-5 w-5 rounded-full bg-white shadow transition-transform', isOn ? 'translate-x-5' : 'translate-x-0.5')} />
            </button>
          </div>
        )
      })}
      <h2 className="font-heading font-semibold text-empire-navy pt-2">Market figures used in the advice</h2>
      {NUMBERS.map((n) => (
        <label key={n.key} className="block">
          <span className="text-sm text-gray-700">{n.label}</span>
          <input inputMode="decimal" value={vals[n.key] ?? ''} onChange={(e) => setVals({ ...vals, [n.key]: e.target.value.replace(/[^0-9.]/g, '') })}
            className="mt-1 w-40 border border-gray-200 rounded-md px-2 py-1.5 text-sm" />
          <span className="block text-[11px] text-gray-500">{n.hint}</span>
        </label>
      ))}
      <p className="text-xs text-gray-500">Car depreciation, normal kilometres a month and the cost of money are set in Automobile › Settings.</p>
      <button onClick={save} disabled={saving} className="bg-empire-navy text-white text-sm font-semibold rounded-md px-4 py-2 disabled:opacity-50">
        {saving ? 'Saving…' : 'Save settings'}
      </button>
    </div>
  )
}
