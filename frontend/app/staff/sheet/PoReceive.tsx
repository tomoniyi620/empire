'use client'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Barcode, PackageCheck, Truck } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, getPoReceive, receivePo, type PoReceiveLine } from '@/lib/ops'

const n = (v: number) => (Number.isInteger(v) ? String(v) : v.toFixed(2))

/**
 * Receive a purchase order's goods into stock. Serialised items (panels, inverters, batteries): one Inventory unit each,
 * with its serial number. Other items: a Stock Movement "Receipt". The PO becomes Confirmed, or Backlogged while some
 * of it is still to come.
 */
export default function PoReceive({ poNo, dirty }: Readonly<{ poNo: string; dirty: boolean }>) {
  const qc = useQueryClient()
  const { data, isLoading, refetch } = useQuery({ queryKey: ['po-receive', poNo], queryFn: () => getPoReceive(poNo), staleTime: 0 })
  const [qty, setQty] = useState<Record<string, string>>({})
  const [serials, setSerials] = useState<Record<string, string[]>>({})
  const [date, setDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [location, setLocation] = useState('')
  const [busy, setBusy] = useState(false)

  // start with everything still to come
  useEffect(() => {
    if (!data) return
    const q: Record<string, string> = {}
    for (const l of data.lines) if (l.outstanding > 0) q[l.line_key] = n(l.outstanding)
    setQty(q)
    setSerials({})
  }, [data])

  if (isLoading) return <p className="text-xs text-gray-500">Loading the order…</p>
  if (!data || data.lines.length === 0 || data.order_state === 'Cancelled') return null
  const open = data.lines.filter((l) => l.outstanding > 0)

  const count = (l: PoReceiveLine) => Math.max(0, Math.floor(Number(qty[l.line_key] || 0)))
  const setSerial = (key: string, i: number, v: string) =>
    setSerials((s) => { const a = [...(s[key] || [])]; a[i] = v; return { ...s, [key]: a } })

  async function receive() {
    const lines = open.map((l) => ({ line_key: l.line_key, qty: Number(qty[l.line_key] || 0),
      ...(l.serialised ? { serials: (serials[l.line_key] || []).slice(0, count(l)).map((s) => (s || '').trim()) } : {}) }))
      .filter((l) => l.qty > 0)
    if (!lines.length) { toast.error('Type the quantities that came in'); return }
    const blanks = open.filter((l) => l.serialised).reduce((t, l) => t + Math.max(0, count(l) - (serials[l.line_key] || []).slice(0, count(l)).filter((s) => s?.trim()).length), 0)
    if (blanks && !window.confirm(`${blanks} unit${blanks === 1 ? ' has' : 's have'} no serial number yet. Receive anyway and fill ${blanks === 1 ? 'it' : 'them'} in later on the Inventory tab?`)) return
    setBusy(true)
    try {
      const r = await receivePo(poNo, { date, location, lines })
      toast.success(`Received on ${poNo}: ${r.units} serialised unit${r.units === 1 ? '' : 's'}, ${r.movements} stock receipt${r.movements === 1 ? '' : 's'}. ${r.order_state === 'Confirmed' ? 'All received: PO confirmed.' : `PO backlogged: ${n(r.still_to_come)} still to come.`}`)
      refetch()
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not receive the goods'))
    } finally {
      setBusy(false)
    }
  }

  const field = 'border border-gray-200 rounded-md px-2 py-1.5 text-sm bg-white focus:outline-none focus:border-empire-gold'

  return (
    <div className="rounded-md border border-gray-200 bg-white">
      <div className="flex items-center justify-between border-b border-gray-100 px-3 py-2">
        <span className="flex items-center gap-2 text-sm font-medium text-empire-navy"><Truck size={16} /> Receive into stock</span>
        {open.length ? <span className="text-[11px] text-amber-700">{open.length} line{open.length === 1 ? '' : 's'} still to come</span>
          : <span className="text-[11px] text-green-700">All received</span>}
      </div>
      {dirty && <p className="px-3 pt-2 text-[11px] text-amber-700">Save your line changes first: goods are received against the saved lines.</p>}
      <ul className="divide-y divide-gray-100">
        {data.lines.map((l) => (
          <li key={l.line_key} className="px-3 py-2.5 space-y-1.5">
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                <p className="text-xs font-medium text-gray-800">
                  {l.serialised && <Barcode size={12} className="inline mr-1 text-gray-400" />}{l.item_code} · {l.description}
                  {l.brand_model_ordered ? <span className="text-gray-500"> · {l.brand_model_ordered}</span> : null}
                </p>
                <p className="text-[11px] text-gray-500">Ordered {n(l.ordered)} · Received {n(l.received)}</p>
              </div>
              {l.outstanding > 0
                ? <span className="shrink-0 text-[11px] font-medium text-amber-700">{n(l.outstanding)} to come</span>
                : <PackageCheck size={16} className="shrink-0 text-green-600" />}
            </div>
            {data.canReceive && l.outstanding > 0 && (
              <div className="space-y-1">
                <label className="flex items-center gap-2 text-[11px] text-gray-700">
                  Received now
                  <input inputMode="decimal" value={qty[l.line_key] ?? ''} className={`${field} w-20`}
                    onChange={(e) => setQty((q) => ({ ...q, [l.line_key]: e.target.value.replace(l.serialised ? /[^0-9]/g : /[^0-9.]/g, '') }))} />
                  {l.serialised ? 'units' : ''}
                </label>
                {l.serialised && count(l) > 0 && (
                  <div className="grid grid-cols-2 gap-1">
                    {Array.from({ length: Math.min(count(l), 200) }, (_, i) => (
                      <input key={i} value={(serials[l.line_key] || [])[i] || ''} placeholder={`Serial no. ${i + 1}`}
                        onChange={(e) => setSerial(l.line_key, i, e.target.value)} className={`${field} text-xs`} />
                    ))}
                  </div>
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
      {data.canReceive && open.length > 0 && (
        <div className="border-t border-gray-100 px-3 py-2.5 space-y-2">
          <div className="grid grid-cols-2 gap-2">
            <label className="text-[11px] text-gray-700">Date received
              <input type="date" value={date} onChange={(e) => setDate(e.target.value)} className={`${field} w-full`} />
            </label>
            <label className="text-[11px] text-gray-700">Store / location (optional)
              <input value={location} onChange={(e) => setLocation(e.target.value)} className={`${field} w-full`} placeholder="e.g. Kado warehouse" />
            </label>
          </div>
          <button type="button" onClick={receive} disabled={busy || dirty} className="btn-gold w-full py-2 text-sm">
            <PackageCheck size={16} /> {busy ? 'Receiving…' : 'Confirm received into stock'}
          </button>
          <p className="text-[11px] text-gray-500">Serialised items become stock units with their serial numbers; other items get a stock receipt. The PO is then Confirmed, or Backlogged if anything is still to come.</p>
        </div>
      )}
    </div>
  )
}
