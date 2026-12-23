'use client'
import { useEffect, useState } from 'react'
import api from '@/lib/api'
import { errorMessage } from '@/lib/ops'

export type Meter = { ngnPerUsd: number; todayUsd: number; monthUsd: number; monthCalls: number; balanceUsd?: number; balanceSetUsd?: number; balanceSetAt?: string; spentSinceUsd?: number; billingUrl: string; reloadAtUsd?: number; reloadToUsd?: number; reloadsSince?: number; reloadedUsd?: number }

export const naira = (usd: number, rate: number) => '₦' + Math.round(usd * rate).toLocaleString('en-NG')
export const dollars = (usd: number) => '$' + (usd < 1 ? usd.toFixed(3) : usd.toFixed(2))

/** The meter with its own loading, for Site Settings. */
export function ClaudeMeterCard() {
  const [meter, setMeter] = useState<Meter | null>(null)
  useEffect(() => { api.get<Meter>('/assistant/meter').then((r) => setMeter(r.data)).catch(() => {}) }, [])
  if (!meter) return null
  return (
    <div className="space-y-1">
      <div className="text-xs font-semibold text-empire-navy">Claude usage and billing (Ask Empire, video commands, music ideas)</div>
      <MeterBar meter={meter} onChange={setMeter} />
    </div>
  )
}

/** Claude spend: today, this month, and the estimated balance (entered from the billing page, minus what was spent since). */
export function MeterBar({ meter, onChange, dark = false }: { meter: Meter; onChange: (m: Meter) => void; dark?: boolean }) {
  const [open, setOpen] = useState(false)
  const [bal, setBal] = useState('')
  const [rate, setRate] = useState(String(meter.ngnPerUsd))
  const [at, setAt] = useState(meter.reloadAtUsd ? String(meter.reloadAtUsd) : '')
  const [to, setTo] = useState(meter.reloadToUsd ? String(meter.reloadToUsd) : '')
  const [err, setErr] = useState('')
  const r = meter.ngnPerUsd
  const auto = !!(meter.reloadAtUsd && meter.reloadToUsd)
  const low = meter.balanceUsd != null && meter.balanceUsd < (auto ? (meter.reloadAtUsd || 0) + 2 : 5)
  async function save() {
    setErr('')
    try {
      const res = await api.put<Meter>('/assistant/meter', { balanceUsd: bal.trim() || null, ngnPerUsd: rate.trim() || null, reloadAtUsd: at.trim() || '0', reloadToUsd: to.trim() || '0' })
      onChange(res.data); setOpen(false); setBal('')
    } catch (e) { setErr(errorMessage(e, 'Could not save')) }
  }
  return (
    <div className={`rounded-lg p-2.5 text-xs space-y-2 ${dark ? 'bg-white/10 text-white' : 'bg-gray-50 border border-gray-100 text-gray-700'}`}>
      <div className="flex flex-wrap gap-x-4 gap-y-1 items-center">
        <span>Claude today: <b>{naira(meter.todayUsd, r)}</b> ({dollars(meter.todayUsd)})</span>
        <span>This month: <b>{naira(meter.monthUsd, r)}</b> ({dollars(meter.monthUsd)}, {meter.monthCalls} calls)</span>
        {meter.balanceUsd != null
          ? <span className={low ? (dark ? 'text-red-300 font-semibold' : 'text-red-600 font-semibold') : ''}>Balance about: <b>{dollars(meter.balanceUsd)}</b> ({naira(meter.balanceUsd, r)}){low ? (auto ? ': next auto top-up soon' : ': top up soon') : ''}</span>
          : <span className={dark ? 'text-empire-gold' : 'text-amber-700'}>Balance: not entered yet</span>}
        {auto && <span>Auto top-up: at {dollars(meter.reloadAtUsd!)} back to {dollars(meter.reloadToUsd!)}{meter.reloadsSince ? ` (about ${meter.reloadsSince} top-up${meter.reloadsSince === 1 ? '' : 's'}, ${dollars(meter.reloadedUsd || 0)} charged to the card since)` : ''}</span>}
        <button onClick={() => setOpen(!open)} className="underline ml-auto">{open ? 'Close' : 'Update balance'}</button>
      </div>
      {open && (
        <div className="space-y-2">
          <p className={dark ? 'text-white/70' : 'text-gray-600'}>
            The app cannot read the Claude account&apos;s balance. Open the{' '}
            <a href={meter.billingUrl} target="_blank" rel="noreferrer" className={`underline ${dark ? 'text-empire-gold' : 'text-empire-navy font-medium'}`}>Anthropic billing page</a>, type the credit balance
            shown there, and the app takes off every Claude call from now on (Ask Empire, commands, music), so the balance here is an estimate.
            {meter.balanceSetAt && <> Last entered: {dollars(meter.balanceSetUsd || 0)} on {meter.balanceSetAt.replace('T', ' ').slice(0, 16)}; spent since: {dollars(meter.spentSinceUsd || 0)}.</>}
          </p>
          <div className="flex flex-wrap gap-2 items-end">
            <label>Balance (US$)<input value={bal} onChange={(e) => setBal(e.target.value)} inputMode="decimal" placeholder="e.g. 25.40" className="block mt-0.5 w-28 rounded border border-gray-200 px-2 py-1 text-gray-800" /></label>
            <label>Naira per US$<input value={rate} onChange={(e) => setRate(e.target.value)} inputMode="decimal" className="block mt-0.5 w-24 rounded border border-gray-200 px-2 py-1 text-gray-800" /></label>
            <label>Auto top-up when it reaches (US$)<input value={at} onChange={(e) => setAt(e.target.value)} inputMode="decimal" placeholder="none" className="block mt-0.5 w-24 rounded border border-gray-200 px-2 py-1 text-gray-800" /></label>
            <label>back up to (US$)<input value={to} onChange={(e) => setTo(e.target.value)} inputMode="decimal" placeholder="none" className="block mt-0.5 w-24 rounded border border-gray-200 px-2 py-1 text-gray-800" /></label>
            <button onClick={save} className="rounded bg-empire-gold text-empire-navy font-semibold px-3 py-1.5">Save</button>
            {err && <span className={dark ? 'text-red-300' : 'text-red-600'}>{err}</span>}
          </div>
        </div>
      )}
    </div>
  )
}
