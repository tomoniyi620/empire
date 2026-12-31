'use client'
import { useEffect, useMemo, useState } from 'react'
import RunningCostsBox from '@/components/ops/RunningCostsBox'
import Link from 'next/link'
import { useRouter } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, ArrowLeft, Plus, Save, Trash2 } from 'lucide-react'
import toast from 'react-hot-toast'
import SearchSelect, { rowSub } from '../sheet/SearchSelect'
import { QTY_LIST, QtyChoices } from '../sheet/LinesEditor'
import {
  buildCustomQuote, errorMessage, fmtMoney, getMeta, getRows, getRunningCosts, saveCustomQuote, type CqResult, type OpsRow,
} from '@/lib/ops'

/**
 * Custom quote builder (the workbook's Custom_Quote tab): pick the inverter, battery and panels; the app
 * matches the closest standard package, scales its accessories and installation, prices everything at
 * Items cost + markup, and saves it as a quotation with its lines.
 */
export default function QuoteBuilderPage() {
  const router = useRouter()
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const { data: items = [] } = useQuery({ queryKey: ['ops-rows', 'Items'], queryFn: () => getRows('Items') })
  const { data: customers = [] } = useQuery({ queryKey: ['ops-rows', 'Customers'], queryFn: () => getRows('Customers') })
  const { data: employees = [] } = useQuery({ queryKey: ['ops-rows', 'Employees'], queryFn: () => getRows('Employees'), retry: false })
  const { data: assessments = [] } = useQuery({ queryKey: ['ops-rows', 'Site_Assessments'], queryFn: () => getRows('Site_Assessments'), retry: false })

  const byCat = (cat: string) => items.filter((i) => i.category === cat && String(i.active ?? '') !== 'No')
  const inverters = byCat('Inverter'), batteries = byCat('Battery')
  // quotes always use LONGi panels (Items make); every panel only if no LONGi item is set up
  const allPanels = byCat('Panel'), longi = allPanels.filter((p) => /longi/i.test(String(p.make ?? '')))
  const panels = longi.length ? longi : allPanels
  const defaultPanel = () => String((panels.find((p) => String(p.item_code) === 'PV-620') || panels.find((p) => Number(p.capacity_w_kva_kwh) === 620) || panels[0])?.item_code ?? '')
  /** A panel from an assessment or the simulator: kept if it is LONGi, else the LONGi panel. */
  const longiPanel = (code: string) => panels.some((p) => String(p.item_code) === code) ? code : defaultPanel()

  // the system (blue cells in the workbook)
  const [inv, setInv] = useState('')
  const [nInv, setNInv] = useState('1')
  const [bat, setBat] = useState('')
  const [nBat, setNBat] = useState('1')
  const [solar, setSolar] = useState('Yes')
  const [panel, setPanel] = useState('')
  const [nPanels, setNPanels] = useState('')
  const [vat, setVat] = useState('Yes')
  const [markupPct, setMarkupPct] = useState('')
  const [maintFee, setMaintFee] = useState('')
  const [maint, setMaint] = useState('No')
  const [maintYears, setMaintYears] = useState('1')
  const [wPlan, setWPlan] = useState('')
  const [wYears, setWYears] = useState('5')
  const [overrides, setOverrides] = useState<Record<string, string>>({})
  const [extras, setExtras] = useState<{ code: string; qty: string }[]>([])
  // integration jobs: what the customer already has (used to size the system, not sold)
  const [ownInv, setOwnInv] = useState(false)
  const [ownBat, setOwnBat] = useState(false)
  const [ownPanels, setOwnPanels] = useState(false)
  const [installFee, setInstallFee] = useState('')

  useEffect(() => {
    // suggested panel counts are built on 620 W panels
    if ((!panel || !panels.some((p) => String(p.item_code) === panel)) && panels.length) setPanel(defaultPanel())
  }, [panels, panel])

  const input = useMemo(() => ({
    inverter: inv, inverters: Number(nInv) || 0, battery: bat, batteries: Number(nBat) || 0,
    solar, panel, panels: nPanels, vat,
    markup: markupPct.trim() === '' ? '' : Number(markupPct) / 100,
    maintFee, maintenance: maint, maintenanceYears: Number(maintYears) || 1,
    ownInverter: ownInv, ownBattery: ownBat, ownPanels: solar === 'Yes' && ownPanels,
    ...(installFee.trim() ? { installFee: Number(installFee) } : {}),
    warrantyPlan: wPlan, warrantyYears: wPlan === 'Prepaid' ? Number(wYears) || 0 : '',
    overrides: Object.fromEntries(Object.entries(overrides).filter(([, v]) => v.trim() !== '')),
    extras: extras.filter((e) => e.code.trim() && Number(e.qty) > 0).map((e) => ({ code: e.code.trim(), qty: Number(e.qty) })),
  }), [inv, nInv, bat, nBat, solar, panel, nPanels, vat, markupPct, maintFee, maint, maintYears, wPlan, wYears, overrides, extras, ownInv, ownBat, ownPanels, installFee])

  // recalculate shortly after typing stops
  const [debounced, setDebounced] = useState(input)
  useEffect(() => { const t = setTimeout(() => setDebounced(input), 350); return () => clearTimeout(t) }, [input])
  // any equipment: an inverter, a battery or panels (e.g. adding batteries or panels to the customer's system)
  const ready = !!debounced.inverter || !!debounced.battery || (debounced.solar === 'Yes' && !!debounced.panel)
  const { data: res, isFetching, error } = useQuery({
    queryKey: ['custom-quote', debounced],
    queryFn: () => buildCustomQuote(debounced),
    enabled: ready,
    placeholderData: (prev) => prev,
  })
  const r: CqResult | undefined = ready ? res : undefined
  const admin = !!r?.showsCosts
  // years 2 to N of maintenance, prepaid (cash: with the sale when chosen; finance: with the deposit)
  const mExtra = r && (r.pricing.maintYears ?? 1) > 1 ? (r.pricing.maintExtra ?? 0) + (r.pricing.maintExtraVat ?? 0) : 0
  const mYearsLabel = `years 2 to ${r?.pricing.maintYears ?? 1}, prepaid`
  const finUpfront = r ? r.pricing.minDeposit + r.pricing.vat + mExtra + (r.pricing.warranty != null ? r.pricing.warranty + (r.pricing.warrantyVat ?? 0) : 0) : 0
  const warrantyName = r?.pricing.warrantyPlan === 'Annual' ? 'annual plan (year 1)' : `${r?.pricing.warrantyYears}-year prepaid`

  // saving as a quotation
  const today = new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10)
  // a quote is valid for 3 weeks (Settings: quoteValidDays) unless changed
  const validDays = Number(meta?.settings?.quoteValidDays ?? 21) || 21
  const in30 = new Date(Date.now() + 21 * 86400000).toISOString().slice(0, 10)
  const [q, setQ] = useState({ quote_no: '', customer: '', lead_id: '', assessment_id: '', sale_type: 'Cash', quote_date: today, valid_until: in30, prepared_by: '', notes: '', running_costs: 'Yes' })

  // a finished site assessment fills in the customer and the suggested system (the customer's own equipment ticked)
  function applyAssessment(id: string) {
    const a = assessments.find((x) => String(x.assessment_id).toUpperCase() === id.toUpperCase())
    if (!a) { setQ((p) => ({ ...p, assessment_id: id })); return }
    const known = customers.some((c) => String(c.full_name) === String(a.customer_name))
    setQ((p) => ({ ...p, assessment_id: String(a.assessment_id), lead_id: String(a.lead_id || ''), customer: known ? String(a.customer_name) : p.customer }))
    if (a.s_inv_code) { setInv(String(a.s_inv_code)); setNInv(String(a.s_inv_n || 1)) }
    if (a.s_bat_code) { setBat(String(a.s_bat_code)); setNBat(String(a.s_bat_n || 1)) }
    setOwnInv(!!a.own_inv_code); setOwnBat(!!a.own_bat_code)
    if (a.s_panel_code) { setSolar('Yes'); setPanel(longiPanel(String(a.s_panel_code))); setNPanels(String(a.s_panel_n || '')); setOwnPanels(a.own_panels === 'Yes') }
  }
  const [fromLink, setFromLink] = useState(false)
  useEffect(() => {
    if (fromLink || !assessments.length || !items.length) return
    const id = new URLSearchParams(window.location.search).get('assessment')
    setFromLink(true)
    if (id) applyAssessment(id)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [assessments, items, fromLink])
  // from the Simulation tab's solar needs simulator: ?cq={inverter, inverters, battery, batteries, solar, panel, panels, own...}
  useEffect(() => {
    const raw = new URLSearchParams(window.location.search).get('cq')
    if (!raw) return
    try {
      const c = JSON.parse(raw)
      if (c.inverter) { setInv(String(c.inverter)); setNInv(String(c.inverters || 1)) }
      if (c.battery) { setBat(String(c.battery)); setNBat(String(c.batteries || 1)) }
      setSolar(c.solar === 'No' ? 'No' : 'Yes')
      if (c.panel) { setPanel(longiPanel(String(c.panel))); setNPanels(String(c.panels || '')) }
      setOwnInv(!!c.ownInverter); setOwnBat(!!c.ownBattery); setOwnPanels(!!c.ownPanels)
    } catch { /* a broken link: start empty */ }
    const lead = new URLSearchParams(window.location.search).get('lead')
    if (lead) setQ((x) => ({ ...x, lead_id: lead }))
  }, [])
  const doneAssessments = assessments.filter((a) => a.status === 'Done')
  const chosenSa = assessments.find((a) => a.assessment_id === q.assessment_id)
  const [saving, setSaving] = useState(false)
  async function save() {
    if (!q.quote_no && !q.customer.trim() && !q.lead_id) { toast.error('Choose the customer (add them in Customers first if new)'); return }
    if (!q.quote_no && !q.assessment_id && !meta?.user.admin) { toast.error('Choose the site assessment (section 1). A custom quote needs one.'); return }
    setSaving(true)
    try {
      const out = await saveCustomQuote({ ...input, quote: q })
      toast.success(`Saved as ${out.quote_no} with ${out.lines} lines`)
      router.push(`/staff/print/?doc=quote&id=${encodeURIComponent(out.quote_no)}`)
    } catch (e) {
      toast.error(errorMessage(e, 'Could not save the quote'))
    } finally {
      setSaving(false)
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const label = 'block text-xs font-medium text-gray-700 mb-1'
  const opt = (i: OpsRow) => <option key={i.item_code} value={i.item_code}>{i.item_code} · {i.description}</option>
  const n0 = (v: number) => (Number.isFinite(v) ? (+v.toFixed(2)).toString() : '0')

  return (
    <div className="space-y-4 pb-6">
      <QtyChoices />
      <div className="flex items-center gap-2">
        <Link href="/staff/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div>
          <h1 className="font-semibold text-empire-navy">Custom quote builder</h1>
          <p className="text-[11px] text-gray-500">Pick the equipment. The parts list, installation and price come from the closest standard package.</p>
        </div>
      </div>

      {/* 1. customer and quotation */}
      <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
        <h2 className="text-sm font-semibold text-empire-navy">1. Customer and quotation</h2>
        <label className="block"><span className={label}>Site assessment{meta?.user.admin ? ' (admins may skip it)' : ' *'}</span>
          <SearchSelect value={q.assessment_id} onChange={(v) => (v ? applyAssessment(v) : setQ({ ...q, assessment_id: '', lead_id: '' }))} disabled={!!q.quote_no}
            placeholder="Choose a finished assessment"
            options={doneAssessments.map((a) => ({ value: String(a.assessment_id), sub: [a.customer_name, a.site_address, a.quote_no && `quoted ${a.quote_no}`].filter(Boolean).join(' · ') }))} />
          {chosenSa && (
            <span className="block text-[10px] text-gray-500 mt-0.5">
              {[chosenSa.daily_kwh && `${chosenSa.daily_kwh} kWh a day`, chosenSa.peak_load_w && `peak ${Number(chosenSa.peak_load_w).toLocaleString('en-NG')} W`,
                chosenSa.panels_that_fit && `roof fits ~${chosenSa.panels_that_fit} panels`].filter(Boolean).join(' · ')}
              {' '}<Link href={`/staff/assessment/?id=${encodeURIComponent(chosenSa.assessment_id)}`} className="underline">Open</Link>
            </span>
          )}
          {!q.assessment_id && <span className="block text-[10px] text-gray-500 mt-0.5">No assessment yet? <Link href="/staff/assessment/" className="underline">Book one</Link> (free for the customer).</span>}
        </label>
        <label className="block"><span className={label}>Customer *</span>
          <SearchSelect value={q.customer} onChange={(v) => setQ({ ...q, customer: v })} disabled={!!q.quote_no} allowTyped
            placeholder={q.lead_id && !q.customer ? `Added from lead ${q.lead_id} when saved` : 'Choose or search Customers'}
            options={Array.from(new Map(customers.filter((c) => c.full_name).map((c) => [String(c.full_name), rowSub(c, 'full_name')])), ([value, sub]) => ({ value, sub }))} />
        </label>
        <div className="grid grid-cols-2 gap-2">
          <label><span className={label}>Sale type</span>
            <select value={q.sale_type} onChange={(e) => setQ({ ...q, sale_type: e.target.value })} className={field} disabled={!!q.quote_no}>
              <option>Cash</option><option>Financed</option>
            </select>
          </label>
          <label><span className={label}>Prepared by</span>
            <SearchSelect value={q.prepared_by} onChange={(v) => setQ({ ...q, prepared_by: v })} disabled={!!q.quote_no} placeholder="Choose"
              options={Array.from(new Set(employees.map((e) => String(e.full_name ?? e.name ?? '')).filter(Boolean)), (value) => ({ value }))} />
          </label>
          <label><span className={label}>Quote date</span>
            <input type="date" value={q.quote_date} className={field} disabled={!!q.quote_no}
              onChange={(e) => {
                const d = e.target.value
                const until = d ? new Date(new Date(`${d}T12:00:00`).getTime() + validDays * 86400000).toISOString().slice(0, 10) : q.valid_until
                setQ({ ...q, quote_date: d, valid_until: until })
              }} />
          </label>
          <label><span className={label}>Valid until (3 weeks; can be changed)</span>
            <input type="date" value={q.valid_until} onChange={(e) => setQ({ ...q, valid_until: e.target.value })} className={field} disabled={!!q.quote_no} />
          </label>
        </div>
        <details className="text-xs">
          <summary className="cursor-pointer text-empire-navy">Or add these lines to a Custom quote you already started</summary>
          <input value={q.quote_no} onChange={(e) => setQ({ ...q, quote_no: e.target.value.trim().toUpperCase() })} placeholder="e.g. QT-0004"
            className={`${field} mt-2`} />
        </details>
      </section>

      {/* 2. the system */}
      <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
        <h2 className="text-sm font-semibold text-empire-navy">2. Choose the system</h2>
        <div className="grid grid-cols-[1fr_5rem] gap-2">
          <label><span className={label}>Inverter</span>
            <select value={inv} onChange={(e) => setInv(e.target.value)} className={field}><option value="">Choose…</option>{inverters.map(opt)}</select>
          </label>
          <label><span className={label}>How many</span><input inputMode="numeric" list={QTY_LIST} autoComplete="off" value={nInv} onChange={(e) => setNInv(e.target.value.replace(/\D/g, ''))} className={field} /></label>
          <label><span className={label}>Battery</span>
            <select value={bat} onChange={(e) => setBat(e.target.value)} className={field}><option value="">Choose…</option>{batteries.map(opt)}</select>
          </label>
          <label><span className={label}>How many</span><input inputMode="numeric" list={QTY_LIST} autoComplete="off" value={nBat} onChange={(e) => setNBat(e.target.value.replace(/\D/g, ''))} className={field} /></label>
        </div>
        <div className="rounded-md bg-empire-cream/60 px-3 py-2">
          <p className="text-xs font-medium text-gray-700">Customer already has (adding to an existing system)</p>
          <div className="mt-1 flex flex-wrap gap-x-4 gap-y-1 text-sm">
            <label className="flex items-center gap-1.5"><input type="checkbox" checked={ownInv} onChange={(e) => setOwnInv(e.target.checked)} /> The inverter</label>
            <label className="flex items-center gap-1.5"><input type="checkbox" checked={ownBat} onChange={(e) => setOwnBat(e.target.checked)} /> The battery</label>
            {solar === 'Yes' && <label className="flex items-center gap-1.5"><input type="checkbox" checked={ownPanels} onChange={(e) => setOwnPanels(e.target.checked)} /> The panels</label>}
          </div>
          <p className="text-[10px] text-gray-500 mt-1">Choose their equipment above (or the closest in Items by size): it sizes the system but is not charged, and neither are its accessories, which they already have (for their panels: rails, PV cable, connectors, surge protection and lightning arrester). Everything you supply comes with all its accessories, as in a package. Change any quantity in the parts list.</p>
        </div>
        <div className="grid grid-cols-2 gap-2">
          <label><span className={label}>Solar panels?</span>
            <select value={solar} onChange={(e) => setSolar(e.target.value)} className={field}>
              <option value="Yes">Yes: solar system (Home Series)</option><option value="No">No: inverter and battery only (Basic Series)</option>
            </select>
          </label>
          <label><span className={label}>Charge VAT?</span>
            <select value={vat} onChange={(e) => setVat(e.target.value)} className={field}><option>Yes</option><option>No</option></select>
          </label>
        </div>
        {solar === 'Yes' && (
          <div className="grid grid-cols-[1fr_7rem] gap-2">
            <label><span className={label}>Panel</span>
              <select value={panel} onChange={(e) => setPanel(e.target.value)} className={field}><option value="">Choose…</option>{panels.map(opt)}</select>
            </label>
            <label><span className={label}>Panels</span>
              <input inputMode="numeric" list={QTY_LIST} autoComplete="off" value={nPanels} onChange={(e) => setNPanels(e.target.value.replace(/\D/g, ''))} className={field}
                placeholder={r ? `${r.system.suggestedPanels} suggested` : 'Suggested'} />
            </label>
          </div>
        )}
        <div className="mt-3 grid grid-cols-2 gap-2">
          <label><span className={label}>Yearly maintenance and tech support</span>
            <select value={maint} onChange={(e) => setMaint(e.target.value)} className={field}>
              <option value="No">No (cash deal)</option>
              <option value="Yes">Yes, year 1</option>
            </select>
            <span className="block text-[10px] text-gray-500 mt-0.5">Optional for cash. Always included in a finance deal.</span>
          </label>
          <label><span className={label}>Maintenance years prepaid</span>
            <select value={maintYears} onChange={(e) => setMaintYears(e.target.value)} className={field}>
              {Array.from({ length: 10 }, (_, k) => String(k + 1)).map((y) => <option key={y} value={y}>{y === '1' ? '1 year (year 1 only)' : `${y} years`}</option>)}
            </select>
            <span className="block text-[10px] text-gray-500 mt-0.5">Same fee each year. Years after the first are paid upfront (finance: with the deposit).</span>
          </label>
          <label><span className={label}>Extended warranty (Solarcare)</span>
            <select value={wPlan} onChange={(e) => setWPlan(e.target.value)} className={field}>
              <option value="">None</option>
              <option value="Annual">Annual plan (year 1)</option>
              <option value="Prepaid">Prepaid plan</option>
            </select>
          </label>
          {wPlan === 'Prepaid' && (
            <label><span className={label}>Prepaid term (years)</span>
              <select value={wYears} onChange={(e) => setWYears(e.target.value)} className={field}>
                {Array.from({ length: 10 }, (_, k) => String(k + 1)).map((y) => <option key={y} value={y}>{y} year{y === '1' ? '' : 's'}</option>)}
              </select>
            </label>
          )}
        </div>
        <details className="text-sm">
          <summary className="cursor-pointer text-xs text-empire-navy">More options</summary>
          <div className="mt-2 grid grid-cols-2 gap-2">
            {meta?.user.admin && (
              <label><span className={label}>Markup on cost % (blank = Settings {Math.round(Number(meta.settings.markup ?? 0.2) * 100)}%)</span>
                <input inputMode="decimal" value={markupPct} onChange={(e) => setMarkupPct(e.target.value.replace(/[^0-9.]/g, ''))} className={field} />
              </label>
            )}
            <label><span className={label}>Installation fee ₦ excl. VAT (blank = from package)</span>
              <input inputMode="numeric" value={installFee} onChange={(e) => setInstallFee(e.target.value.replace(/\D/g, ''))} className={field} />
            </label>
            <label><span className={label}>Yearly maintenance fee ₦ (blank = from package)</span>
              <input inputMode="numeric" value={maintFee} onChange={(e) => setMaintFee(e.target.value.replace(/\D/g, ''))} className={field} />
            </label>
          </div>
        </details>
      </section>

      {!ready && <p className="text-sm text-gray-500">Choose the equipment (inverter, battery or panels) to see the system and price.</p>}
      {error && <p className="text-sm text-red-600">{errorMessage(error, 'Could not price this system')}</p>}

      {r && (
        <>
          {/* 3. what it adds up to */}
          <section className={`bg-white rounded-lg border border-gray-100 p-4 ${isFetching ? 'opacity-70' : ''}`}>
            <h2 className="text-sm font-semibold text-empire-navy mb-3">3. System and price</h2>
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs mb-4">
              <Stat label="Inverter size" value={`${n0(r.system.inverterKva)} kVA`} />
              <Stat label="Battery storage" value={`${n0(r.system.batteryKwh)} kWh`} />
              <Stat label="Solar array" value={r.system.panelsUsed ? `${r.system.panelsUsed} panels · ${n0(r.system.arrayKwp)} kWp` : 'No panels'} />
              <Stat label="Built from" value={`${r.system.matchedPackage || '—'}${r.system.scale > 1 ? ` (×${r.system.scale.toFixed(2)})` : ''}`} />
            </div>
            {r.system.customerOwns && <p className="text-[11px] text-emerald-800 mb-2">Integration job: the customer&apos;s own {r.system.customerOwns} is used for sizing and not charged.</p>}
            {r.system.panelsUsed > 0 && (
              <p className="text-[11px] text-gray-500 mb-3">Rough solar yield {n0(r.system.dailyYieldKwh)} kWh a day. Suggested {r.system.suggestedPanels} panels.</p>
            )}
            <div className="grid sm:grid-cols-2 gap-3">
              <div className="rounded-lg border-2 border-emerald-200 bg-emerald-50/40 p-3">
                <h3 className="text-xs font-bold uppercase tracking-wide text-emerald-800 mb-1">Cash deal pricing</h3>
                <dl className="divide-y divide-emerald-100 text-sm">
                  <Row k="System price excl. VAT" v={fmtMoney(r.pricing.cashPrice)} />
                  <Row k={r.pricing.vatSuspended ? 'VAT (suspended on solar equipment)' : 'VAT'} v={fmtMoney(r.pricing.vat)} />
                  <Row k="System price incl. VAT" v={fmtMoney(r.pricing.priceInclVat)} bold />
                  {r.pricing.maintChosen
                    ? <Row k="Yearly maintenance and tech support, year 1 (incl. VAT)" v={fmtMoney(r.pricing.maintFee + (r.pricing.maintVat ?? 0))} />
                    : <Row k="Yearly maintenance and tech support" v="Not chosen" />}
                  {r.pricing.maintChosen && mExtra > 0 && <Row k={`Yearly maintenance and tech support, ${mYearsLabel} (incl. VAT)`} v={fmtMoney(mExtra)} />}
                  {r.pricing.warranty != null && (
                    <Row k={`Extended warranty: ${warrantyName} (incl. VAT)`} v={fmtMoney(r.pricing.warranty + (r.pricing.warrantyVat ?? 0))} />
                  )}
                  <Row k="Total to pay" bold v={fmtMoney(r.pricing.priceInclVat
                    + (r.pricing.maintChosen ? r.pricing.maintFee + (r.pricing.maintVat ?? 0) + mExtra : 0)
                    + (r.pricing.warranty != null ? r.pricing.warranty + (r.pricing.warrantyVat ?? 0) : 0))} />
                </dl>
              </div>
              <div className="rounded-lg border-2 border-sky-200 bg-sky-50/40 p-3">
                <h3 className="text-xs font-bold uppercase tracking-wide text-sky-800 mb-1">Finance deal pricing</h3>
                <dl className="divide-y divide-sky-100 text-sm">
                  <Row k="System price excl. VAT" v={fmtMoney(r.pricing.cashPrice)} />
                  <Row k="Minimum deposit" v={fmtMoney(r.pricing.minDeposit)} bold />
                  <Row k={`Yearly maintenance and tech support, year 1${r.pricing.maintInLoan ? ' (in the loan)' : ''}`} v={fmtMoney(r.pricing.maintFee)} />
                  {mExtra > 0 && <Row k={`Yearly maintenance and tech support, ${mYearsLabel} (incl. VAT, paid with the deposit)`} v={fmtMoney(mExtra)} />}
                  <Row k="Amount financed" v={fmtMoney(r.pricing.financed)} />
                  <Row k={`Monthly instalment × ${r.pricing.term}`} v={fmtMoney(r.pricing.monthly)} bold />
                  {r.pricing.warranty != null && (
                    <Row k={`Extended warranty: ${warrantyName} (incl. VAT, paid upfront)`} v={fmtMoney(r.pricing.warranty + (r.pricing.warrantyVat ?? 0))} />
                  )}
                  <Row k={r.pricing.vatSuspended ? 'Pay upfront (deposit)' : 'Pay upfront (deposit + all VAT on the system)'} bold v={fmtMoney(finUpfront)} />
                  <Row k={`Total to pay (upfront + ${r.pricing.term} instalments)`} bold v={fmtMoney(finUpfront + r.pricing.monthly * r.pricing.term)} />
                </dl>
              </div>
            </div>
            {admin && (
              <dl className="divide-y divide-gray-100 text-sm mt-3">
                <Row k="Total cost (admins only)" v={fmtMoney(r.pricing.totalCost)} />
                <Row k={`Gross profit · margin (markup ${Math.round((r.pricing.markup ?? 0) * 100)}%)`}
                  v={`${fmtMoney(r.pricing.grossProfit)} · ${((r.pricing.margin ?? 0) * 100).toFixed(1)}%`} />
              </dl>
            )}
            <RunningCostsPreview price={r.pricing.priceInclVat} assessment={q.assessment_id} show={q.running_costs !== 'No'}
              onShow={(v) => setQ({ ...q, running_costs: v ? 'Yes' : 'No' })} />
            {r.warnings.length > 0 && (
              <ul className="mt-3 space-y-1">
                {r.warnings.map((w) => (
                  <li key={w} className="flex gap-1.5 text-xs text-amber-700"><AlertTriangle size={14} className="shrink-0" /> {w}</li>
                ))}
              </ul>
            )}
          </section>

          {/* 4. parts list */}
          <section className="bg-white rounded-lg border border-gray-100 p-4">
            <h2 className="text-sm font-semibold text-empire-navy">4. Parts list</h2>
            <p className="text-[11px] text-gray-500 mb-2">Quantities follow {r.system.matchedPackage || 'the matched package'}, scaled to your system. Change any quantity to fix it.</p>
            <div className="overflow-x-auto -mx-4 px-4">
              <table className="w-full text-xs">
                <thead>
                  <tr className="text-left text-gray-500 border-b">
                    <th className="py-1.5 pr-2 font-medium">Item</th>
                    <th className="py-1.5 px-1 font-medium text-right w-20">Qty</th>
                    {admin && <th className="py-1.5 px-1 font-medium text-right">Unit cost</th>}
                    <th className="py-1.5 px-1 font-medium text-right">Unit price</th>
                    <th className="py-1.5 pl-1 font-medium text-right">Line price</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-gray-50">
                  {r.lines.filter((l) => l.scalesWith !== 'Extra').map((l) => {
                    const fixed = ['Inverters', 'Batteries', 'Panels'].includes(l.scalesWith) && l.inPackage === undefined
                    const editable = !fixed && l.code !== 'SVC-INST'
                    return (
                      <tr key={l.code} className={l.qty > 0 && !l.owned ? '' : 'text-gray-400'}>
                        <td className="py-1.5 pr-2">
                          <div className={l.owned ? '' : 'text-gray-800'}>{l.description}{l.owned && <span className="ml-1 text-[10px] font-semibold text-emerald-700">Customer&apos;s own · not charged</span>}</div>
                          <div className="text-[10px] text-gray-400">{l.code}{l.inPackage !== undefined ? ` · ${l.inPackage} in package · per ${l.scalesWith.toLowerCase()}` : ''}</div>
                        </td>
                        <td className="py-1.5 px-1 text-right">
                          {editable ? (
                            <input inputMode="numeric" list={QTY_LIST} autoComplete="off" value={overrides[l.code] ?? ''} placeholder={String(l.qty)}
                              onChange={(e) => setOverrides((o) => ({ ...o, [l.code]: e.target.value.replace(/[^0-9.]/g, '') }))}
                              className={`w-16 border rounded px-1.5 py-1 text-right ${overrides[l.code] ? 'border-empire-gold bg-empire-gold/10' : 'border-gray-200'}`} />
                          ) : l.qty}
                        </td>
                        {admin && <td className="py-1.5 px-1 text-right">{fmtMoney(l.unitCost)}</td>}
                        <td className="py-1.5 px-1 text-right">{fmtMoney(l.unitPrice)}</td>
                        <td className="py-1.5 pl-1 text-right">{fmtMoney(l.linePrice)}</td>
                      </tr>
                    )
                  })}
                  {r.lines.filter((l) => l.scalesWith === 'Extra').map((l) => (
                    <tr key={`x-${l.code}`}>
                      <td className="py-1.5 pr-2"><div className="text-gray-800">{l.description}</div><div className="text-[10px] text-gray-400">{l.code} · extra item</div></td>
                      <td className="py-1.5 px-1 text-right">{l.qty}</td>
                      {admin && <td className="py-1.5 px-1 text-right">{fmtMoney(l.unitCost)}</td>}
                      <td className="py-1.5 px-1 text-right">{fmtMoney(l.unitPrice)}</td>
                      <td className="py-1.5 pl-1 text-right">{fmtMoney(l.linePrice)}</td>
                    </tr>
                  ))}
                  {r.pricing.roundingAdjustment !== 0 && (
                    <tr><td className="py-1.5 pr-2 text-gray-500" colSpan={admin ? 4 : 3}>Rounding to the cash price</td>
                      <td className="py-1.5 pl-1 text-right">{fmtMoney(r.pricing.roundingAdjustment)}</td></tr>
                  )}
                </tbody>
              </table>
            </div>

            <div className="mt-3 space-y-2">
              <p className="text-xs font-medium text-gray-700">Extra items</p>
              {extras.map((e, i) => (
                <div key={i} className="flex gap-2">
                  <SearchSelect className="flex-1" value={e.code} placeholder="Item: search code or name"
                    options={items.map((it) => ({ value: String(it.item_code), sub: [it.description, [it.make, it.model_spec].filter(Boolean).join(' ')].filter(Boolean).join(' · ') }))}
                    onChange={(v) => setExtras((x) => x.map((y, j) => (j === i ? { ...y, code: v } : y)))} />
                  <input inputMode="numeric" list={QTY_LIST} autoComplete="off" value={e.qty} placeholder="Qty"
                    onChange={(ev) => setExtras((x) => x.map((y, j) => (j === i ? { ...y, qty: ev.target.value.replace(/[^0-9.]/g, '') } : y)))} className={`${field} w-20`} />
                  <button type="button" onClick={() => setExtras((x) => x.filter((_, j) => j !== i))} className="p-2 text-gray-400" aria-label="Remove"><Trash2 size={16} /></button>
                </div>
              ))}
              <button type="button" onClick={() => setExtras((x) => [...x, { code: '', qty: '1' }])}
                className="flex items-center gap-1 text-xs text-empire-gold-dark"><Plus size={14} /> Add an item</button>
            </div>
          </section>

          {/* save */}
          <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
            <p className="text-[11px] text-gray-500">For {q.quote_no || q.customer || <span className="text-red-600">no customer chosen yet (section 1)</span>}.</p>
            <p className="text-[11px] text-gray-500">
              Saves {r.quoteLines.length} lines at today&apos;s prices, with package &quot;Custom&quot; and the system written in the quote&apos;s notes.
            </p>
            <button type="button" onClick={save} disabled={saving || r.quoteLines.length === 0} className="btn-gold w-full py-2.5 text-sm">
              <Save size={16} /> {saving ? 'Saving…' : q.quote_no ? `Add lines to ${q.quote_no}` : 'Save quotation'}
            </button>
          </section>
        </>
      )}
    </div>
  )
}

function Stat({ label, value }: Readonly<{ label: string; value: string }>) {
  return (
    <div className="rounded-md bg-empire-cream px-3 py-2">
      <div className="text-[10px] text-gray-500">{label}</div>
      <div className="font-semibold text-empire-navy">{value}</div>
    </div>
  )
}

function Row({ k, v, bold }: Readonly<{ k: string; v: string; bold?: boolean }>) {
  return (
    <div className="flex justify-between gap-3 py-1.5">
      <dt className="text-gray-600">{k}</dt>
      <dd className={bold ? 'font-semibold text-empire-navy' : 'text-gray-800'}>{v}</dd>
    </div>
  )
}

/** The running-cost comparison as it will print on the quote, with the switch to leave it off this quote. */
function RunningCostsPreview({ price, assessment, show, onShow }: { price: number; assessment: string; show: boolean; onShow: (v: boolean) => void }) {
  const p = Math.round(price || 0)
  const { data } = useQuery({ queryKey: ['running-costs', p, assessment], queryFn: () => getRunningCosts({ price: p, assessment: assessment || undefined }),
    enabled: p > 0, staleTime: 60_000, retry: false })
  return (
    <div className="mt-3 space-y-2">
      <label className="flex items-center gap-2 text-xs text-gray-700">
        <input type="checkbox" checked={show} onChange={(e) => onShow(e.target.checked)} />
        Show what the customer spends on a generator and the grid, and when solar pays for itself, on the quote
      </label>
      {show && (data?.available
        ? <RunningCostsBox rc={data} compact />
        : data && <p className="text-[11px] text-gray-500">Not shown on the quote: {data.reason}.</p>)}
    </div>
  )
}
