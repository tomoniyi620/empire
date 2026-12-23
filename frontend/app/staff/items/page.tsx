'use client'
import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Check, Pencil, Percent, Plus, Search } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, fmtMoney, getMeta, getRows, updateRow, type OpsRow } from '@/lib/ops'

/**
 * Items: every item the business buys, installs and sells, searchable, with its cost and the price a quote
 * uses (cost plus the markup in Settings). Whoever can change the Items tab changes costs right in the list,
 * and Edit item opens the item's full form (description, make, model, capacity, supplier, warranty, active ...).
 */
export default function ItemsPage() {
  const qc = useQueryClient()
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const { data: items, isLoading } = useQuery({ queryKey: ['ops-rows', 'Items'], queryFn: () => getRows('Items') })
  const sheet = meta?.sheets.find((s) => s.name === 'Items')
  const canEdit = !!sheet?.canEdit
  const markup = Number(meta?.settings?.markup ?? 0.2)

  const [q, setQ] = useState('')
  const [cat, setCat] = useState('')
  const [showInactive, setShowInactive] = useState(false)
  const [edits, setEdits] = useState<Record<string, string>>({})
  const [saving, setSaving] = useState<string | null>(null)
  const [pct, setPct] = useState('')
  const [bulk, setBulk] = useState(false)

  const cats = useMemo(() => Array.from(new Set((items || []).map((i) => String(i.category ?? '')).filter(Boolean))).sort(), [items])
  const shown = useMemo(() => {
    const t = q.trim().toLowerCase()
    return (items || []).filter((i) => {
      if (cat && String(i.category ?? '') !== cat) return false
      if (!showInactive && String(i.active ?? '').toLowerCase() === 'no') return false
      if (!t) return true
      return ['item_code', 'description', 'make', 'model_spec', 'capacity_w_kva_kwh', 'preferred_supplier', 'category']
        .some((k) => String(i[k] ?? '').toLowerCase().includes(t))
    })
  }, [items, q, cat, showInactive])

  const sell = (cost: number) => Math.round(cost * (1 + markup))

  async function saveCost(it: OpsRow) {
    const raw = edits[it._key]
    if (raw === undefined) return
    const n = Number(raw)
    if (raw.trim() === '' || Number.isNaN(n) || n < 0) { toast.error('Type a cost of 0 or more'); return }
    if (n === Number(it.standard_unit_cost || 0)) { setEdits((e) => { const c = { ...e }; delete c[it._key]; return c }); return }
    setSaving(it._key)
    try {
      await updateRow('Items', it._key, { standard_unit_cost: n })
      toast.success(`${it.item_code}: cost now ${fmtMoney(n)} (quote price ${fmtMoney(sell(n))})`)
      setEdits((e) => { const c = { ...e }; delete c[it._key]; return c })
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not change the cost'))
    } finally {
      setSaving(null)
    }
  }

  async function applyPct() {
    const p = Number(pct)
    if (!pct.trim() || Number.isNaN(p) || p === 0 || p <= -100) { toast.error('Type a percentage, e.g. 10 for a 10% rise or -5 for a 5% cut'); return }
    const list = shown.filter((i) => Number(i.standard_unit_cost) > 0)
    if (!list.length) { toast.error('No items with a cost in this list'); return }
    if (!window.confirm(`${p > 0 ? 'Raise' : 'Cut'} the cost of the ${list.length} item${list.length === 1 ? '' : 's'} shown by ${Math.abs(p)}%? Each change is kept in the audit trail.`)) return
    setBulk(true)
    let ok = 0
    const failed: string[] = []
    for (const it of list) {
      try {
        await updateRow('Items', it._key, { standard_unit_cost: Math.round(Number(it.standard_unit_cost) * (1 + p / 100)) })
        ok++
      } catch (err) {
        failed.push(`${it.item_code}: ${errorMessage(err, 'not changed')}`)
      }
    }
    setBulk(false)
    setPct('')
    qc.invalidateQueries({ queryKey: ['ops-rows'] })
    if (failed.length) toast.error(`${ok} changed; not changed: ${failed.join('; ')}`, { duration: 8000 })
    else toast.success(`${ok} item cost${ok === 1 ? '' : 's'} changed by ${p}%`)
  }

  const field = 'border border-gray-200 rounded-md px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <button type="button" onClick={() => (window.history.length > 1 ? window.history.back() : window.location.assign('/staff/reports/'))} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></button>
        <div className="flex-1">
          <h1 className="text-lg font-semibold text-empire-navy">Items and prices</h1>
          <p className="text-[11px] text-gray-500">
            {shown.length} of {items?.length ?? 0} items · quote price = cost + {Math.round(markup * 100)}% markup (Settings)
          </p>
        </div>
        {canEdit && (
          <Link href="/staff/sheet/?s=Items&new=1" className="flex items-center gap-1 text-xs font-medium text-empire-gold-dark">
            <Plus size={14} /> New item
          </Link>
        )}
      </div>

      <div className="relative">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search code, name, make, capacity, supplier…"
          className={`${field} w-full pl-9`} />
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <select value={cat} onChange={(e) => setCat(e.target.value)} className={field}>
          <option value="">All categories</option>
          {cats.map((c) => <option key={c} value={c}>{c}</option>)}
        </select>
        <label className="flex items-center gap-1.5 text-xs text-gray-600">
          <input type="checkbox" checked={showInactive} onChange={(e) => setShowInactive(e.target.checked)} /> Show inactive
        </label>
      </div>

      {canEdit && (
        <div className="flex items-center gap-2 bg-white border border-gray-200 rounded-md px-3 py-2">
          <Percent size={14} className="text-empire-gold-dark shrink-0" />
          <span className="text-xs text-gray-600 flex-1">Change the cost of all {shown.length} items shown by</span>
          <input inputMode="decimal" value={pct} onChange={(e) => setPct(e.target.value.replace(/[^0-9.\-]/g, ''))} placeholder="e.g. 10"
            className={`${field} w-20 py-1.5`} />
          <span className="text-xs text-gray-500">%</span>
          <button type="button" onClick={applyPct} disabled={bulk} className="btn-gold px-3 py-1.5 text-xs">{bulk ? 'Changing…' : 'Apply'}</button>
        </div>
      )}

      {isLoading ? (
        <p className="text-sm text-gray-500">Loading…</p>
      ) : shown.length === 0 ? (
        <p className="text-sm text-gray-500">No items match.</p>
      ) : (
        <ul className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
          {shown.map((it) => {
            const cost = Number(it.standard_unit_cost || 0)
            const editing = edits[it._key] !== undefined
            const typed = editing ? Number(edits[it._key] || 0) : cost
            const make = [it.make, it.model_spec].filter(Boolean).join(' ')
            return (
              <li key={it._key} className="px-3 py-2.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <Link href={`/staff/sheet/?s=Items&k=${encodeURIComponent(it._key)}`} className="text-sm font-medium text-empire-navy">
                      {it.item_code}
                    </Link>
                    {String(it.active ?? '').toLowerCase() === 'no' && <span className="ml-1.5 text-[10px] text-red-600">inactive</span>}
                    <p className="text-xs text-gray-700">{it.description}</p>
                    <p className="text-[11px] text-gray-400">
                      {[it.category, make, it.capacity_w_kva_kwh, it.unit && `per ${it.unit}`, it.preferred_supplier && `from ${it.preferred_supplier}`].filter(Boolean).join(' · ')}
                    </p>
                  </div>
                  <div className="text-right shrink-0">
                    <p className="text-[10px] text-gray-400">Quote price</p>
                    <p className="text-sm font-semibold text-empire-navy">{typed > 0 ? fmtMoney(sell(typed)) : '—'}</p>
                    {canEdit && (
                      <Link href={`/staff/sheet/?s=Items&k=${encodeURIComponent(it._key)}`}
                        className="mt-1 inline-flex items-center gap-1 rounded border border-gray-200 px-2 py-0.5 text-[11px] text-empire-navy hover:border-empire-gold">
                        <Pencil size={12} /> Edit item
                      </Link>
                    )}
                  </div>
                </div>
                <div className="mt-1.5 flex items-center gap-2">
                  <span className="text-[11px] text-gray-500 w-16">Cost</span>
                  {canEdit ? (
                    <>
                      <div className="relative flex-1 max-w-[12rem]">
                        <span className="absolute left-2.5 top-1/2 -translate-y-1/2 text-gray-400 text-xs">₦</span>
                        <input inputMode="decimal" value={editing ? edits[it._key] : String(cost || '')}
                          onChange={(e) => setEdits((x) => ({ ...x, [it._key]: e.target.value.replace(/[^0-9.]/g, '') }))}
                          onKeyDown={(e) => { if (e.key === 'Enter') saveCost(it) }}
                          className={`${field} w-full py-1.5 pl-6 ${editing ? 'border-empire-gold' : ''}`} />
                      </div>
                      {editing && (
                        <>
                          <button type="button" onClick={() => saveCost(it)} disabled={saving === it._key}
                            className="flex items-center gap-1 btn-gold px-2.5 py-1.5 text-xs"><Check size={14} /> {saving === it._key ? 'Saving…' : 'Save'}</button>
                          <button type="button" onClick={() => setEdits((x) => { const c = { ...x }; delete c[it._key]; return c })}
                            className="text-xs text-gray-500">Cancel</button>
                        </>
                      )}
                    </>
                  ) : (
                    <span className="text-sm text-gray-800">{cost ? fmtMoney(cost) : '—'}</span>
                  )}
                </div>
              </li>
            )
          })}
        </ul>
      )}
      {!canEdit && <p className="text-[11px] text-gray-500">View only. Prices are changed by whoever keeps the Items tab.</p>}
    </div>
  )
}
