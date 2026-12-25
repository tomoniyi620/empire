'use client'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Barcode, Boxes, PackageCheck, Undo2 } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, getWoStock, issueToWo, unissueFromWo, woToOrder, type WoStockLine } from '@/lib/ops'

const n = (v: number) => (Number.isInteger(v) ? String(v) : v.toFixed(2))

/**
 * Issue stock to a work order. Serialised items (panels, inverters, batteries with serial numbers): tick the units.
 * Other items (cable, breakers ...): type the quantity; a Stock Movement "Issue to WO" is recorded.
 */
/** One line per item and size (a 63A and a 125A breaker are different lines). */
const lineKey = (l: WoStockLine) => `${l.item_code}|${l.size || ''}`

export default function WoStock({ woNo, dirty }: Readonly<{ woNo: string; dirty: boolean }>) {
  const qc = useQueryClient()
  const { data, isLoading, refetch } = useQuery({ queryKey: ['wo-stock', woNo], queryFn: () => getWoStock(woNo), staleTime: 0 })
  const [units, setUnits] = useState<string[]>([])
  const [qty, setQty] = useState<Record<string, string>>({})
  const [date, setDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [busy, setBusy] = useState(false)

  // start with what is still to issue: the first free serial numbers ticked, the quantity typed
  useEffect(() => {
    if (!data) return
    const u: string[] = []
    const q: Record<string, string> = {}
    for (const l of data.lines) {
      if (l.serialised) u.push(...l.available_units.slice(0, Math.max(0, Math.ceil(l.to_issue))).map((x) => x.key))
      else if (l.to_issue > 0 && l.in_stock > 0) q[lineKey(l)] = n(Math.min(l.to_issue, l.in_stock))
    }
    setUnits(u)
    setQty(q)
  }, [data])

  if (isLoading) return <p className="text-xs text-gray-500">Loading stock…</p>
  if (!data || data.lines.length === 0) return null

  const refresh = () => {
    refetch()
    qc.invalidateQueries({ queryKey: ['ops-rows'] })
  }

  async function issue() {
    const lines = Object.entries(qty).map(([k, v]) => { const [item_code, size] = k.split('|'); return { item_code, size: size || undefined, qty: Number(v) } }).filter((l) => l.qty > 0)
    if (!units.length && !lines.length) { toast.error('Tick serial numbers or type quantities to issue'); return }
    setBusy(true)
    try {
      const r = await issueToWo(woNo, { date, units, lines })
      toast.success(`Issued to ${woNo}: ${r.units} serialised unit${r.units === 1 ? '' : 's'}, ${r.movements} stock movement${r.movements === 1 ? '' : 's'}`)
      refresh()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not issue the stock'))
    } finally {
      setBusy(false)
    }
  }

  async function toOrder() {
    setBusy(true)
    try {
      const r = await woToOrder(woNo)
      const list = Object.entries(r || {})
      toast.success(list.length ? `${list.length} item${list.length > 1 ? 's' : ''} added to PO lines (no PO yet): ${list.slice(0, 4).map(([c, q]) => `${c} × ${n(q)}`).join(', ')}${list.length > 4 ? ' …' : ''}` : 'Everything is in stock: nothing to order')
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not add them to PO lines'))
    } finally {
      setBusy(false)
    }
  }

  async function giveBack(unit: string, serial: string) {
    if (!window.confirm(`Put ${serial} back into stock (off ${woNo})?`)) return
    try {
      await unissueFromWo(woNo, unit)
      toast.success(`${serial} is back in stock`)
      refresh()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not return it'))
    }
  }

  const field = 'border border-gray-200 rounded-md px-2 py-1.5 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const anyToIssue = data.lines.some((l) => l.to_issue > 0)
  const anyShort = data.lines.some((l) => l.to_issue > l.in_stock)

  return (
    <div className="rounded-md border border-gray-200 bg-white">
      <div className="flex items-center justify-between border-b border-gray-100 px-3 py-2">
        <span className="flex items-center gap-2 text-sm font-medium text-empire-navy"><Boxes size={16} /> Stock for this work order</span>
        {anyToIssue ? <span className="text-[11px] text-amber-700">Still to issue</span> : <span className="text-[11px] text-green-700">All issued</span>}
      </div>
      {dirty && <p className="px-3 pt-2 text-[11px] text-amber-700">Save your line changes first: stock is issued against the saved lines.</p>}
      <ul className="divide-y divide-gray-100">
        {data.lines.map((l: WoStockLine) => {
          const short = !l.serialised && Number(qty[lineKey(l)] || 0) > l.in_stock
          return (
            <li key={lineKey(l)} className="px-3 py-2.5 space-y-1.5">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-xs font-medium text-gray-800">
                    {l.serialised && <Barcode size={12} className="inline mr-1 text-gray-400" />}{l.item_code} · {l.description}
                  </p>
                  <p className="text-[11px] text-gray-500">
                    Required {n(l.required)} · Issued {n(l.issued)} · In stock {n(l.in_stock)}{l.serialised ? ' units' : ''}
                  </p>
                </div>
                {l.to_issue > 0
                  ? <span className="shrink-0 text-[11px] font-medium text-amber-700">{n(l.to_issue)} to issue</span>
                  : <PackageCheck size={16} className="shrink-0 text-green-600" />}
              </div>

              {l.serialised ? (
                <>
                  {l.units_on_wo.length > 0 && (
                    <ul className="space-y-0.5">
                      {l.units_on_wo.map((u) => (
                        <li key={u.key} className="flex items-center justify-between gap-2 text-[11px] text-gray-700">
                          <span>On this WO: <strong>{u.serial_number || u.stock_id}</strong>{u.make ? ` · ${u.make}` : ''} · {u.status}</span>
                          {data.canIssue && u.status !== 'Installed' && (
                            <button type="button" onClick={() => giveBack(u.key, u.serial_number || u.stock_id)} className="flex items-center gap-0.5 text-gray-500">
                              <Undo2 size={12} /> Back to stock
                            </button>
                          )}
                        </li>
                      ))}
                    </ul>
                  )}
                  {data.canIssue && l.to_issue > 0 && (
                    l.available_units.length === 0 ? (
                      <p className="text-[11px] text-red-700">No {l.item_code} units in stock. Receive them into Inventory (with serial numbers) first.</p>
                    ) : (
                      <div className="grid gap-0.5">
                        {l.available_units.map((u) => (
                          <label key={u.key} className="flex items-center gap-2 text-[11px] text-gray-700">
                            <input type="checkbox" checked={units.includes(u.key)}
                              onChange={() => setUnits((x) => (x.includes(u.key) ? x.filter((k) => k !== u.key) : [...x, u.key]))} />
                            <span>Serial <strong>{u.serial_number || '(none)'}</strong>{u.make ? ` · ${u.make}` : ''}{u.location ? ` · ${u.location}` : ''}</span>
                          </label>
                        ))}
                      </div>
                    )
                  )}
                </>
              ) : (
                <>
                  {l.movements.length > 0 && (
                    <p className="text-[11px] text-gray-500">
                      {l.movements.map((m) => `${m.movement_id} ${m.type} ${m.qty_out ? `−${n(m.qty_out)}` : `+${n(m.qty_in)}`}`).join(' · ')}
                    </p>
                  )}
                  {data.canIssue && (
                    <div className="flex items-center gap-2">
                      <span className="text-[11px] text-gray-500">{l.to_issue > 0 ? 'Issue' : 'Issue more / return (−)'}</span>
                      <input inputMode="decimal" value={qty[lineKey(l)] ?? ''} placeholder="0"
                        onChange={(e) => setQty((x) => ({ ...x, [lineKey(l)]: e.target.value.replace(/[^0-9.\-]/g, '') }))}
                        className={`${field} w-20`} />
                      {short && <span className="text-[11px] text-red-700">More than in stock</span>}
                    </div>
                  )}
                </>
              )}
            </li>
          )
        })}
      </ul>
      {data.canIssue && (
        <div className="flex flex-wrap items-center gap-2 border-t border-gray-100 px-3 py-2.5">
          <label className="text-[11px] text-gray-500">Date
            <input type="date" value={date} onChange={(e) => setDate(e.target.value)} className={`${field} ml-1.5`} />
          </label>
          <button type="button" onClick={issue} disabled={busy || dirty} className="btn-gold flex-1 py-2 text-sm">
            {busy ? 'Issuing…' : 'Issue ticked units and quantities'}
          </button>
        </div>
      )}
      {anyShort && (
        <div className="border-t border-gray-100 px-3 py-2.5">
          <button type="button" onClick={toOrder} disabled={busy || dirty} className="w-full rounded-md border border-empire-navy/30 py-2 text-sm text-empire-navy">
            Add what is not in stock to PO lines
          </button>
        </div>
      )}
    </div>
  )
}
