'use client'
import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { UserPlus, X } from 'lucide-react'
import toast from 'react-hot-toast'
import { createRow, errorMessage, getRows, updateRow } from '@/lib/ops'
import SearchSelect from '@/app/staff/sheet/SearchSelect'

/* Staff: save a simulation (solar needs or loan) on a lead, an existing one or a new one.
   `fields` are the Leads columns to write, e.g. { simulation, load_list, sim_quote } or { loan_simulation }. */

const SOURCES = ['Walk-in', 'Phone call', 'Customer referral', 'Social media', 'Website', 'Event', 'Other']

export default function AttachToLead({ what, fields, newLeadExtra, onClose }: {
  what: string
  fields: Record<string, string>
  /** extra columns for a new lead only (e.g. package_interest) */
  newLeadExtra?: Record<string, string>
  onClose: () => void
}) {
  const qc = useQueryClient()
  const [mode, setMode] = useState<'existing' | 'new'>('existing')
  const [leadKey, setLeadKey] = useState('')
  const [name, setName] = useState('')
  const [phone, setPhone] = useState('')
  const [address, setAddress] = useState('')
  const [source, setSource] = useState('Walk-in')
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState('')
  const leadsQ = useQuery({ queryKey: ['ops-rows', 'Leads'], queryFn: () => getRows('Leads') })
  const options = useMemo(() => (leadsQ.data ?? [])
    .filter((r) => !['Won', 'Lost'].includes(String(r.status ?? '')))
    .map((r) => ({ value: String(r.lead_id ?? r._key), sub: [r.lead_name, r.phone, r.status].filter(Boolean).join(' · ') })), [leadsQ.data])

  async function save() {
    setBusy(true)
    try {
      let id = ''
      if (mode === 'existing') {
        const row = leadsQ.data?.find((r) => String(r.lead_id ?? r._key) === leadKey)
        if (!row) { toast.error('Pick a lead'); return }
        const had = Object.keys(fields).some((k) => String(row[k] ?? '').trim())
        if (had && !window.confirm(`${leadKey} already has a ${what}. Replace it with this one?`)) return
        await updateRow('Leads', String(row._key), fields)
        id = leadKey
      } else {
        if (!name.trim() || !phone.trim()) { toast.error('Give the name and phone'); return }
        const today = new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10)
        const res = await createRow('Leads', {
          date_received: today, lead_name: name.trim(), phone: phone.trim(), location_address: address.trim(),
          source, status: 'New', ...(newLeadExtra || {}), ...fields,
        })
        id = res.key
      }
      qc.invalidateQueries({ queryKey: ['ops-rows', 'Leads'] })
      toast.success(`${what[0].toUpperCase()}${what.slice(1)} saved on ${id}`)
      setDone(id)
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save it on the lead'))
    } finally {
      setBusy(false)
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const tab = (m: 'existing' | 'new', label: string) => (
    <button type="button" onClick={() => setMode(m)}
      className={`flex-1 text-xs font-semibold rounded-md py-1.5 ${mode === m ? 'bg-empire-navy text-white' : 'text-gray-600'}`}>{label}</button>
  )

  return (
    <div className="rounded-lg border border-empire-gold/60 bg-empire-gold/10 p-3 space-y-2.5">
      <div className="flex items-center justify-between">
        <span className="flex items-center gap-2 text-sm font-semibold text-empire-navy"><UserPlus size={16} /> Save this {what} on a lead</span>
        <button type="button" onClick={onClose} aria-label="Close" className="p-1 text-gray-500"><X size={16} /></button>
      </div>
      {done ? (
        <div className="text-sm text-empire-navy space-y-1.5">
          <p>Saved on <b>{done}</b>. It shows on the lead and is the basis for its quote.</p>
          <Link href={`/staff/sheet/?s=Leads&k=${encodeURIComponent(done)}`} className="text-xs underline text-empire-gold-dark">Open the lead</Link>
        </div>
      ) : (
        <>
          <div className="flex gap-1 bg-white rounded-md p-1 border border-gray-200">{tab('existing', 'Existing lead')}{tab('new', 'New lead')}</div>
          {mode === 'existing' ? (
            <SearchSelect options={options} value={leadKey} onChange={setLeadKey} loading={leadsQ.isLoading} placeholder="Search by lead no., name or phone" />
          ) : (
            <div className="grid grid-cols-2 gap-2">
              <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Customer name" className={`${field} col-span-2`} />
              <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Phone" inputMode="tel" className={field} />
              <select value={source} onChange={(e) => setSource(e.target.value)} className={field}>
                {SOURCES.map((s) => <option key={s}>{s}</option>)}
              </select>
              <input value={address} onChange={(e) => setAddress(e.target.value)} placeholder="Location / address (optional)" className={`${field} col-span-2`} />
            </div>
          )}
          <button type="button" disabled={busy} onClick={save} className="btn-gold w-full justify-center py-2 text-sm disabled:opacity-50">
            {busy ? 'Saving…' : mode === 'existing' ? 'Save on this lead' : 'Create the lead with it'}
          </button>
        </>
      )}
    </div>
  )
}
