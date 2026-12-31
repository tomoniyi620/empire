'use client'
import { useEffect, useMemo, useState } from 'react'
import { Copy, MessageCircle, MessageSquare } from 'lucide-react'
import toast from 'react-hot-toast'
import { waNumber } from '@/lib/docPdf'
import { copyText } from '@/lib/share'
import { greeting } from '@/lib/greeting'

/* The site assessment booking, sent to the person by WhatsApp or SMS from staff's own phone: most people booked are
   still leads with no portal login, so the app cannot notify them itself. Customers with a login also get it in their
   portal automatically. */

const firstName = (name: string) => name.trim().split(/\s+/)[0] || ''

function niceDate(d: string) {
  const t = new Date(d.slice(0, 10) + 'T12:00:00')
  return isNaN(t.getTime()) ? d : t.toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })
}

type Kind = 'booked' | 'reminder' | 'moved' | 'cancelled'
const LABEL: Record<Kind, string> = { booked: 'Booking confirmation', reminder: 'Reminder (the day before)', moved: 'New date', cancelled: 'Cancelled' }

function draft(kind: Kind, row: Record<string, any>) {
  // Good morning / afternoon / evening by Lagos time; Good day for a foreign number
  const first = firstName(String(row.customer_name || ''))
  const hi = greeting(String(row.phone || row.site_contact_phone || '')) + (first ? ` ${first}` : '')
  const when = `${row.booked_for ? niceDate(String(row.booked_for)) : 'the agreed day'}${row.booked_time ? ` at ${row.booked_time}` : ''}`
  const where = String(row.site_address || 'your site')
  const assessor = String(row.assessor_technician || row.assessor_staff || '')
  const who = assessor ? `${assessor}, our assessor,` : 'Our assessor'
  const end = 'Need another time? Call or WhatsApp us on 09066059936.\n\nEmpire International Limited'
  switch (kind) {
    case 'reminder':
      return `${hi}, a reminder that ${assessor ? `${assessor}, our assessor,` : 'our assessor'} visits ${where} tomorrow${row.booked_time ? ` at ${row.booked_time}` : ''} for your free solar site assessment. Please make sure someone is home and we can reach the roof and the distribution board. ${end}`
    case 'moved':
      return `${hi}, your free solar site assessment has a new date: ${when}, at ${where}. ${end}`
    case 'cancelled':
      return `${hi}, your solar site assessment on ${when} has been cancelled. Call or WhatsApp us on 09066059936 to book a new time.\n\nEmpire International Limited`
    default:
      return `${hi}, thank you for choosing Empire. Your free solar site assessment is booked for ${when} at ${where}. ${who} will check your roof, wiring and appliances to size the right system for you. ${end}`
  }
}

export default function AssessmentMessage({ row }: { row: Record<string, any> }) {
  const kinds: Kind[] = useMemo(() => (row.status === 'Cancelled' ? ['cancelled'] : ['booked', 'reminder', 'moved']), [row.status])
  const [kind, setKind] = useState<Kind>(kinds[0])
  const [text, setText] = useState('')
  useEffect(() => { if (!kinds.includes(kind)) setKind(kinds[0]) }, [kinds, kind])
  useEffect(() => { setText(draft(kind, row)) }, [kind, row])
  if (row.status === 'Done') return null
  const phone = String(row.phone || row.site_contact_phone || '')
  const wa = waNumber(phone)
  const btn = 'inline-flex items-center gap-1.5 rounded-md px-3 py-2 text-xs font-semibold'
  return (
    <section className="rounded-lg border border-gray-200 bg-white p-3 space-y-2">
      <h3 className="text-sm font-semibold text-empire-navy">Tell the customer</h3>
      <p className="text-[11px] text-gray-500">
        {row.customer_name || 'No name'}{phone ? ` · ${phone}` : ' · no phone number on the booking'}. Customers with a portal login are also told in their portal.
      </p>
      <select value={kind} onChange={(e) => setKind(e.target.value as Kind)}
        className="w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold">
        {kinds.map((k) => <option key={k} value={k}>{LABEL[k]}</option>)}
      </select>
      <textarea value={text} onChange={(e) => setText(e.target.value)} rows={6}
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
