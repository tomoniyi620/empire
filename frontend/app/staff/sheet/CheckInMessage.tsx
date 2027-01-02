'use client'
import { useEffect, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Copy, MessageCircle, MessageSquare } from 'lucide-react'
import toast from 'react-hot-toast'
import { getRows, type OpsMeta } from '@/lib/ops'
import { waNumber } from '@/lib/docPdf'
import { copyText } from '@/lib/share'
import api from '@/lib/api'
import { greeting } from '@/lib/greeting'

type Msg = { key: string; label: string; text: string }

/** The customer's first name, as the standard messages greet them. */
const firstName = (name: string) => name.trim().split(/\s+/)[0] || 'there'

/**
 * For a backup-only customer (inverter and batteries, no solar panels): leave out every sentence about panels and say
 * "backup power system" for "solar system". The same rule as the app's own check-ins (backend CheckInText.forBackup).
 */
export function forBackup(text: string): string {
  const kept = text.trim().split(/(?<=[.!?])\s+/).filter((s) => !/panel/i.test(s))
  return kept.join(' ')
    .replace(/solar systems/g, 'backup power systems').replace(/Solar systems/g, 'Backup power systems')
    .replace(/solar system/g, 'backup power system').replace(/Solar system/g, 'Backup power system')
}

/** The check-in point nearest to the days since installation (7, 30, 90, 180 or 365). */
function nearestKey(msgs: Msg[], since: number | null): string {
  const points = msgs.map((m) => Number(m.key)).filter((n) => n > 0)
  if (since === null || !points.length) return msgs[0]?.key || ''
  const best = points.reduce((a, b) => (Math.abs(b - since) < Math.abs(a - since) ? b : a))
  return String(best)
}

/**
 * Standard check-in messages for a work order's customer: pick one from the list, check the text, then send it
 * by WhatsApp or SMS, or copy it. The wording comes from Settings (checkInMessages), the same text the app sends
 * to the customer's portal at each check-in point, so every customer hears the same thing.
 */
export default function CheckInMessage({ meta, customer, completedOn, woNo }: { meta: OpsMeta; customer: string; completedOn?: string; woNo?: string }) {
  const msgs: Msg[] = useMemo(() => (Array.isArray(meta.settings?.checkInMessages) ? meta.settings.checkInMessages : []), [meta])
  const { data: customers = [] } = useQuery({ queryKey: ['ops-rows', 'Customers'], queryFn: () => getRows('Customers'), staleTime: 60_000 })
  // what the job installed: a backup-only customer gets no panel tips
  const { data: system } = useQuery({
    queryKey: ['wo-system', woNo], enabled: !!woNo, staleTime: 300_000,
    queryFn: () => api.get<{ panels: boolean; known: boolean }>(`/site-photos/${encodeURIComponent(woNo || '')}/system`).then((r) => r.data),
  })
  const backupOnly = !!system?.known && !system.panels
  const phone = String(customers.find((c) => String(c.full_name || '').toLowerCase() === customer.toLowerCase())?.phone || '')
  const since = completedOn ? Math.floor((Date.now() - new Date(completedOn.slice(0, 10)).getTime()) / 86_400_000) : null
  const [key, setKey] = useState('')
  const [text, setText] = useState('')
  useEffect(() => { if (!key && msgs.length) setKey(nearestKey(msgs, since)) }, [msgs, since, key])
  useEffect(() => {
    const m = msgs.find((x) => x.key === key)
    if (m) {
      // Good morning / afternoon / evening by Lagos time (Good day for a foreign number), not "Hello"
      const t = m.text.replace(/\{name\}/g, firstName(customer)).replace(/^\s*hello\b/i, greeting(phone))
      setText(backupOnly ? forBackup(t) : t)
    }
  }, [key, msgs, customer, backupOnly, phone])
  if (!msgs.length || !customer) return null

  const wa = waNumber(phone)
  const btn = 'inline-flex items-center gap-1.5 rounded-md px-3 py-2 text-xs font-semibold'
  return (
    <section className="rounded-lg border border-gray-200 bg-white p-3 space-y-2">
      <h3 className="text-sm font-semibold text-empire-navy">Check-in message</h3>
      <p className="text-[11px] text-gray-500">
        {customer}{phone ? ` · ${phone}` : ' · no phone number on the customer record'}
        {since !== null && since >= 0 ? ` · installed ${since} day${since === 1 ? '' : 's'} ago` : ''}
        {backupOnly ? ' · backup only (no panels): panel tips left out' : ''}
      </p>
      <select value={key} onChange={(e) => setKey(e.target.value)}
        className="w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold">
        {msgs.map((m) => <option key={m.key} value={m.key}>{m.label}</option>)}
      </select>
      <textarea value={text} onChange={(e) => setText(e.target.value)} rows={5}
        className="w-full border border-gray-200 rounded-md px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
      <div className="flex flex-wrap gap-2">
        <a href={wa ? `https://wa.me/${wa}?text=${encodeURIComponent(text)}` : undefined} target="_blank" rel="noopener noreferrer"
          aria-disabled={!wa} className={`${btn} ${wa ? 'bg-green-600 text-white' : 'bg-gray-100 text-gray-400 pointer-events-none'}`}>
          <MessageCircle size={14} /> WhatsApp
        </a>
        <a href={phone ? `sms:${phone}?body=${encodeURIComponent(text)}` : undefined}
          aria-disabled={!phone} className={`${btn} ${phone ? 'bg-empire-navy text-white' : 'bg-gray-100 text-gray-400 pointer-events-none'}`}>
          <MessageSquare size={14} /> SMS
        </a>
        <button type="button" onClick={async () => { if (await copyText(text)) toast.success('Message copied'); else toast.error('Could not copy: select the text and copy it') }}
          className={`${btn} border border-gray-200 text-gray-700`}>
          <Copy size={14} /> Copy
        </button>
      </div>
    </section>
  )
}
