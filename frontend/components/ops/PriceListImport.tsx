'use client'
import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { FileUp, Loader2, Save, X } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { errorMessage, fmtMoney, getRows } from '@/lib/ops'

type Read = { description: string; prices: number[]; price: number; itemCode?: string; match: string; itemDescription?: string; itemsCost?: number }
type Row = Read & { use: boolean }

const today = () => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10) }

/**
 * Upload a supplier's PDF price list: each priced line is read and matched to our item (a match made for this supplier
 * before is remembered), you check it, then save. These prices are used on that supplier's purchase orders only, including
 * the parts work orders are waiting for. Items costs, and so your package prices, quotes and the 20% floor, never change.
 */
export default function PriceListImport() {
  const qc = useQueryClient()
  const { data: suppliers = [] } = useQuery({ queryKey: ['ops-rows', 'Suppliers'], queryFn: () => getRows('Suppliers') })
  const { data: items = [] } = useQuery({ queryKey: ['ops-rows', 'Items'], queryFn: () => getRows('Items') })
  const [supplier, setSupplier] = useState('')
  const [date, setDate] = useState(today())
  const [inclVat, setInclVat] = useState(false)
  const [busy, setBusy] = useState('')
  const [rows, setRows] = useState<Row[] | null>(null)
  const [file, setFile] = useState('')
  const ref = useRef<HTMLInputElement>(null)

  const itemOf = (code?: string) => items.find((i) => String(i.item_code).toUpperCase() === String(code || '').toUpperCase())
  const vatRate = 0.075
  const ex = (p: number) => (inclVat ? Math.round((p / (1 + vatRate)) * 100) / 100 : p)

  async function read(f: File | undefined) {
    if (!f) return
    if (!supplier) { toast.error('Choose the supplier first'); return }
    setBusy('read')
    try {
      const fd = new FormData()
      fd.append('file', f)
      fd.append('supplier', supplier)
      const r = await api.post<{ sourceFile: string; lines: Read[] }>('/supplier-prices/read', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
      setFile(r.data.sourceFile)
      setRows(r.data.lines.map((l) => ({ ...l, use: !!l.itemCode })))
      if (!r.data.lines.length) toast.error('No priced lines could be read from this PDF')
    } catch (e) { toast.error(errorMessage(e, 'Could not read the price list')) } finally {
      setBusy('')
      if (ref.current) ref.current.value = ''
    }
  }

  async function save() {
    const lines = (rows || []).filter((r) => r.use && r.itemCode && r.price > 0)
    if (!lines.length) return toast.error('Tick the lines to keep, each with its item')
    setBusy('save')
    try {
      const r = await api.post<{ saved: number }>('/supplier-prices/save', { supplier, date, inclVat, sourceFile: file, lines })
      toast.success(`Saved ${r.data.saved} prices for ${supplier}. Used on their purchase orders only; Items costs did not change.`, { duration: 8000 })
      setRows(null)
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
    } catch (e) { toast.error(errorMessage(e, 'Could not save')) } finally { setBusy('') }
  }

  const set = (i: number, p: Partial<Row>) => setRows((rs) => rs && rs.map((r, j) => (j === i ? { ...r, ...p } : r)))
  const field = 'border border-gray-200 rounded-md px-2 py-1.5 text-sm bg-white'

  return (
    <div className="mb-3 bg-white border border-gray-100 rounded-lg p-3 space-y-3">
      <div>
        <p className="text-sm font-semibold text-empire-navy">Upload a supplier price list (PDF)</p>
        <p className="text-[11px] text-gray-500">Used for that supplier&apos;s purchase orders only. Your Items costs, package prices, quotes and the 20% floor stay as they are.</p>
      </div>
      <div className="grid grid-cols-1 sm:grid-cols-4 gap-2 items-end">
        <label className="text-xs text-gray-600 sm:col-span-2">Supplier
          <select value={supplier} onChange={(e) => setSupplier(e.target.value)} className={`${field} w-full`}>
            <option value="">Choose…</option>
            {suppliers.filter((s) => !/inactive/i.test(String(s.status || ''))).map((s) => <option key={s._key} value={String(s.supplier_name)}>{String(s.supplier_name)}</option>)}
          </select>
        </label>
        <label className="text-xs text-gray-600">Price list date
          <input type="date" value={date} onChange={(e) => setDate(e.target.value)} className={`${field} w-full`} />
        </label>
        <label className="text-xs text-gray-600 flex items-center gap-1.5 pb-2">
          <input type="checkbox" checked={inclVat} onChange={(e) => setInclVat(e.target.checked)} /> Prices include VAT
        </label>
      </div>
      <input ref={ref} type="file" accept="application/pdf" className="hidden" onChange={(e) => read(e.target.files?.[0])} />
      {!rows && (
        <button type="button" disabled={!!busy} onClick={() => (supplier ? ref.current?.click() : toast.error('Choose the supplier first'))} className="btn-gold text-sm">
          {busy === 'read' ? <Loader2 size={14} className="animate-spin" /> : <FileUp size={14} />} Choose the PDF
        </button>
      )}
      {rows && (
        <div className="space-y-2">
          <div className="flex items-center justify-between gap-2">
            <p className="text-xs text-gray-600">{file}: {rows.length} priced lines. Tick the ones to keep and check each item. Unticked lines are not saved.</p>
            <button onClick={() => setRows(null)} aria-label="Cancel" className="p-1 text-gray-400"><X size={16} /></button>
          </div>
          <ul className="divide-y divide-gray-100 border rounded-md">
            {rows.map((r, i) => {
              const it = itemOf(r.itemCode)
              const cost = Number(it?.standard_unit_cost || 0)
              const change = cost > 0 ? ex(r.price) / cost - 1 : null
              return (
                <li key={i} className={`p-2 space-y-1.5 ${r.use ? '' : 'opacity-60'}`}>
                  <label className="flex items-start gap-2 text-sm">
                    <input type="checkbox" className="mt-1" checked={r.use} onChange={(e) => set(i, { use: e.target.checked })} />
                    <span className="min-w-0 flex-1">{r.description}
                      {r.match && <span className={`ml-1 text-[10px] rounded px-1 ${r.match === 'check this match' ? 'bg-amber-100 text-amber-800' : 'bg-green-100 text-green-800'}`}>{r.match}</span>}
                      {!r.itemCode && <span className="ml-1 text-[10px] rounded px-1 bg-gray-100 text-gray-600">no item found: pick one or leave unticked</span>}
                    </span>
                  </label>
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 pl-6">
                    <select value={r.itemCode || ''} onChange={(e) => set(i, { itemCode: e.target.value || undefined, use: !!e.target.value })} className={field}>
                      <option value="">Our item…</option>
                      {items.filter((x) => !/^no$/i.test(String(x.active || ''))).map((x) => <option key={x._key} value={String(x.item_code)}>{String(x.item_code)} · {String(x.description || '')}</option>)}
                    </select>
                    <select value={String(r.price)} onChange={(e) => set(i, { price: Number(e.target.value) })} className={field} disabled={r.prices.length < 2}>
                      {r.prices.map((p) => <option key={p} value={p}>{fmtMoney(p)}</option>)}
                    </select>
                    <span className="text-[11px] text-gray-600 self-center">
                      {inclVat ? `${fmtMoney(ex(r.price))} excl. VAT · ` : ''}
                      {cost > 0 ? <>Items cost {fmtMoney(cost)}{change !== null && <b className={change < -0.15 || change > 0.15 ? 'text-amber-700' : 'text-gray-700'}> ({change > 0 ? '+' : ''}{Math.round(change * 100)}%)</b>}</> : it ? 'No Items cost' : ''}
                    </span>
                  </div>
                </li>
              )
            })}
          </ul>
          <button type="button" disabled={!!busy} onClick={save} className="btn-gold text-sm">
            {busy === 'save' ? <Loader2 size={14} className="animate-spin" /> : <Save size={14} />} Save {rows.filter((r) => r.use && r.itemCode).length} prices for {supplier}
          </button>
        </div>
      )}
    </div>
  )
}
