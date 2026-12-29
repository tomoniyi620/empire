'use client'
import { useMemo, useState } from 'react'
import MoneyInput from '@/components/MoneyInput'
import { useQueries } from '@tanstack/react-query'
import { ChevronDown, Plus, Trash2, Undo2 } from 'lucide-react'
import { ALWAYS_VAT, createRow, deleteRow, errorMessage, fmtValue, getRows, updateRow, vatSuspendedOn, type OpsColumn, type OpsMeta, type OpsRow, type OpsSheet } from '@/lib/ops'
import SearchSelect, { rowSub, type PickOption } from './SearchSelect'

/** Documents whose lines are entered right on the document's own form. */
export interface LineCfg {
  sheet: string
  parentKey: string
  item?: string
  desc?: string
  qty: string
  price?: string
  vat?: string
  qty2?: string
  noun: string
}

export const LINE_CFG: Record<string, LineCfg> = {
  Quotations: { sheet: 'Quotation_Lines', parentKey: 'quote_no', item: 'item_code_optional', desc: 'description_overrides_item_name', qty: 'qty', price: 'unit_price_excl_vat', vat: 'vat_applies', noun: 'quotation' },
  Invoices: { sheet: 'Invoice_Lines', parentKey: 'invoice_no', desc: 'description', qty: 'qty', price: 'unit_price_excl_vat', vat: 'vat_applies', noun: 'invoice' },
  Purchase_Orders: { sheet: 'PO_Lines', parentKey: 'po_no', item: 'item_code', desc: 'brand_model_ordered', qty: 'qty_ordered', price: 'unit_cost_override', vat: 'supplier_charges_vat', noun: 'purchase order' },
  RFQs: { sheet: 'RFQ_Lines', parentKey: 'rfq_no', item: 'item_code', desc: 'description', qty: 'qty', price: 'unit_price', noun: 'request for quotation' },
  Work_Orders: { sheet: 'WO_Lines', parentKey: 'wo_no', item: 'item_code', qty: 'qty_required', qty2: 'qty_installed', noun: 'work order' },
}

/** Line tabs that are no longer opened on their own: their lines live on the document's form. */
export const INLINE_LINE_SHEETS = Object.values(LINE_CFG).map((c) => c.sheet)

export interface LineDraft {
  id: string
  key?: string
  values: Record<string, string>
  row?: OpsRow
  dirty: boolean
  deleted: boolean
}

let seq = 0
const str = (v: any) => (v === null || v === undefined ? '' : String(v))
/** A quotation discount line: item DISC, or no item and a description starting "Discount". It always takes money off. */
const isDiscount = (cfg: LineCfg, v: Record<string, string>) => cfg.noun === 'quotation' && (v.item_code_optional?.trim()
  ? v.item_code_optional.trim().toUpperCase() === 'DISC' : /^\s*discount/i.test(v.description_overrides_item_name || ''))
const pctOf = (v: string) => { const p = Math.abs(Number(String(v || '').replace('%', '')) || 0); return Math.min(1, p > 1 ? p / 100 : p) }

export function lineInputs(cfg: LineCfg, sheet: OpsSheet): OpsColumn[] {
  return sheet.columns.filter((c) => c.input && !c.hidden && c.key !== cfg.parentKey)
}

export function blankLine(cfg: LineCfg, sheet: OpsSheet): LineDraft {
  const values: Record<string, string> = {}
  for (const c of lineInputs(cfg, sheet)) values[c.key] = ''
  if (cfg.vat) values[cfg.vat] = 'Yes'
  if (cfg.qty) values[cfg.qty] = '1'
  return { id: `n${++seq}`, values, dirty: false, deleted: false }
}

export function draftsFrom(cfg: LineCfg, sheet: OpsSheet, rows: OpsRow[], parentNo: string): LineDraft[] {
  const want = parentNo.trim().toLowerCase()
  return rows
    .filter((r) => want && String(r[cfg.parentKey] ?? '').trim().toLowerCase() === want)
    .map((r) => {
      const values: Record<string, string> = {}
      for (const c of lineInputs(cfg, sheet)) values[c.key] = c.type === 'date' ? str(r[c.key]).slice(0, 10) : str(r[c.key])
      return { id: r._key, key: r._key, values, row: r, dirty: false, deleted: false }
    })
}

const isBlank = (cfg: LineCfg, d: LineDraft) =>
  ![cfg.item, cfg.desc, cfg.price].some((k) => k && d.values[k]?.trim())

/** A warranty-plan line on a quote is kept in step with the quote's Warranty plan field: not edited here. */
const isPlanLine = (d: LineDraft) => !!d.row?.warranty_plan && !d.row?.item_code_optional && !d.row?.extended_warranty_no_optional

/** Lines that would not save: say why, so the whole document is not half saved. */
export function checkLines(cfg: LineCfg, drafts: LineDraft[], items?: OpsRow[]): string | null {
  for (const [i, d] of drafts.entries()) {
    if (d.deleted || (!d.key && isBlank(cfg, d)) || isPlanLine(d)) continue
    const n = `Line ${i + 1}`
    if ((cfg.noun === 'purchase order' || cfg.noun === 'work order') && !d.values[cfg.item!]?.trim()) return `${n}: choose the item`
    if ((cfg.noun === 'purchase order' || cfg.noun === 'work order') && sizesFor(d.values[cfg.item!]).length > 0 && !d.values.size?.trim()) return `${n}: choose the size (e.g. 63A or 9-way)`
    if (cfg.noun === 'invoice' && !d.values.description?.trim() && !d.values.extended_warranty_no_optional?.trim()) return `${n}: type a description`
    if (cfg.noun === 'invoice' && !d.values.unit_price_excl_vat?.trim() && !d.values.extended_warranty_no_optional?.trim()) return `${n}: type the unit price`
    if (isDiscount(cfg, d.values)) {
      if (!d.values.unit_price_excl_vat?.trim() && !d.values.discount_percent?.trim()) return `${n}: type the amount off or the discount %`
    } else if (cfg.noun === 'quotation' && !d.values.item_code_optional?.trim() && !d.values.extended_warranty_no_optional?.trim()) {
      if (!d.values.description_overrides_item_name?.trim()) return `${n}: choose an item or type a description`
      if (!d.values.unit_price_excl_vat?.trim()) return `${n}: type the unit price (it has no item to price from)`
    }
    // installation (SVC-INST) with no standard cost in Items: the fee for this job must be typed
    if (cfg.noun === 'quotation' && String(d.values.item_code_optional || '').trim().toUpperCase() === 'SVC-INST' && !d.values.unit_price_excl_vat?.trim()) {
      const it = items?.find((i) => String(i.item_code ?? '').toUpperCase() === 'SVC-INST')
      if (!it || !(Number(it.standard_unit_cost) > 0)) return `${n}: type the installation fee for this job (unit price of SVC-INST)`
    }
    const q = Number(d.values[cfg.qty] || 0)
    if (!(q > 0) && !(cfg.noun === 'invoice' && d.values.extended_warranty_no_optional)) return `${n}: the quantity must be more than 0`
  }
  return null
}

/** Saves the lines' changes after the document is saved. Returns a short summary and any failures. */
export async function saveLines(cfg: LineCfg, sheet: OpsSheet, drafts: LineDraft[], parentNo: string) {
  let added = 0, changed = 0, removed = 0
  const failed: string[] = []
  const cols = lineInputs(cfg, sheet)
  for (const [i, d] of drafts.entries()) {
    const body: Record<string, any> = {}
    for (const c of cols) body[c.key] = (d.values[c.key] ?? '').trim()
    try {
      if (d.deleted) {
        if (d.key) { await deleteRow(sheet.name, d.key); removed++ }
      } else if (!d.key) {
        if (isBlank(cfg, d)) continue
        await createRow(sheet.name, { ...body, [cfg.parentKey]: parentNo })
        added++
      } else if (d.dirty) {
        await updateRow(sheet.name, d.key, { ...body, [cfg.parentKey]: parentNo })
        changed++
      }
    } catch (err) {
      failed.push(`Line ${i + 1}: ${errorMessage(err, 'not saved')}`)
    }
  }
  const parts = [added && `${added} line${added === 1 ? '' : 's'} added`, changed && `${changed} changed`, removed && `${removed} removed`].filter(Boolean)
  return { summary: parts.join(', '), failed }
}

const money = (v: any) => fmtValue({ key: 'm', label: '', type: 'money' } as any, v)

/** Items ordered and stocked by size (the same list as the server's BuildList.sizesFor). */
const SIZES: Record<string, string[]> = {
  'ACC-DCBRK': ['63A', '100A', '125A', '125A MCCB', 'over 125A'],
  'ACC-ACBRK': ['63A', 'over 63A'],
  'ACC-DB': ['4-way', '6-way', '9-way', '12-way'],
}
export const sizesFor = (code?: string) => SIZES[String(code || '').trim().toUpperCase()] || []

export default function LinesEditor({
  meta, cfg, sheet, drafts, setDrafts, editable, loading, extra, seed, docDate,
}: Readonly<{
  /** Fills an empty document from a standard list, e.g. a work order from its package */
  seed?: { label: string; lines: { item?: string; qty: number; size?: string; why?: string; desc?: string; unit?: string }[] }
  /** Added to the lines for the document's total, e.g. a quote's package (incl. VAT) */
  extra?: { label: string; amount: number }
  docDate?: string
  meta: OpsMeta
  cfg: LineCfg
  sheet: OpsSheet
  drafts: LineDraft[]
  setDrafts: (f: (d: LineDraft[]) => LineDraft[]) => void
  editable: boolean
  loading: boolean
}>) {
  const cols = lineInputs(cfg, sheet)
  const vatRate = Number(meta.settings?.vatRate ?? 0.075)
  // quotes and invoices: no VAT on solar equipment while it is VAT-suspended (maintenance and warranty keep it)
  const suspended = (cfg.noun === 'quotation' || cfg.noun === 'invoice') && vatSuspendedOn(meta.settings, docDate)
  const markup = Number(meta.settings?.markup ?? 0.2)
  const [open, setOpen] = useState<string | null>(null)

  // choices for the line's pick-from-a-list fields (item code, extended warranty ...)
  const refCols = cols.filter((c) => c.type === 'ref' && c.ref && meta.sheets.some((s) => s.name === c.ref!.sheet))
  const refSheets = Array.from(new Set(refCols.map((c) => c.ref!.sheet)))
  const qs = useQueries({ queries: refSheets.map((n) => ({ queryKey: ['ops-rows', n], queryFn: () => getRows(n), staleTime: 60_000 })) })
  const rowsOf = (n: string) => qs[refSheets.indexOf(n)]?.data
  const items = rowsOf('Items')
  const options = useMemo(() => {
    const out: Record<string, PickOption[]> = {}
    for (const c of refCols) {
      const target = meta.sheets.find((s) => s.name === c.ref!.sheet)
      const tk = target?.columns.find((t) => t.col === c.ref!.col)?.key
      const data = rowsOf(c.ref!.sheet)
      if (!tk || !data) continue
      const seen = new Map<string, string>()
      for (const r of data) {
        const v = r[tk]
        if (v === null || v === undefined || v === '' || seen.has(String(v))) continue
        let sub = rowSub(r, tk)
        if (c.ref!.sheet === 'Items') sub = [r.category, r.description, [r.make, r.model_spec].filter(Boolean).join(' '), r.standard_unit_cost ? `cost ${money(r.standard_unit_cost)}` : ''].filter(Boolean).join(' · ')
        seen.set(String(v), sub)
      }
      out[c.key] = Array.from(seen, ([value, sub]) => ({ value, sub }))
    }
    return out
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [qs.map((q) => q.dataUpdatedAt).join(','), sheet.name])

  const item = (code: string) => items?.find((i) => String(i.item_code ?? '').toLowerCase() === code.trim().toLowerCase())

  /** The line's value as the app will work it out when saved (the saved figure for unchanged lines). */
  function estimate(d: LineDraft): { unit: number; total: number } | null {
    if (!cfg.price) return null
    if (d.key && !d.dirty && d.row) {
      return { unit: Number(d.row.unit_price_used ?? d.row.unit_cost_used ?? 0), total: Number(d.row.line_total_incl_vat ?? 0) }
    }
    const v = d.values
    const it = cfg.item ? item(v[cfg.item] || '') : undefined
    if (isDiscount(cfg, v)) {
      // % of the other lines here (the package, if any, is added when saved); else the amount, always taken off
      const pct = pctOf(v.discount_percent)
      const base = pct > 0 ? drafts.filter((o) => o !== d && !o.deleted && !isPlanLine(o) && !isDiscount(cfg, o.values) && !o.values.extended_warranty_no_optional)
        .reduce((sum, o) => { const q = Number(o.values[cfg.qty] || 0); const oi = cfg.item ? item(o.values[cfg.item] || '') : undefined
          const u = o.values[cfg.price!]?.trim() ? Number(o.values[cfg.price!]) : oi ? Math.round(Number(oi.standard_unit_cost || 0) * (1 + markup)) : 0
          return sum + q * u }, 0) : 0
      const line = pct > 0 ? -Math.round(base * pct) : -Math.abs(Number(v[cfg.qty] || 1) * Number(v[cfg.price] || 0))
      const vatD = v.vat_override?.trim() ? Number(v.vat_override) : (v[cfg.vat!] || '').toLowerCase() === 'yes' ? line * (suspended ? 0 : vatRate) : 0
      return { unit: line, total: line + vatD }
    }
    let unit = Number(v[cfg.price] || 0)
    if (!v[cfg.price]?.trim() && it) unit = cfg.noun === 'quotation' ? Math.round(Number(it.standard_unit_cost || 0) * (1 + markup)) : Number(it.standard_unit_cost || 0)
    const line = Number(v[cfg.qty] || 0) * unit
    const desc = [cfg.desc ? v[cfg.desc] : '', it?.description, v.warranty_plan ? 'warranty' : '', v.extended_warranty_no_optional ? 'warranty' : ''].join(' ')
    const rate = suspended && !ALWAYS_VAT.test(desc) ? 0 : vatRate
    const vat = v.vat_override?.trim() ? Number(v.vat_override) : (v[cfg.vat!] || '').toLowerCase() === 'yes' ? line * rate : 0
    return { unit, total: line + vat }
  }

  const live = drafts.filter((d) => !d.deleted && !(!d.key && isBlank(cfg, d)) && !isPlanLine(d))
  const total = live.reduce((s, d) => s + (estimate(d)?.total || 0), 0)

  const set = (id: string, key: string, val: string) =>
    setDrafts((ds) => ds.map((d) => (d.id === id ? { ...d, values: { ...d.values, [key]: val }, dirty: true } : d)))
  const fillFromSeed = () => {
    if (!seed) return
    const made = seed.lines.map((l) => {
      const b = blankLine(cfg, sheet)
      if (cfg.item && l.item) b.values[cfg.item] = l.item
      b.values[cfg.qty] = l.qty ? String(l.qty) : ''
      if (cfg.desc && l.desc) b.values[cfg.desc] = l.desc
      if (l.unit && sheet.columns.some((c) => c.key === 'unit')) b.values.unit = l.unit
      // a breaker or box comes with its size; a part from a build rule says how its quantity was worked out
      if (l.size && sheet.columns.some((c) => c.key === 'size')) b.values.size = l.size
      if (l.why && sheet.columns.some((c) => c.key === 'notes')) b.values.notes = l.why
      b.dirty = true
      return b
    })
    setDrafts((ds) => [...ds.filter((d) => d.key || !isBlank(cfg, d)), ...made])
  }
  const hasLines = drafts.some((d) => !d.deleted && (d.key || !isBlank(cfg, d)))
  const add = () => {
    const b = blankLine(cfg, sheet)
    setDrafts((ds) => [...ds, b])
  }
  const remove = (d: LineDraft) =>
    setDrafts((ds) => (d.key ? ds.map((x) => (x.id === d.id ? { ...x, deleted: !x.deleted } : x)) : ds.filter((x) => x.id !== d.id)))

  const field = 'w-full border border-gray-200 rounded-md px-2.5 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold disabled:bg-gray-50 disabled:text-gray-600'

  function input(d: LineDraft, c: OpsColumn, ro: boolean, ph?: string) {
    const v = d.values[c.key] ?? ''
    const on = (nv: string) => set(d.id, c.key, nv)
    if (c.type === 'ref') {
      // swapping an item: others of the same kind (inverters, batteries, panels ...) come first
      let opts = options[c.key] || []
      const cat = c.ref!.sheet === 'Items' && v ? String(item(v)?.category ?? '') : ''
      if (cat) opts = [...opts.filter((o) => String(item(o.value)?.category ?? '') === cat), ...opts.filter((o) => String(item(o.value)?.category ?? '') !== cat)]
      return <SearchSelect options={opts} value={v} onChange={on} disabled={ro}
        loading={!options[c.key]} placeholder={ph || 'Choose…'} />
    }
    if (c.type === 'select' || c.type === 'yesno') {
      return (
        <select value={v} onChange={(e) => on(e.target.value)} disabled={ro} className={field}>
          <option value="">—</option>
          {(c.options || []).map((o) => <option key={o} value={o}>{o}</option>)}
          {v && !(c.options || []).includes(v) && <option value={v}>{v}</option>}
        </select>
      )
    }
    if (c.type === 'date') return <input type="date" value={v} onChange={(e) => on(e.target.value)} disabled={ro} className={field} />
    if (c.key === cfg.qty || c.key === cfg.qty2) {
      // quantity: pick from the list or type any number
      return <input inputMode="decimal" list={QTY_LIST} value={v} placeholder={ph} disabled={ro} className={field} autoComplete="off"
        onChange={(e) => on(e.target.value.replace(/[^0-9.]/g, ''))} />
    }
    if (c.type === 'money') return <MoneyInput value={v} onChange={on} placeholder={ph} disabled={ro} className={field} />
    if (c.type === 'number') {
      return <input inputMode="decimal" value={v} placeholder={ph} disabled={ro} className={field}
        onChange={(e) => on(e.target.value.replace(/[^0-9.\-]/g, ''))} />
    }
    return <input value={v} placeholder={ph} onChange={(e) => on(e.target.value)} disabled={ro} className={field} />
  }

  const colOf = (k?: string) => (k ? cols.find((c) => c.key === k) : undefined)
  const main = [cfg.item, cfg.desc, cfg.qty, cfg.price, cfg.vat, cfg.qty2, 'warranty_plan', 'warranty_years', 'discount_percent', 'size']
  const more = cols.filter((c) => !main.includes(c.key))

  return (
    <div className="rounded-md border border-gray-200 bg-white">
      <QtyChoices />
      <div className="flex items-center justify-between border-b border-gray-100 px-3 py-2">
        <span className="text-sm font-medium text-empire-navy">Lines on this {cfg.noun}</span>
        {editable && (
          <button type="button" onClick={add} className="flex items-center gap-1 text-xs font-medium text-empire-gold-dark">
            <Plus size={14} /> Add line
          </button>
        )}
      </div>
      {editable && seed && !loading && !hasLines && seed.lines.length > 0 && (
        <div className="border-b border-gray-100 px-3 py-2.5">
          <button type="button" onClick={fillFromSeed}
            className="w-full rounded-md border border-empire-gold/60 bg-empire-gold/10 px-3 py-2 text-sm font-medium text-empire-navy">
            {seed.label}
          </button>
          <p className="mt-1 text-[11px] text-gray-500">Then change any item, e.g. another make of panel, inverter or battery: tap the item and pick from the list.</p>
        </div>
      )}
      {/* a purchase order: one switch for the supplier's VAT on every line; each line can still be changed on its own */}
      {cfg.noun === 'purchase order' && cfg.vat && editable && !loading && drafts.some((d) => !d.deleted) && (() => {
        const lines = drafts.filter((d) => !d.deleted)
        const on = lines.filter((d) => (d.values[cfg.vat!] || '').toLowerCase() === 'yes').length
        const setAll = (v: 'Yes' | 'No') => setDrafts((ds) => ds.map((d) => (d.deleted || d.values[cfg.vat!] === v ? d : { ...d, values: { ...d.values, [cfg.vat!]: v }, dirty: true })))
        return (
          <div className="border-b border-gray-100 px-3 py-2 flex flex-wrap items-center justify-between gap-2">
            <span className="text-xs text-gray-700">Supplier VAT on all lines
              <span className="block text-[11px] text-gray-500">{on === lines.length ? 'On for every line' : on === 0 ? 'Off for every line' : `On for ${on} of ${lines.length} lines`}</span></span>
            <span className="inline-flex rounded-md border border-gray-200 overflow-hidden text-xs">
              <button type="button" onClick={() => setAll('Yes')} className={`px-3 py-1.5 ${on === lines.length ? 'bg-empire-navy text-white' : 'bg-white text-gray-700'}`}>VAT on</button>
              <button type="button" onClick={() => setAll('No')} className={`px-3 py-1.5 border-l ${on === 0 ? 'bg-empire-navy text-white' : 'bg-white text-gray-700'}`}>VAT off</button>
            </span>
          </div>
        )
      })()}
      {loading ? (
        <p className="px-3 py-2.5 text-xs text-gray-500">Loading lines…</p>
      ) : drafts.length === 0 ? (
        <p className="px-3 py-2.5 text-xs text-gray-500">No lines yet.{editable ? ' Tap Add line.' : ''}</p>
      ) : (
        <ol className="divide-y divide-gray-100">
          {drafts.map((d, i) => {
            const plan = isPlanLine(d)
            const ro = !editable || d.deleted || plan
            const est = estimate(d)
            const it = cfg.item ? item(d.values[cfg.item] || '') : undefined
            const descCol = colOf(cfg.desc), priceCol = colOf(cfg.price)
            const disc = isDiscount(cfg, d.values), pctCol = colOf('discount_percent')
            return (
              <li key={d.id} className={`px-3 py-2.5 space-y-2 ${d.deleted ? 'opacity-50' : ''}`}>
                <div className="flex items-start gap-2">
                  <span className="mt-2 w-5 shrink-0 text-[11px] text-gray-400">{i + 1}.</span>
                  <div className="min-w-0 flex-1 space-y-2">
                    {plan ? (
                      <p className="text-xs text-gray-700">
                        {d.row?.description_used || 'Extended warranty'}
                        <span className="block text-[11px] text-gray-400">Set by the Warranty plan field above.</span>
                      </p>
                    ) : (
                      <>
                        {cfg.item && colOf(cfg.item) && input(d, colOf(cfg.item)!, ro, cfg.noun === 'quotation' ? 'Item (optional): search code or name' : 'Item: search code or name')}
                        {/* breakers and breaker boxes are ordered and stocked by size */}
                        {colOf('size') && (sizesFor(d.values[cfg.item!]).length > 0 || d.values.size) && (
                          <label className="block">
                            <span className="block text-[10px] text-gray-500">Size</span>
                            <select value={d.values.size || ''} onChange={(e) => set(d.id, 'size', e.target.value)} disabled={ro} className={field}>
                              <option value="">Choose the size…</option>
                              {[...sizesFor(d.values[cfg.item!]), ...(d.values.size && !sizesFor(d.values[cfg.item!]).includes(d.values.size) ? [d.values.size] : [])]
                                .map((o) => <option key={o} value={o}>{o}</option>)}
                            </select>
                          </label>
                        )}
                        {descCol && input(d, descCol, ro,
                          cfg.noun === 'quotation' ? (it ? `Blank = "${it.description}"` : 'Description (when there is no item)')
                          : cfg.noun === 'purchase order' ? (it ? `Brand / model (blank = ${[it.make, it.model_spec].filter(Boolean).join(' ') || 'as in Items'})` : 'Brand / model ordered')
                          : 'Description')}
                        <div className="grid grid-cols-3 gap-2">
                          <label className="block">
                            <span className="block text-[10px] text-gray-500">{cfg.noun === 'work order' ? 'Qty required' : 'Qty'}</span>
                            {input(d, colOf(cfg.qty)!, ro)}
                          </label>
                          {priceCol && (
                            <label className="block">
                              <span className="block text-[10px] text-gray-500">{disc ? 'Amount off (₦)' : `${cfg.noun === 'purchase order' ? 'Unit cost' : 'Unit price'} ex VAT`}</span>
                              {input(d, priceCol, ro, it && String(it.item_code).toUpperCase() === 'SVC-INST' && !(Number(it.standard_unit_cost) > 0) ? 'Installation fee'
                                : it ? String(est && !d.values[cfg.price!] ? est.unit : '') || 'From Items' : '')}
                            </label>
                          )}
                          {disc && pctCol && (
                            <label className="block">
                              <span className="block text-[10px] text-gray-500">or % off</span>
                              {input(d, pctCol, ro, 'e.g. 10')}
                            </label>
                          )}
                          {cfg.vat && colOf(cfg.vat) && (
                            <label className="block">
                              <span className="block text-[10px] text-gray-500">{cfg.noun === 'purchase order' ? 'Supplier VAT' : 'VAT'}</span>
                              {input(d, colOf(cfg.vat)!, ro)}
                            </label>
                          )}
                          {cfg.qty2 && colOf(cfg.qty2) && (
                            <label className="block">
                              <span className="block text-[10px] text-gray-500">Qty installed</span>
                              {input(d, colOf(cfg.qty2)!, ro)}
                            </label>
                          )}
                          {cfg.noun === 'work order' && d.row && (
                            <div className="text-[11px] text-gray-500 pt-3">
                              Issued {d.row.qty_issued ?? 0}{d.row.line_status ? ` · ${d.row.line_status}` : ''}
                            </div>
                          )}
                        </div>
                      </>
                    )}
                    <div className="flex items-center justify-between gap-2">
                      {more.length > 0 && !plan ? (
                        <button type="button" onClick={() => setOpen(open === d.id ? null : d.id)} className="flex items-center gap-1 text-[11px] text-gray-500">
                          More <ChevronDown size={12} className={open === d.id ? 'rotate-180' : ''} />
                        </button>
                      ) : <span />}
                      {est && <span className="text-xs font-semibold text-empire-navy">{money(est.total)}<span className="font-normal text-gray-400"> incl. VAT</span></span>}
                    </div>
                    {open === d.id && !plan && (
                      <div className="grid grid-cols-2 gap-2">
                        {more.map((c) => (
                          <label key={c.key} className="block">
                            <span className="block text-[10px] text-gray-500">{c.label}</span>
                            {input(d, c, ro)}
                          </label>
                        ))}
                      </div>
                    )}
                  </div>
                  {editable && !plan && (
                    <button type="button" onClick={() => remove(d)} aria-label={d.deleted ? 'Keep line' : 'Remove line'}
                      className="mt-1 p-1.5 text-gray-400 hover:text-red-600">
                      {d.deleted ? <Undo2 size={16} /> : <Trash2 size={16} />}
                    </button>
                  )}
                </div>
              </li>
            )
          })}
        </ol>
      )}
      {editable && drafts.length > 0 && (
        <button type="button" onClick={add} className="w-full flex items-center justify-center gap-1 border-t border-gray-100 py-2 text-xs font-medium text-empire-gold-dark">
          <Plus size={14} /> Add another line
        </button>
      )}
      {cfg.price && (
        <div className="border-t border-gray-100 px-3 py-2 text-xs space-y-1">
          <div className="flex items-start justify-between gap-3">
            <span className="text-gray-500">{extra ? 'Extra lines incl. VAT' : 'Lines total incl. VAT'}</span>
            <span className={`shrink-0 text-empire-navy ${extra ? '' : 'font-semibold'}`}>{money(total)}</span>
          </div>
          {extra && (
            <>
              <div className="flex items-start justify-between gap-3">
                <span className="text-gray-500">{extra.label}</span>
                <span className="shrink-0 text-empire-navy">{money(extra.amount)}</span>
              </div>
              <div className="flex items-start justify-between gap-3 border-t border-gray-100 pt-1 text-sm">
                <span className="font-medium text-empire-navy">Total incl. VAT</span>
                <span className="shrink-0 font-semibold text-empire-navy">{money(total + extra.amount)}</span>
              </div>
            </>
          )}
        </div>
      )}
    </div>
  )
}

/** The quantities offered in a quantity box's list (any other number can be typed). */
export const QTY_LIST = 'qty-choices'
export const QTY_CHOICES = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 15, 16, 18, 20, 24, 25, 30, 40, 50, 60, 80, 100]
export function QtyChoices() {
  return <datalist id={QTY_LIST}>{QTY_CHOICES.map((n) => <option key={n} value={n} />)}</datalist>
}

/** The package chosen on a quote: its price and what it includes (from Package BOM), shown as soon as it is picked. */
export function PackageSummary({ name, price, vat, bom, bomKey }: Readonly<{
  name: string
  price: number
  vat: number
  bom: OpsRow[] | undefined
  bomKey: string
}>) {
  const parts = (bom || []).filter((r) => Number(r[bomKey] || 0) > 0)
  return (
    <div className="rounded-md border border-empire-gold/50 bg-empire-gold/10">
      <div className="flex items-start justify-between gap-3 px-3 py-2 border-b border-empire-gold/30">
        <div>
          <p className="text-sm font-medium text-empire-navy">Package: {name}</p>
          <p className="text-[11px] text-gray-600">One price on the quote. Add anything extra as lines below.</p>
        </div>
        <div className="text-right shrink-0">
          <p className="text-sm font-semibold text-empire-navy">{money(price)}</p>
          <p className="text-[10px] text-gray-500">excl. VAT{vat ? ` · VAT ${money(vat)}` : ' · no VAT'}</p>
        </div>
      </div>
      {!bom ? (
        <p className="px-3 py-2 text-[11px] text-gray-500">Loading what the package includes…</p>
      ) : parts.length > 0 && (
        <ul className="px-3 py-2 grid gap-0.5">
          {parts.map((r) => (
            <li key={r._key} className="flex justify-between gap-3 text-[11px] text-gray-700">
              <span className="min-w-0 truncate">{r.description || r.item_code}</span>
              <span className="shrink-0 text-gray-500">× {r[bomKey]}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

/** A quote line's value excl. VAT as the app will work it out (typed price, else Items cost + markup). */
export function quoteLineExcl(d: LineDraft, items: OpsRow[] | undefined, markup: number): number {
  if (d.deleted || isPlanLine(d)) return 0
  if (d.key && !d.dirty && d.row) return Number(d.row.line_total_excl_vat || 0)
  const v = d.values
  const it = items?.find((i) => String(i.item_code ?? '').toLowerCase() === (v.item_code_optional || '').trim().toLowerCase())
  const unit = v.unit_price_excl_vat?.trim() ? Number(v.unit_price_excl_vat) : it ? Math.round(Number(it.standard_unit_cost || 0) * (1 + markup)) : 0
  return Number(v.qty || 0) * unit
}

/** Extended warranty price excl. VAT, the same rules as the app: the package's own rates, else per ₦1m of value covered. */
export function warrantyPrice(settings: Record<string, any>, pkg: string, covered: number, valueTyped: boolean, plan: string, years: number): number | null {
  const annual = plan === 'Annual'
  if (!annual && plan !== 'Prepaid') return null
  if (annual) years = 1
  if (!(years >= 1 && years <= 10)) return null
  const all = settings?.ewPackageRates || {}
  const name = Object.keys(all).find((n) => n.toLowerCase() === pkg.trim().toLowerCase())
  const rates = name ? all[name] : null
  if (rates && !valueTyped) {
    if (annual) return Number(rates.annual)
    if (years === 5) return Number(rates.prepaid5)
    if (years === 10) return Number(rates.prepaid10)
  }
  let step = Number(settings?.ewRounding ?? 100)
  if (step <= 0) step = 1
  const perMillion = annual ? Number(settings?.ewAnnualPerMillion ?? 10000) : Number((settings?.ewPrepaidPerMillion || [])[years - 1] ?? 0)
  return Math.ceil(+((covered / 1_000_000) * perMillion / step).toFixed(6)) * step
}
