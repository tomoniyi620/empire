'use client'
import { fmtValue, type OpsRow } from '@/lib/ops'

const money = (v: any) => fmtValue({ key: 'm', label: '', type: 'money' } as any, v)

/** What the Items tab says about the chosen item code, shown under the field on a PO line. */
export function ItemInfo({ items, code, markup }: Readonly<{ items: OpsRow[] | undefined; code: string; markup?: number }>) {
  if (!code.trim()) return null
  if (!items) return <p className="mt-1 text-[11px] text-gray-400">Loading item details…</p>
  const it = items.find((r) => String(r.item_code ?? '').toLowerCase() === code.trim().toLowerCase())
  if (!it) return <p className="mt-1 text-[11px] text-red-600">Not in Items. Pick a code from the list.</p>
  const make = [it.make, it.model_spec].filter(Boolean).join(' ')
  return (
    <dl className="mt-1.5 grid grid-cols-2 gap-x-3 gap-y-1 rounded-md border border-gray-200 bg-white p-2.5 text-xs">
      <div className="col-span-2"><dt className="text-[10px] text-gray-400">Description</dt><dd className="text-gray-800">{it.description || '—'}</dd></div>
      {make && <div><dt className="text-[10px] text-gray-400">Make / model</dt><dd className="text-gray-800">{make}</dd></div>}
      {it.capacity_w_kva_kwh && <div><dt className="text-[10px] text-gray-400">Capacity</dt><dd className="text-gray-800">{it.capacity_w_kva_kwh}</dd></div>}
      {'standard_unit_cost' in it && (
        <div><dt className="text-[10px] text-gray-400">Standard unit cost</dt><dd className="text-gray-800">{money(it.standard_unit_cost)}{it.unit ? ` / ${it.unit}` : ''}</dd></div>
      )}
      {it.preferred_supplier && <div><dt className="text-[10px] text-gray-400">Preferred supplier</dt><dd className="text-gray-800">{it.preferred_supplier}</dd></div>}
      {markup !== undefined && (
        <div className="col-span-2 border-t border-gray-100 pt-1">
          <dt className="text-[10px] text-gray-400">Price on the quote if you leave Unit price blank (cost + {Math.round(markup * 100)}% markup)</dt>
          <dd className="font-semibold text-empire-navy">
            {!('standard_unit_cost' in it) ? 'Worked out from the Items cost when you save'
              : Number(it.standard_unit_cost) > 0 ? money(Math.round(Number(it.standard_unit_cost) * (1 + markup))) : 'No cost in Items: type a unit price'}
          </dd>
        </div>
      )}
    </dl>
  )
}

/** PO lines not on any purchase order yet: tick the ones this PO should carry. */
export function PoLinesPicker({
  lines, items, onPo, selected, setSelected,
}: Readonly<{
  lines: OpsRow[] | undefined
  items: OpsRow[] | undefined
  onPo: OpsRow[]
  selected: string[]
  setSelected: (keys: string[]) => void
}>) {
  if (!lines) return <p className="text-xs text-gray-500">Loading PO lines…</p>
  const open = lines.filter((l) => !String(l.po_no ?? '').trim())
  const supplierOf = (code: string) =>
    items?.find((i) => String(i.item_code ?? '').toLowerCase() === code.toLowerCase())?.preferred_supplier || ''
  const picked = open.filter((l) => selected.includes(l._key))
  const total = [...onPo, ...picked].reduce((s, l) => s + (Number(l.line_total_incl_vat) || 0), 0)
  const toggle = (k: string) => setSelected(selected.includes(k) ? selected.filter((x) => x !== k) : [...selected, k])

  return (
    <div className="rounded-md border border-gray-200 bg-white">
      <div className="flex items-center justify-between border-b border-gray-100 px-3 py-2">
        <span className="text-sm font-medium text-empire-navy">Lines entered earlier, waiting for a PO: tick to add them</span>
        {open.length > 1 && (
          <button type="button" className="text-xs text-empire-gold-dark"
            onClick={() => setSelected(picked.length === open.length ? [] : open.map((l) => l._key))}>
            {picked.length === open.length ? 'Untick all' : 'Tick all'}
          </button>
        )}
      </div>
      {onPo.length > 0 && (
        <p className="px-3 pt-2 text-[11px] text-gray-500">{onPo.length} line{onPo.length === 1 ? '' : 's'} already on this PO.</p>
      )}
      {open.length === 0 ? (
        <p className="px-3 py-2.5 text-xs text-gray-500">
          No PO lines waiting. Add lines in the PO lines tab first (leave their PO no. blank), then come back here.
        </p>
      ) : (
        <ul className="divide-y divide-gray-100">
          {open.map((l) => {
            const sup = supplierOf(String(l.item_code ?? ''))
            return (
              <li key={l._key}>
                <label className="flex cursor-pointer items-start gap-2.5 px-3 py-2">
                  <input type="checkbox" className="mt-0.5" checked={selected.includes(l._key)} onChange={() => toggle(l._key)} />
                  <span className="min-w-0 flex-1 text-xs">
                    <span className="block font-medium text-gray-800">{l.item_code} · {l.description}</span>
                    <span className="block text-gray-500">
                      Qty {l.qty_ordered ?? 0} × {money(l.unit_cost_used)} = {money(l.line_total_incl_vat)}
                      {sup ? ` · usually from ${sup}` : ''}
                    </span>
                  </span>
                </label>
              </li>
            )
          })}
        </ul>
      )}
      <div className="flex justify-between border-t border-gray-100 px-3 py-2 text-xs">
        <span className="text-gray-500">PO total incl. VAT {picked.length ? 'with ticked lines' : ''}</span>
        <span className="font-semibold text-empire-navy">{money(total)}</span>
      </div>
    </div>
  )
}
