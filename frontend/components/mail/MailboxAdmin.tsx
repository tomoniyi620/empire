'use client'
import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { Mail, Trash2 } from 'lucide-react'
import {
  addMailbox, changeMailbox, getAdminMailboxes, getAppEmail, getMailStaff, removeMailbox, testAppEmail,
  type AdminMailbox, type EmailTopic,
} from '@/lib/mail'
import { errorMessage } from '@/lib/ops'

const TOPIC: Record<EmailTopic['topic'], string> = {
  SALES: 'Leads, customers, quotes, marketers',
  FINANCE: 'Invoices, payments, financing',
  SUPPORT: 'Maintenance, warranty, site assessments, deliveries, POs, work orders',
  GENERAL: 'General information, enquiries, RFQs',
}

/**
 * Admins: the company mailboxes in the app (sales@, finance@, support@, info@, staff's own), which staff logins
 * read each one, and which address each kind of email the app sends goes out from.
 */
export default function MailboxAdmin() {
  const qc = useQueryClient()
  const boxesQ = useQuery({ queryKey: ['admin-mailboxes'], queryFn: getAdminMailboxes })
  const staffQ = useQuery({ queryKey: ['mail-staff'], queryFn: getMailStaff, staleTime: 300_000 })
  const topicsQ = useQuery({ queryKey: ['app-email'], queryFn: getAppEmail })
  const [adding, setAdding] = useState(false)
  const [form, setForm] = useState({ address: '', label: '', password: '', users: [] as string[] })
  const [busy, setBusy] = useState(false)
  const [testTo, setTestTo] = useState('')

  const reload = () => { qc.invalidateQueries({ queryKey: ['admin-mailboxes'] }); qc.invalidateQueries({ queryKey: ['app-email'] }); qc.invalidateQueries({ queryKey: ['mail-unread'] }); qc.invalidateQueries({ queryKey: ['mail-boxes'] }) }

  async function add() {
    setBusy(true)
    try {
      await addMailbox(form)
      toast.success(`${form.address} added`)
      setForm({ address: '', label: '', password: '', users: [] })
      setAdding(false)
      reload()
    } catch (e) {
      toast.error(errorMessage(e, 'Could not add the mailbox'), { duration: 8000 })
    } finally {
      setBusy(false)
    }
  }

  async function change(b: AdminMailbox, v: Parameters<typeof changeMailbox>[1], ok: string) {
    try { await changeMailbox(b.id, v); toast.success(ok); reload() } catch (e) { toast.error(errorMessage(e, 'Could not change it'), { duration: 8000 }) }
  }

  async function test(topic: EmailTopic['topic']) {
    try { await testAppEmail(testTo, topic); toast.success(`Test sent to ${testTo}`) } catch (e) { toast.error(errorMessage(e, 'The test was not sent'), { duration: 9000 }) }
  }

  const staff = staffQ.data || []
  const field = 'w-full border border-gray-200 rounded-md px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'

  function StaffPicker({ value, onChange }: { value: string[]; onChange: (v: string[]) => void }) {
    return (
      <div className="flex flex-wrap gap-1.5">
        {staff.map((s) => {
          const on = value.includes(s.username)
          return (
            <button type="button" key={s.username} onClick={() => onChange(on ? value.filter((x) => x !== s.username) : [...value, s.username])}
              className={`rounded-full border px-2.5 py-1 text-xs ${on ? 'border-empire-navy bg-empire-navy text-white' : 'border-gray-200 bg-white text-gray-700'}`}>
              {s.name || s.username}
            </button>
          )
        })}
      </div>
    )
  }

  return (
    <section className="space-y-3">
      <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy flex items-center gap-1.5"><Mail size={15} /> Email</h2>
      <div className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
        <p className="text-xs text-gray-600">
          Company mailboxes read and sent in the app (Email, top of the screen), the same mail as in Roundcube. Each one can be given
          to several staff, and a staff member can have several. The password is checked with the mail server, kept encrypted and never shown again.
        </p>
        {(boxesQ.data || []).map((b) => (
          <div key={b.id} className="rounded-md border border-gray-100 p-3 space-y-2">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-medium text-sm text-empire-navy">{b.address}</span>
              {b.label && <span className="text-xs text-gray-500">({b.label})</span>}
              {!b.active && <span className="rounded bg-gray-100 px-1.5 text-[11px] text-gray-600">switched off</span>}
              <span className="flex-1" />
              <button onClick={() => change(b, { active: !b.active }, b.active ? 'Switched off' : 'Switched on')} className="text-xs text-gray-600 underline">
                {b.active ? 'Switch off' : 'Switch on'}
              </button>
              <button onClick={() => { const pw = prompt(`New password for ${b.address}`); if (pw) change(b, { password: pw }, 'Password updated') }} className="text-xs text-gray-600 underline">New password</button>
              <button onClick={() => { if (confirm(`Take ${b.address} out of the app? The mail stays on the mail server.`)) removeMailbox(b.id).then(reload).catch((e) => toast.error(errorMessage(e))) }}
                className="p-1 text-red-700" aria-label={`Remove ${b.address}`}><Trash2 size={14} /></button>
            </div>
            {b.problem && <p className="text-xs text-amber-800">Last check failed: {b.problem}</p>}
            <div className="text-xs text-gray-500">Read by:</div>
            <StaffPicker value={b.users} onChange={(v) => change(b, { users: v }, 'Saved who reads it')} />
          </div>
        ))}
        {boxesQ.data && boxesQ.data.length === 0 && <p className="text-sm text-gray-500">No mailboxes yet.</p>}

        {adding ? (
          <div className="rounded-md border border-empire-gold/40 p-3 space-y-2">
            <div className="grid gap-2 sm:grid-cols-3">
              <input value={form.address} onChange={(e) => setForm({ ...form, address: e.target.value })} placeholder="sales@empireinvestmentsintl.com" className={field} autoComplete="off" />
              <input value={form.label} onChange={(e) => setForm({ ...form, label: e.target.value })} placeholder="Name shown, e.g. Sales" className={field} />
              <input type="password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} placeholder="Mailbox password" className={field} autoComplete="new-password" />
            </div>
            <div className="text-xs text-gray-500">Read by:</div>
            <StaffPicker value={form.users} onChange={(v) => setForm({ ...form, users: v })} />
            <div className="flex gap-2">
              <button onClick={add} disabled={busy || !form.address || !form.password} className="btn-navy text-xs px-4 disabled:opacity-50">{busy ? 'Checking with the mail server…' : 'Add mailbox'}</button>
              <button onClick={() => setAdding(false)} className="text-xs text-gray-600">Cancel</button>
            </div>
          </div>
        ) : (
          <button onClick={() => setAdding(true)} className="btn-navy text-xs px-4">Add a mailbox</button>
        )}
      </div>

      <div className="bg-white rounded-lg border border-gray-100 p-4 space-y-2">
        <div className="text-sm font-medium text-empire-navy">Email the app sends, by topic</div>
        <div className="divide-y divide-gray-100">
          {(topicsQ.data || []).map((t) => (
            <div key={t.topic} className="flex flex-wrap items-center gap-2 py-2 text-xs">
              <span className="w-52 font-medium text-gray-800">{t.address}</span>
              <span className="flex-1 text-gray-600">{TOPIC[t.topic]}</span>
              <span className={t.sendsFrom === t.address ? 'text-green-700' : t.sendsFrom ? 'text-amber-700' : 'text-red-700'}>
                {t.sendsFrom === t.address ? 'Ready' : t.sendsFrom ? `Not added: sends from ${t.sendsFrom}` : 'Not added yet'}
              </span>
              <button disabled={!t.sendsFrom || !testTo} onClick={() => test(t.topic)} className="text-gray-700 underline disabled:opacity-40">Send test</button>
            </div>
          ))}
        </div>
        <input value={testTo} onChange={(e) => setTestTo(e.target.value)} placeholder="Send tests to (your email)" className={field} />
      </div>
    </section>
  )
}
