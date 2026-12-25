'use client'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { approvePriceChange, endPriceChange, errorMessage, fmtDate, getRows, previewPriceChange, type PricePreview } from '@/lib/ops'
import ReportView from '@/components/ops/ReportView'

/*
 * Pricing: the owner types a rise or a cut (or a promotion with an end date), sees each package's price, markup and
 * profit before and after, and approves it. From its date every price the app shows moves; quotes and sales already
 * made keep theirs. The pricing advice and markup table come from Business insights.
 */

const REASONS = ['Dollar rate', 'Inflation', 'Supplier costs', 'Competitors', 'Promotion', 'Other']
const naira = (n: number) => `₦${Math.round(n).toLocaleString('en-NG')}`
const pc = (v: number) => `${(Math.round(v * 1000) / 10).toFixed(1)}%`
const lagosToday = () => new Date(Date.now() + 3600_000).toISOString().slice(0, 10)

export default function PricingPanel() {
  const qc = useQueryClient()
  const today = lagosToday()
  const [pct, setPct] = useState('')
  const [promo, setPromo] = useState(false)
  const [reason, setReason] = useState('Dollar rate')
  const [why, setWhy] = useState('')
  const [from, setFrom] = useState(today)
  const [ends, setEnds] = useState('')
  const [preview, setPreview] = useState<PricePreview | null>(null)
  const [busy, setBusy] = useState(false)
  const { data: history, refetch } = useQuery({ queryKey: ['price-changes'], queryFn: () => getRows('Price_Changes') })

  const value = Number(pct) / 100
  const signed = promo ? -Math.abs(value) : value
  const ok = Number.isFinite(value) && value !== 0 && Math.abs(signed) <= (signed < 0 ? 0.3 : 0.5)

  useEffect(() => {
    if (!ok) { setPreview(null); return }
    const t = setTimeout(() => previewPriceChange(signed, from).then(setPreview).catch(() => setPreview(null)), 400)
    return () => clearTimeout(t)
  }, [signed, from, ok])

  async function approve() {
    if (!ok || !preview) return
    if (promo && !ends) { toast.error('A promotion needs an end date'); return }
    const what = `${signed > 0 ? '+' : ''}${pc(signed)}`
    if (!confirm(`Approve a price ${promo ? 'promotion' : signed > 0 ? 'increase' : 'reduction'} of ${what} from ${fmtDate(from)}${promo ? ` to ${fmtDate(ends)}` : ''}?\n\n`
      + 'Every package price, the website, new quotes and custom quotes change from that date. Quotes and sales already made keep their prices.')) return
    setBusy(true)
    try {
      const r = await approvePriceChange({ pct: signed, reason: why.trim() ? `${reason}: ${why.trim()}` : reason, from, ends: promo ? ends : undefined })
      toast.success('Approved. New prices: ' + r.pricesAfter, { duration: 8000 })
      if (r.warning) toast(r.warning, { duration: 10000 })
      setPct(''); setWhy(''); setEnds(''); setPromo(false); setFrom(today)
      refetch()
      qc.invalidateQueries({ queryKey: ['ops-report'] })
      qc.invalidateQueries({ queryKey: ['ops-meta'] })
    } catch (e) { toast.error(errorMessage(e, 'Could not approve')) } finally { setBusy(false) }
  }

  async function end(key: string, future: boolean) {
    if (!confirm(future ? `Cancel ${key}? It has not started, so nothing changes.` : `End ${key} after today? Prices go back from tomorrow; anything quoted or sold keeps its price.`)) return
    try { await endPriceChange(key); toast.success(future ? 'Cancelled' : 'Ends after today'); refetch(); qc.invalidateQueries({ queryKey: ['ops-report'] }) }
    catch (e) { toast.error(errorMessage(e)) }
  }

  const rows = [...(history || [])].sort((a, b) => String(b.effective_from).localeCompare(String(a.effective_from)))
  return (
    <div className="space-y-5">
      <ReportView id="business_insights" blocks={['Advice', 'Pricing:', 'What moves our prices']} adviceAreas={['Pricing', 'Promotion', 'Competitiveness']} />
      <section className="bg-white border rounded-lg p-4 space-y-3">
        <h2 className="font-semibold text-empire-navy">Change prices</h2>
        <p className="text-sm text-gray-600">Type the rise (e.g. 5) or the cut (e.g. -3), or tick promotion and give an end date. The table shows each package before and after; nothing changes until you approve.
          A reduction may not leave any package under the minimum markup on its real cost.</p>
        <div className="flex flex-wrap gap-3 items-end text-sm">
          <label>Change (%)<input value={pct} onChange={(e) => setPct(e.target.value)} inputMode="decimal" placeholder="e.g. 5 or -3" className="mt-1 block w-28 rounded border px-2 py-1.5" /></label>
          <label className="flex items-center gap-1.5 pb-2"><input type="checkbox" checked={promo} onChange={(e) => { setPromo(e.target.checked); if (e.target.checked) setReason('Promotion') }} /> Promotion (a cut that ends)</label>
          <label>Why<select value={reason} onChange={(e) => setReason(e.target.value)} className="mt-1 block rounded border px-2 py-1.5">{REASONS.map((r) => <option key={r}>{r}</option>)}</select></label>
          <label className="flex-1 min-w-[12rem]">Details<input value={why} onChange={(e) => setWhy(e.target.value)} maxLength={150} placeholder="e.g. naira at 1,600 to $1" className="mt-1 block w-full rounded border px-2 py-1.5" /></label>
          <label>From<input type="date" min={today} value={from} onChange={(e) => setFrom(e.target.value || today)} className="mt-1 block rounded border px-2 py-1.5" /></label>
          {promo && <label>Ends on<input type="date" min={from} value={ends} onChange={(e) => setEnds(e.target.value)} className="mt-1 block rounded border px-2 py-1.5" /></label>}
        </div>
        {pct && !ok && <p className="text-sm text-red-600">Type a change between -30% and +50% (not 0).</p>}
        {preview && (
          <div className="overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead><tr className="text-left text-gray-500 border-b">
                <th className="py-1 pr-3">Package</th><th className="pr-3">Price now</th><th className="pr-3">Markup now</th><th className="pr-3">Profit now</th>
                <th className="pr-3">New price</th><th className="pr-3">Change</th><th className="pr-3">New markup</th><th className="pr-3">New profit</th></tr></thead>
              <tbody>
                {preview.rows.map((r) => (
                  <tr key={r.package} className={`border-b ${r.new_markup < preview.minMarkup ? 'bg-red-50' : ''}`}>
                    <td className="py-1 pr-3">{r.package}</td><td className="pr-3">{naira(r.price)}</td><td className="pr-3">{pc(r.markup)}</td><td className="pr-3">{naira(r.profit)}</td>
                    <td className="pr-3 font-semibold">{naira(r.new_price)}</td><td className="pr-3">{r.price_change >= 0 ? '+' : ''}{naira(r.price_change)}</td>
                    <td className="pr-3">{pc(r.new_markup)}</td><td className="pr-3">{naira(r.new_profit)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <p className="text-xs text-gray-500 mt-1">Excl. VAT. Real cost: latest supplier price lists (else Items costs) plus installation. Markup is on real cost; minimum {pc(preview.minMarkup)}.</p>
            {preview.belowFloor.length > 0 && <p className="text-sm text-red-600 mt-1">Under the minimum markup: {preview.belowFloor.join('; ')}</p>}
          </div>
        )}
        <button onClick={approve} disabled={!ok || !preview || busy || (signed < 0 && !!preview?.belowFloor.length)}
          className="rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm disabled:opacity-40">{busy ? 'Approving…' : 'Approve price change'}</button>
      </section>

      <section className="bg-white border rounded-lg p-4">
        <h2 className="font-semibold text-empire-navy mb-2">Price changes approved</h2>
        {!rows.length ? <p className="text-sm text-gray-500">None yet: every price is the preset price.</p> : (
          <div className="overflow-x-auto"><table className="min-w-full text-sm">
            <thead><tr className="text-left text-gray-500 border-b"><th className="py-1 pr-3">No.</th><th className="pr-3">Kind</th><th className="pr-3">Change</th><th className="pr-3">From</th><th className="pr-3">Ends</th><th className="pr-3">Why</th><th className="pr-3">Status</th><th className="pr-3">Approved by</th><th></th></tr></thead>
            <tbody>{rows.map((r) => {
              const future = String(r.effective_from) > today
              const over = !!r.ends_on && String(r.ends_on) < today
              const live = r.status === 'Approved' && !over
              return (
                <tr key={r._key} className="border-b align-top">
                  <td className="py-1 pr-3">{r.change_no}</td><td className="pr-3">{r.kind}</td><td className="pr-3">{Number(r.change_pct) > 0 ? '+' : ''}{pc(Number(r.change_pct))}</td>
                  <td className="pr-3">{fmtDate(r.effective_from)}</td><td className="pr-3">{r.ends_on ? fmtDate(r.ends_on) : ''}</td><td className="pr-3">{r.reason}</td>
                  <td className="pr-3">{r.status === 'Cancelled' ? 'Cancelled' : over ? 'Ended' : future ? 'Starts ' + fmtDate(r.effective_from) : 'In force'}</td><td className="pr-3">{r.approved_by}</td>
                  <td>{live && <button onClick={() => end(String(r.change_no), future)} className="text-xs rounded border px-2 py-0.5 text-red-600">{future ? 'Cancel' : 'End after today'}</button>}</td>
                </tr>)
            })}</tbody>
          </table></div>
        )}
      </section>

    </div>
  )
}
