'use client'
import { useEffect, useMemo, useState } from 'react'
import Link from 'next/link'
import { BatteryCharging, ChevronDown, Plus, Sun, Trash2, Zap } from 'lucide-react'
import ShareButtons from '@/components/share/ShareButtons'
import { APPLIANCES, LOAD_TEMPLATES } from '@/lib/appliances'
import { errorMessage, fmtMoney, sizeSystem, type SizeResult } from '@/lib/ops'

type Load = { item: string; watts: string; qty: string; hours: string }
export type FinancePick = { label: string; price: number; pkg?: string }
/** A simulation attached to a marketer's lead: the appliance list (site assessment format), a summary and the custom system. */
export type Simulation = { loads: Load[]; summary: string; custom_input?: Record<string, any>; daily_kwh?: number; peak_w?: number }
export const SIM_KEY = 'empire_lead_sim'

const blank = (): Load => ({ item: '', watts: '', qty: '1', hours: '' })
const fromTemplate = (rows: [string, number][]): Load[] =>
  rows.map(([name, qty]) => {
    const a = APPLIANCES.find(([n]) => n === name)
    return { item: name, watts: String(a?.[1] ?? ''), qty: String(qty), hours: String(a?.[2] ?? '') }
  })
const SHARES: [string, string][] = [['', 'Standard'], ['0.4', 'Evenings and night'], ['1', 'All day, no grid']]
const STORE = 'empire_solar_needs'

/**
 * Solar needs simulator: list the appliances of a home or business; it works out the peak load and daily energy,
 * sizes the inverter, battery bank and panels with the site assessment's rules, and offers the standard package that
 * covers it and a custom system priced like the Custom quote builder, marking the better one.
 * Staff: "Finance this" fills the loan simulator, and Sales can open the system in the Custom quote builder.
 * Marketers: the same figures to share with a customer.
 */
export default function SolarNeeds({ onFinance, canQuote, onAttach, attachText = 'Attach to a new lead' }: { onFinance?: (p: FinancePick) => void; canQuote?: boolean; onAttach?: (s: Simulation) => void; attachText?: string }) {
  const [loads, setLoads] = useState<Load[]>([blank()])
  const [solar, setSolar] = useState(true)
  const [share, setShare] = useState('')
  const [showOwn, setShowOwn] = useState(false)
  const [own, setOwn] = useState({ inverterKva: '', batteryKwh: '', panels: '' })
  const [result, setResult] = useState<SizeResult | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  // the list is kept on this device, so it is still there after looking at something else
  useEffect(() => {
    try {
      const s = JSON.parse(localStorage.getItem(STORE) || 'null')
      if (s?.loads?.length) { setLoads(s.loads); setSolar(s.solar !== false); setShare(s.share || ''); if (s.own) setOwn(s.own) }
    } catch { /* nothing saved */ }
  }, [])
  useEffect(() => {
    try { localStorage.setItem(STORE, JSON.stringify({ loads, solar, share, own })) } catch { /* private mode */ }
  }, [loads, solar, share, own])

  const peak = loads.reduce((n, l) => n + (Number(l.watts) || 0) * (Number(l.qty) || 1), 0)
  const daily = loads.reduce((n, l) => n + (Number(l.watts) || 0) * (Number(l.qty) || 1) * Math.min(24, Number(l.hours) || 0), 0) / 1000
  const body = useMemo(() => ({
    loads: loads.filter((l) => Number(l.watts) > 0).map((l) => ({ item: l.item, watts: Number(l.watts), qty: Number(l.qty) || 1, hours: Number(l.hours) || 0 })),
    solar, batteryShare: share ? Number(share) : '',
    own: { inverterKva: Number(own.inverterKva) || 0, batteryKwh: Number(own.batteryKwh) || 0, panels: Number(own.panels) || 0 },
  }), [loads, solar, share, own])

  // work it out shortly after typing stops
  useEffect(() => {
    if (peak <= 0) { setResult(null); return }
    const t = setTimeout(() => {
      setBusy(true)
      sizeSystem(body).then((r) => { setResult(r); setError('') }).catch((e) => setError(errorMessage(e, 'Could not work it out'))).finally(() => setBusy(false))
    }, 500)
    return () => clearTimeout(t)
  }, [body, peak])

  const setLoad = (i: number, patch: Partial<Load>) => setLoads((ls) => ls.map((l, j) => (j === i ? { ...l, ...patch } : l)))
  const field = 'w-full border border-gray-200 rounded-md px-2 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const r = result?.ready ? result : null
  const pkg = r?.package, custom = r?.custom
  const exVat = r?.vatSuspended ? 'no VAT on solar equipment' : 'excl. VAT'

  const summary = r ? [
    'Empire International Limited: your solar energy audit',
    `Appliances: ${loads.filter((l) => Number(l.watts) > 0).map((l) => `${l.qty} × ${l.item || 'appliance'}`).join(', ')}`,
    `Power needs: ${(r.peak_w ?? 0).toLocaleString()} W at once, about ${r.daily_kwh} kWh a day`,
    custom ? `Custom system (suggested): ${[custom.system.inverter, custom.system.battery, custom.system.panels].filter(Boolean).join('; ')}, ${fmtMoney(custom.price)} ${exVat}` : '',
    pkg ? `Standard package (alternative): ${pkg.name}, ${fmtMoney(pkg.price)} ${exVat} (${pkg.inverter_kva} kVA inverter, ${pkg.battery_kwh} kWh battery${pkg.panels ? `, ${pkg.panels} panels` : ''})` : '',
    'An estimate: a site assessment confirms the system before we quote.',
  ].filter(Boolean).join('\n') : ''

  return (
    <section className="space-y-3">
      <div>
        <h2 className="font-heading text-lg font-semibold text-empire-navy flex items-center gap-2"><Sun size={18} className="text-empire-gold-dark" /> Solar energy audit</h2>
        <p className="text-[11px] text-gray-500">List what the home or business runs. It sizes the system with the same rules as a site assessment and finds a package or a custom system.</p>
      </div>

      <div className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
        <div className="flex flex-wrap items-center gap-1.5">
          <span className="text-[11px] text-gray-500">Start from:</span>
          {LOAD_TEMPLATES.map(([label, rows]) => (
            <button key={label} type="button" onClick={() => setLoads(fromTemplate(rows))}
              className="rounded-full border border-gray-200 px-2.5 py-1 text-[11px] font-semibold text-empire-navy hover:border-empire-gold">{label}</button>
          ))}
          <button type="button" onClick={() => setLoads([blank()])} className="rounded-full px-2 py-1 text-[11px] text-gray-500 underline">Clear</button>
        </div>

        <datalist id="solar-needs-appliances">{APPLIANCES.map(([n]) => <option key={n} value={n} />)}</datalist>
        <div className="grid grid-cols-[minmax(0,1fr)_64px_44px_52px_28px] gap-1.5 text-[10px] font-medium uppercase tracking-wide text-gray-500">
          <span>Appliance</span><span>Watts</span><span>Qty</span><span>Hrs/day</span><span />
        </div>
        {loads.map((l, i) => (
          <div key={i} className="grid grid-cols-[minmax(0,1fr)_64px_44px_52px_28px] gap-1.5 items-center">
            <input list="solar-needs-appliances" value={l.item} placeholder="e.g. Fridge" className={field}
              onChange={(e) => {
                const hit = APPLIANCES.find(([n]) => n === e.target.value)
                setLoad(i, hit && !l.watts ? { item: e.target.value, watts: String(hit[1]), hours: String(hit[2]) } : { item: e.target.value })
              }} />
            <input inputMode="decimal" value={l.watts} onChange={(e) => setLoad(i, { watts: e.target.value.replace(/[^0-9.]/g, '') })} className={field} />
            <input inputMode="numeric" value={l.qty} onChange={(e) => setLoad(i, { qty: e.target.value.replace(/[^0-9]/g, '') })} className={field} />
            <input inputMode="decimal" value={l.hours} onChange={(e) => setLoad(i, { hours: e.target.value.replace(/[^0-9.]/g, '') })} className={field} />
            <button type="button" aria-label="Remove" onClick={() => setLoads((ls) => (ls.length > 1 ? ls.filter((_, j) => j !== i) : [blank()]))}
              className="text-gray-400 hover:text-red-600 flex justify-center"><Trash2 size={15} /></button>
          </div>
        ))}
        <button type="button" onClick={() => setLoads((ls) => [...ls, blank()])} className="flex items-center gap-1 text-xs text-empire-gold-dark">
          <Plus size={14} /> Add an appliance
        </button>

        <div className="grid grid-cols-2 gap-2 rounded-md bg-empire-cream/60 p-2 text-center">
          <div><p className="text-[10px] uppercase tracking-wide text-gray-500">Everything on at once</p><p className="font-bold text-empire-navy">{peak.toLocaleString()} W</p></div>
          <div><p className="text-[10px] uppercase tracking-wide text-gray-500">Energy a day</p><p className="font-bold text-empire-navy">{(+daily.toFixed(2)).toLocaleString()} kWh</p></div>
        </div>

        <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 text-xs">
          <div>
            <p className="mb-1 font-medium text-gray-700">System type</p>
            <div className="flex gap-1.5">
              {[[true, 'Solar (with panels)'], [false, 'Backup only']].map(([v, label]) => (
                <button key={String(v)} type="button" onClick={() => setSolar(v as boolean)}
                  className={`rounded-full border px-2.5 py-1 font-semibold ${solar === v ? 'border-empire-navy bg-empire-navy text-white' : 'border-gray-200 text-gray-700'}`}>{label as string}</button>
              ))}
            </div>
          </div>
          <div>
            <p className="mb-1 font-medium text-gray-700">Battery carries</p>
            <div className="flex flex-wrap gap-1.5">
              {SHARES.map(([v, label]) => (
                <button key={v} type="button" onClick={() => setShare(v)}
                  className={`rounded-full border px-2.5 py-1 font-semibold ${share === v ? 'border-empire-navy bg-empire-navy text-white' : 'border-gray-200 text-gray-700'}`}>{label}</button>
              ))}
            </div>
          </div>
        </div>

        <button type="button" onClick={() => setShowOwn((v) => !v)} className="flex items-center gap-1 text-xs text-empire-navy">
          <ChevronDown size={14} className={showOwn ? 'rotate-180' : ''} /> They already have some equipment
        </button>
        {showOwn && (
          <div className="grid grid-cols-3 gap-2 text-xs">
            {([['inverterKva', 'Inverter kVA'], ['batteryKwh', 'Battery kWh'], ['panels', 'Panels']] as const).map(([k, label]) => (
              <label key={k} className="block">
                <span className="mb-1 block text-gray-600">{label}</span>
                <input inputMode="decimal" value={own[k]} onChange={(e) => setOwn({ ...own, [k]: e.target.value.replace(/[^0-9.]/g, '') })} className={field} placeholder="0" />
              </label>
            ))}
          </div>
        )}
      </div>

      {error && <p className="text-xs text-red-600">{error}</p>}
      {!r && !error && <p className="text-xs text-gray-500">Add appliances with their watts to see the system.</p>}
      {r && (
        <div className={`space-y-3 ${busy ? 'opacity-60' : ''}`}>
          <div className="grid grid-cols-3 gap-2">
            <Need icon={Zap} label="Inverter" value={`${r.need_kva} kVA`} />
            <Need icon={BatteryCharging} label="Battery" value={`${r.need_kwh} kWh`} />
            <Need icon={Sun} label="Panels" value={solar && r.need_panels ? `${r.need_panels} × ${r.panel_w}W` : 'None'} />
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <Option title="Custom system" best={r.recommend === 'custom'}
              name={custom ? 'Sized to this load' : undefined} price={custom?.price} exVat={exVat}
              lines={custom ? [custom.system.inverter, custom.system.battery, custom.system.panels].filter(Boolean) as string[] : []}
              empty="Items has no inverter or battery to build one from."
              action={custom && onFinance ? () => onFinance({ label: 'Custom system', price: custom.price }) : undefined}
              extra={custom && canQuote ? (
                <Link href={`/staff/quote-builder/?cq=${encodeURIComponent(JSON.stringify(custom.input))}`} className="text-xs text-empire-gold-dark underline">
                  Open in the Custom quote builder
                </Link>
              ) : undefined} />
            <Option title="Standard package (alternative)" best={r.recommend === 'package'}
              name={pkg?.name} price={pkg?.price} exVat={exVat}
              lines={pkg ? [`${pkg.inverter_kva} kVA inverter`, `${pkg.battery_kwh} kWh battery`, pkg.panels ? `${pkg.panels} panels (${pkg.panel_kwp} kWp)` : 'No panels'] : []}
              empty="No standard package is big enough."
              action={pkg && onFinance ? () => onFinance({ label: pkg.name, price: pkg.price, pkg: pkg.name }) : undefined} />
          </div>
          {r.why && r.recommend && <p className="text-xs text-empire-navy"><b>Suggested: the {r.recommend === 'package' ? 'standard package' : 'custom system'}.</b> {r.why}</p>}
          {r.notes?.map((n) => <p key={n} className="text-xs text-amber-700">{n}</p>)}
          {custom?.warnings?.map((w) => <p key={w} className="text-[11px] text-amber-700">{w}</p>)}
          <p className="text-[11px] text-gray-500">Prices {exVat}{r.vatSuspended ? ' (Nigeria Tax Act 2025)' : ''}, supply and installation included. {r.basis} An estimate: a site assessment confirms the system.</p>
          {onAttach && (
            <button type="button" className="btn-gold w-full justify-center py-2.5 text-sm"
              onClick={() => onAttach({
                loads: loads.filter((l) => Number(l.watts) > 0), summary, custom_input: custom?.input, daily_kwh: r.daily_kwh, peak_w: r.peak_w,
              })}>
              {attachText}
            </button>
          )}
          <ShareButtons text={summary} subject="Empire solar: your power needs" compact />
        </div>
      )}
    </section>
  )
}

function Need({ icon: Icon, label, value }: { icon: React.ElementType; label: string; value: string }) {
  return (
    <div className="rounded-lg border border-gray-100 bg-white p-2 text-center">
      <Icon size={16} className="mx-auto text-empire-gold-dark" />
      <p className="mt-0.5 text-[10px] uppercase tracking-wide text-gray-500">{label}</p>
      <p className="text-sm font-bold text-empire-navy">{value}</p>
    </div>
  )
}

function Option({ title, best, name, price, lines, empty, action, extra, exVat = 'excl. VAT' }: {
  title: string; best: boolean; name?: string; price?: number; exVat?: string; lines: string[]; empty: string; action?: () => void; extra?: React.ReactNode
}) {
  return (
    <div className={`rounded-lg border-2 bg-white p-3 ${best ? 'border-emerald-500' : 'border-gray-100'}`}>
      <div className="flex items-center justify-between">
        <p className="text-[11px] font-semibold uppercase tracking-wide text-gray-500">{title}</p>
        {best && <span className="rounded-full bg-emerald-600 px-2 py-0.5 text-[10px] font-bold text-white">Suggested</span>}
      </div>
      {name ? (
        <>
          <p className="mt-1 font-heading font-bold text-empire-navy">{name}</p>
          {price ? <p className="text-lg font-extrabold text-empire-navy">{fmtMoney(price)} <span className="text-[11px] font-normal text-gray-500">{exVat}</span></p> : null}
          <ul className="mt-1 space-y-0.5 text-xs text-gray-700">{lines.map((l) => <li key={l}>• {l}</li>)}</ul>
          <div className="mt-2 flex flex-wrap items-center gap-3">
            {action && <button type="button" onClick={action} className="btn-gold px-3 py-1.5 text-xs">Finance this</button>}
            {extra}
          </div>
        </>
      ) : <p className="mt-1 text-xs text-gray-500">{empty}</p>}
    </div>
  )
}
