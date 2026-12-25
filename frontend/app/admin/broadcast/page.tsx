'use client'
// Broadcasts and holiday greetings: write a message, choose who gets it, review how it reads for each person,
// approve to send it to their portals, and copy or share it (or a picture of it) on social media.
import { Suspense, useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { CalendarDays, Copy, Download, Image as ImageIcon, Send, Share2, Trash2 } from 'lucide-react'
import api from '@/lib/api'
import { errorMessage, fmtDate } from '@/lib/ops'
import { whatsappUrl } from '@/lib/share'
import { confirmDelete } from '@/lib/confirm'

type Group = { key: string; label: string; count: number }
type Bc = { id: number; title: string; message: string; audiences: string[]; status: string; holidayId?: number; showUntil?: string; sendOn?: string; createdBy?: string; createdAt?: string; approvedBy?: string; sentAt?: string; recipients?: number }
type Hol = { id: number; name: string; date: string; expected: boolean; yearly: boolean; greeting?: string; source?: string | null; daysAway: number; broadcastId?: number; broadcastStatus?: string }
type Overview = { groups: Group[]; broadcasts: Bc[]; holidays: Hol[] }

const SOCIAL_NAME = 'friends'
const blank = { title: '', message: 'Dear {first_name},\n\n', audiences: [] as string[], showUntil: '', sendOn: '' }

export default function Page() {
  return <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}><Broadcasts /></Suspense>
}

function Broadcasts() {
  const qc = useQueryClient()
  const params = useSearchParams()
  const q = useQuery({ queryKey: ['admin-broadcasts'], queryFn: async () => (await api.get<Overview>('/admin/broadcasts')).data })
  const [editing, setEditing] = useState<number | 'new' | null>(null)
  const [form, setForm] = useState(blank)
  const refresh = () => qc.invalidateQueries({ queryKey: ['admin-broadcasts'] })

  const open = (b: Bc) => { setEditing(b.id); setForm({ title: b.title, message: b.message, audiences: b.audiences, showUntil: b.showUntil || '', sendOn: b.sendOn || '' }); setTimeout(() => document.getElementById('composer')?.scrollIntoView({ behavior: 'smooth' }), 50) }
  useEffect(() => {
    const id = Number(params.get('id'))
    const b = q.data?.broadcasts.find((x) => x.id === id)
    if (b && editing === null) open(b)
  }, [q.data, params]) // eslint-disable-line react-hooks/exhaustive-deps

  if (q.isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (!q.data) return <p className="text-sm text-red-600">Could not load broadcasts.</p>
  const d = q.data
  const current = typeof editing === 'number' ? d.broadcasts.find((b) => b.id === editing) : undefined

  async function draftFor(h: Hol) {
    try { const b = (await api.post<Bc>(`/admin/holidays/${h.id}/draft`)).data; await refresh(); open(b) } catch (e) { toast.error(errorMessage(e)) }
  }

  return (
    <div className="max-w-4xl space-y-6">
      <div>
        <h1 className="text-2xl font-heading font-semibold text-empire-navy">Broadcasts &amp; greetings</h1>
        <p className="text-sm text-gray-600">Send a message to everyone, or to chosen groups. Holiday greetings are drafted a week ahead and you are told; nothing goes out until an admin approves it. Write <code className="bg-gray-100 px-1 rounded">{'{first_name}'}</code> and each person sees their own name.</p>
      </div>

      <Holidays list={d.holidays} onDraft={draftFor} onOpen={(id) => { const b = d.broadcasts.find((x) => x.id === id); if (b) open(b) }} refresh={refresh} />

      <div className="flex justify-between items-center">
        <h2 className="font-semibold text-empire-navy">Messages</h2>
        <button onClick={() => { setEditing('new'); setForm({ ...blank, audiences: d.groups.map((g) => g.key) }) }} className="rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm">New broadcast</button>
      </div>

      {editing !== null && (
        <Composer key={String(editing)} id={typeof editing === 'number' ? editing : null} status={current?.status || 'DRAFT'} sent={current}
          groups={d.groups} form={form} setForm={setForm} onDone={() => { refresh(); }} onClose={() => setEditing(null)} />
      )}

      <div className="space-y-2">
        {d.broadcasts.length === 0 && <p className="text-sm text-gray-500">No messages yet.</p>}
        {d.broadcasts.map((b) => (
          <button key={b.id} onClick={() => open(b)} className={`w-full text-left bg-white rounded-lg border p-3 hover:border-empire-gold ${editing === b.id ? 'border-empire-gold' : ''}`}>
            <div className="flex justify-between gap-2">
              <span className="font-medium text-empire-navy">{b.title}</span>
              <Status s={b.status} />
            </div>
            <div className="text-xs text-gray-500 mt-0.5">
              {b.status === 'SENT' ? `Sent ${fmtDate(String(b.sentAt).slice(0, 10))} by ${b.approvedBy} to ${b.recipients} people` : b.status === 'SCHEDULED' ? `Approved by ${b.approvedBy}: goes out on ${fmtDate(String(b.sendOn))}` : `Drafted ${fmtDate(String(b.createdAt).slice(0, 10))} by ${b.createdBy}`}
              {' · '}{b.audiences.length === d.groups.length ? 'Everyone' : b.audiences.map((a) => d.groups.find((g) => g.key === a)?.label || a).join(', ')}
            </div>
          </button>
        ))}
      </div>
    </div>
  )
}

function Status({ s }: { s: string }) {
  const tone = s === 'SENT' ? 'bg-green-50 text-green-700 border-green-200' : s === 'SCHEDULED' ? 'bg-blue-50 text-blue-700 border-blue-200' : s === 'DRAFT' ? 'bg-amber-50 text-amber-700 border-amber-200' : 'bg-gray-50 text-gray-500 border-gray-200'
  const label = s === 'SENT' ? 'Sent' : s === 'SCHEDULED' ? 'Scheduled' : s === 'DRAFT' ? 'Waiting for approval' : 'Cancelled'
  return <span className={`text-xs rounded-full border px-2 py-0.5 shrink-0 ${tone}`}>{label}</span>
}

/* ---------------------------------------------------------------- holidays */

function Holidays({ list, onDraft, onOpen, refresh }: { list: Hol[]; onDraft: (h: Hol) => void; onOpen: (id: number) => void; refresh: () => void }) {
  const [add, setAdd] = useState({ name: '', date: '', expected: false, yearly: false })
  const [edit, setEdit] = useState<number | null>(null)
  const [date, setDate] = useState('')
  async function save(h: Hol) {
    try { await api.put(`/admin/holidays/${h.id}`, { ...h, date }); setEdit(null); refresh(); toast.success('Date changed') } catch (e) { toast.error(errorMessage(e)) }
  }
  async function create() {
    try { await api.post('/admin/holidays', add); setAdd({ name: '', date: '', expected: false, yearly: false }); refresh(); toast.success('Holiday added') } catch (e) { toast.error(errorMessage(e)) }
  }
  async function remove(h: Hol) {
    if (!(await confirmDelete(`Remove ${h.name} (${fmtDate(h.date)}) from the holiday list?`, { yes: 'Remove' }))) return
    try { await api.delete(`/admin/holidays/${h.id}`); refresh() } catch (e) { toast.error(errorMessage(e)) }
  }
  return (
    <section className="bg-white rounded-lg border p-4 space-y-3">
      <h2 className="font-semibold text-empire-navy flex items-center gap-2"><CalendarDays size={18} /> Upcoming holidays</h2>
      <p className="text-xs text-gray-500">Admins are told a week before each one, with a greeting ready to review. Eid dates follow the moon: the app reads Nigerian news morning and evening and moves the date when the government or the Sultan announces it (you are told). You can still change it yourself.</p>
      <div className="divide-y">
        {list.map((h) => (
          <div key={h.id} className="py-2 flex flex-wrap items-center gap-2 text-sm">
            <div className="min-w-[12rem] flex-1">
              <div className="font-medium">{h.name}{h.expected && <span className="ml-1 text-xs text-amber-700">(expected date)</span>}</div>
              {edit === h.id ? (
                <span className="flex gap-1 mt-1"><input type="date" value={date} onChange={(e) => setDate(e.target.value)} className="rounded border px-2 py-1" />
                  <button onClick={() => save(h)} className="rounded bg-empire-navy text-white px-2">Save</button><button onClick={() => setEdit(null)} className="rounded border px-2">Cancel</button></span>
              ) : (
                <div className="text-xs text-gray-500">{fmtDate(h.date)} · {h.daysAway === 0 ? 'today' : h.daysAway === 1 ? 'tomorrow' : h.daysAway > 0 ? `in ${h.daysAway} days` : 'passed'}
                  {' · '}<button onClick={() => { setEdit(h.id); setDate(h.date) }} className="underline">change date</button></div>
              )}
              {h.source && <NewsSource s={h.source} />}
            </div>
            {h.broadcastId ? (
              <button onClick={() => onOpen(h.broadcastId!)} className="rounded-lg border border-empire-navy text-empire-navy px-3 py-1.5 text-xs">{h.broadcastStatus === 'SENT' ? 'Sent: view' : 'Review greeting'}</button>
            ) : h.daysAway >= 0 ? (
              <button onClick={() => onDraft(h)} className="rounded-lg border px-3 py-1.5 text-xs">Prepare greeting now</button>
            ) : null}
            <button onClick={() => remove(h)} title="Remove" className="p-1 text-gray-400 hover:text-red-600"><Trash2 size={15} /></button>
          </div>
        ))}
      </div>
      <div className="flex flex-wrap items-end gap-2 text-sm pt-2 border-t">
        <label>Add a holiday<input value={add.name} onChange={(e) => setAdd({ ...add, name: e.target.value })} placeholder="e.g. Mothers' Day" className="block rounded border px-2 py-1" /></label>
        <input type="date" value={add.date} onChange={(e) => setAdd({ ...add, date: e.target.value })} className="rounded border px-2 py-1" />
        <label className="flex items-center gap-1 text-xs"><input type="checkbox" checked={add.yearly} onChange={(e) => setAdd({ ...add, yearly: e.target.checked })} /> same date every year</label>
        <label className="flex items-center gap-1 text-xs"><input type="checkbox" checked={add.expected} onChange={(e) => setAdd({ ...add, expected: e.target.checked })} /> date not fixed yet</label>
        <button onClick={create} disabled={!add.name || !add.date} className="rounded bg-empire-navy text-white px-3 py-1.5 disabled:opacity-40">Add</button>
      </div>
    </section>
  )
}

/** Where a holiday's date came from: a news story (with its link) or an admin. */
function NewsSource({ s }: { s: string }) {
  const link = s.match(/https?:\/\/\S+$/)?.[0]
  const text = link ? s.slice(0, s.length - link.length).trim() : s
  return (
    <div className="text-xs text-green-700 mt-0.5">
      {link ? <>Date from the news: <a href={link} target="_blank" rel="noreferrer" className="underline">{text}</a></> : text}
    </div>
  )
}

/* ---------------------------------------------------------------- composing, approving, sharing */

function Composer({ id, status, sent, groups, form, setForm, onDone, onClose }: {
  id: number | null; status: string; sent?: Bc; groups: Group[]; form: typeof blank; setForm: (f: typeof blank) => void; onDone: () => void; onClose: () => void
}) {
  const scheduled = status === 'SCHEDULED'
  // a scheduled message can still be changed until it goes out
  const draft = status === 'DRAFT' || scheduled
  const today = new Date(Date.now() + 3600_000).toISOString().slice(0, 10)   // Lagos (UTC+1)
  const later = !!form.sendOn && form.sendOn > today
  const [busy, setBusy] = useState('')
  const [preview, setPreview] = useState<{ group: string; text: string }[]>([])
  const msgRef = useRef<HTMLTextAreaElement>(null)
  const count = useMemo(() => groups.filter((g) => form.audiences.includes(g.key)).reduce((n, g) => n + g.count, 0), [groups, form.audiences])
  const social = form.message.replaceAll('{first_name}', SOCIAL_NAME)
  const [socialText, setSocialText] = useState(social)
  useEffect(() => { setSocialText(form.message.replaceAll('{first_name}', SOCIAL_NAME)) }, [form.message])

  useEffect(() => {
    if (!form.message.trim() || !form.audiences.length) { setPreview([]); return }
    const t = setTimeout(() => api.post('/admin/broadcasts/preview', { message: form.message, audiences: form.audiences }).then((r) => setPreview(r.data)).catch(() => undefined), 500)
    return () => clearTimeout(t)
  }, [form.message, form.audiences])

  const toggle = (k: string) => setForm({ ...form, audiences: form.audiences.includes(k) ? form.audiences.filter((x) => x !== k) : [...form.audiences, k] })
  const insertName = () => {
    const el = msgRef.current
    const at = el?.selectionStart ?? form.message.length
    setForm({ ...form, message: form.message.slice(0, at) + '{first_name}' + form.message.slice(at) })
  }

  async function saveDraft(): Promise<number | null> {
    setBusy('save')
    try {
      const r = id ? await api.put<Bc>(`/admin/broadcasts/${id}`, form) : await api.post<Bc>('/admin/broadcasts', form)
      toast.success(r.data.status === 'SCHEDULED' ? 'Saved: still goes out on ' + fmtDate(String(r.data.sendOn)) : 'Draft saved'); onDone(); return r.data.id
    } catch (e) { toast.error(errorMessage(e)); return null } finally { setBusy('') }
  }
  async function approve() {
    if (!confirm(later ? `Approve “${form.title}” to go to ${count} people on ${fmtDate(form.sendOn)} (from 8 a.m.)? You can still change or cancel it until then.`
      : `Approve and send “${form.title}” to ${count} people now? Each person gets it in their portal (and a phone notification if they turned them on).`)) return
    const saved = await saveDraft()
    if (!saved) return
    setBusy('send')
    try { const r = (await api.post<Bc>(`/admin/broadcasts/${saved}/send`)).data; toast.success(r.status === 'SCHEDULED' ? `Scheduled for ${fmtDate(String(r.sendOn))}` : `Sent to ${r.recipients} people`); onDone(); onClose() } catch (e) { toast.error(errorMessage(e)) } finally { setBusy('') }
  }
  async function cancel() {
    if (!(await confirmDelete(draft ? (scheduled ? 'Cancel this scheduled message? It will not be sent.' : 'Cancel this draft? It will not be sent.') : 'Stop showing this message on the portals? (Notifications already sent stay.)', { title: draft ? 'Cancel draft' : 'Stop showing', yes: draft ? 'Cancel draft' : 'Stop showing', no: 'Keep it' }))) return
    try { await api.post(`/admin/broadcasts/${id}/cancel`); onDone(); onClose() } catch (e) { toast.error(errorMessage(e)) }
  }

  return (
    <section id="composer" className="bg-white rounded-lg border-2 border-empire-gold/60 p-4 space-y-4 scroll-mt-20">
      <div className="flex justify-between items-center">
        <h2 className="font-semibold text-empire-navy">{id ? (scheduled ? 'Scheduled message' : draft ? 'Review and approve' : 'Sent message') : 'New broadcast'}</h2>
        <button onClick={onClose} className="text-sm text-gray-500">Close</button>
      </div>
      {scheduled && sent && <p className="text-sm text-blue-700">Approved by {sent.approvedBy}: goes out on {fmtDate(String(sent.sendOn))} from 8 a.m. Changing the date to today or clearing it makes it a draft again, to approve once more.</p>}
      {!draft && sent && <p className="text-sm text-green-700">Sent {fmtDate(String(sent.sentAt).slice(0, 10))} by {sent.approvedBy} to {sent.recipients} people. Showing on portals until {sent.showUntil ? fmtDate(sent.showUntil) : '—'}.</p>}
      <label className="block text-sm">Title
        <input value={form.title} disabled={!draft} onChange={(e) => setForm({ ...form, title: e.target.value })} maxLength={150} className="mt-1 w-full rounded border px-3 py-2" placeholder="e.g. Merry Christmas from Empire!" />
      </label>
      <label className="block text-sm">Message
        <textarea ref={msgRef} value={form.message} disabled={!draft} onChange={(e) => setForm({ ...form, message: e.target.value })} maxLength={3000} rows={8} className="mt-1 w-full rounded border px-3 py-2" />
      </label>
      {draft && <button onClick={insertName} className="text-xs rounded border px-2 py-1">Insert {'{first_name}'}</button>}

      <div>
        <div className="text-sm font-medium mb-1">Who gets it ({count} people)</div>
        <div className="flex flex-wrap gap-2">
          {draft && <button onClick={() => setForm({ ...form, audiences: form.audiences.length === groups.length ? [] : groups.map((g) => g.key) })} className="text-xs rounded-full border px-3 py-1">{form.audiences.length === groups.length ? 'Clear all' : 'Everyone'}</button>}
          {groups.map((g) => (
            <label key={g.key} className={`text-xs rounded-full border px-3 py-1 flex items-center gap-1 cursor-pointer ${form.audiences.includes(g.key) ? 'bg-empire-navy text-white border-empire-navy' : ''}`}>
              <input type="checkbox" className="hidden" disabled={!draft} checked={form.audiences.includes(g.key)} onChange={() => toggle(g.key)} />{g.label} ({g.count})
            </label>
          ))}
        </div>
      </div>
      {draft && (
        <label className="block text-sm">Send on <span className="text-xs text-gray-500">(blank: as soon as it is approved; a date to come: that day from 8 a.m.)</span>
          <input type="date" min={today} value={form.sendOn} onChange={(e) => setForm({ ...form, sendOn: e.target.value })} className="ml-2 rounded border px-2 py-1" />
          {form.sendOn && <button type="button" onClick={() => setForm({ ...form, sendOn: '' })} className="ml-2 text-xs text-gray-500 underline">clear</button>}
        </label>
      )}
      {draft && (
        <label className="block text-sm">Show on their home screen until <span className="text-xs text-gray-500">(blank: a week after sending)</span>
          <input type="date" value={form.showUntil} onChange={(e) => setForm({ ...form, showUntil: e.target.value })} className="ml-2 rounded border px-2 py-1" />
        </label>
      )}

      {preview.length > 0 && (
        <div>
          <div className="text-sm font-medium mb-1">How it reads for each person (examples)</div>
          <div className="grid sm:grid-cols-2 gap-2">
            {preview.slice(0, 4).map((p) => (
              <div key={p.group} className="rounded-lg bg-empire-navy text-white p-3 text-xs">
                <div className="text-empire-gold mb-1">{p.group}</div>
                <div className="font-semibold">{form.title}</div>
                <p className="whitespace-pre-wrap mt-1 text-white/90">{p.text}</p>
              </div>
            ))}
          </div>
        </div>
      )}

      <div className="flex flex-wrap gap-2">
        {draft && <button onClick={saveDraft} disabled={!!busy} className="rounded-lg border border-empire-navy text-empire-navy px-4 py-2 text-sm">{scheduled ? 'Save changes' : 'Save draft'}</button>}
        {draft && !scheduled && <button onClick={approve} disabled={!!busy || !count} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm disabled:opacity-40"><Send size={16} /> {busy === 'send' ? 'Sending…' : later ? `Approve to send on ${fmtDate(form.sendOn)}` : `Approve and send to ${count}`}</button>}
        {id && <button onClick={cancel} className="rounded-lg border px-4 py-2 text-sm text-red-600">{scheduled ? 'Cancel it' : draft ? 'Cancel draft' : 'Stop showing it'}</button>}
      </div>

      <SocialShare title={form.title} text={socialText} setText={setSocialText} />
    </section>
  )
}

/** The message for Facebook, Instagram, WhatsApp status ...: copy it, share it, or make a picture of it. */
function SocialShare({ title, text, setText }: { title: string; text: string; setText: (t: string) => void }) {
  const [pic, setPic] = useState<{ url: string; blob: Blob } | null>(null)
  const full = `${title}\n\n${text}\n\n@Empire_Intl`
  async function copy() {
    try { await navigator.clipboard.writeText(full); toast.success('Copied: paste it into your post') } catch { toast.error('Could not copy') }
  }
  async function share() {
    try {
      if (pic && navigator.canShare?.({ files: [new File([pic.blob], 'greeting.png', { type: 'image/png' })] })) {
        navigator.clipboard?.writeText(full).catch(() => undefined)
        await navigator.share({ files: [new File([pic.blob], 'greeting.png', { type: 'image/png' })], text: full })
      } else if (navigator.share) await navigator.share({ title, text: full })
      else window.open(whatsappUrl(full), '_blank')
    } catch (e: any) { if (e?.name !== 'AbortError') toast.error('Could not share') }
  }
  async function makePicture() {
    try { const blob = await greetingCard(title, text); setPic({ url: URL.createObjectURL(blob), blob }) } catch { toast.error('Could not make the picture') }
  }
  return (
    <div className="border-t pt-4 space-y-2">
      <div className="text-sm font-medium">For social media</div>
      <p className="text-xs text-gray-500">The same message without a personal name. Change it here if you like; it does not change what people get in their portal.</p>
      <textarea value={text} onChange={(e) => setText(e.target.value)} rows={5} className="w-full rounded border px-3 py-2 text-sm" />
      <div className="flex flex-wrap gap-2">
        <button onClick={copy} className="inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-sm"><Copy size={15} /> Copy</button>
        <button onClick={share} className="inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-sm"><Share2 size={15} /> Share</button>
        <a href={whatsappUrl(full)} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-sm">WhatsApp</a>
        <button onClick={makePicture} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-navy text-white px-3 py-1.5 text-sm"><ImageIcon size={15} /> Make a picture (Instagram)</button>
      </div>
      {pic && (
        <div className="space-y-2">
          <img src={pic.url} alt="Greeting picture" className="w-full max-w-sm rounded border" />
          <a href={pic.url} download="Empire-greeting.png" className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-3 py-1.5 text-sm"><Download size={15} /> Download picture</a>
        </div>
      )}
    </div>
  )
}

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((res, rej) => { const i = new Image(); i.onload = () => res(i); i.onerror = rej; i.src = src })
}

function wrapLines(ctx: CanvasRenderingContext2D, text: string, width: number): string[] {
  const out: string[] = []
  for (const para of text.split('\n')) {
    if (!para.trim()) { out.push(''); continue }
    let line = ''
    for (const w of para.split(/\s+/)) {
      const t = line ? line + ' ' + w : w
      if (ctx.measureText(t).width > width && line) { out.push(line); line = w } else line = t
    }
    out.push(line)
  }
  return out
}

/** A square 1080 × 1080 greeting card in Empire's colours, with the logo and @Empire_Intl. */
async function greetingCard(title: string, text: string): Promise<Blob> {
  const S = 1080
  const c = document.createElement('canvas'); c.width = S; c.height = S
  const ctx = c.getContext('2d')!
  const g = ctx.createLinearGradient(0, 0, S, S); g.addColorStop(0, '#0b1f4d'); g.addColorStop(1, '#16306b')
  ctx.fillStyle = g; ctx.fillRect(0, 0, S, S)
  ctx.strokeStyle = '#e0b13a'; ctx.lineWidth = 6; ctx.strokeRect(36, 36, S - 72, S - 72)
  try { const logo = await loadImage('/images/empire-logo.png'); const w = 200, h = (logo.height / logo.width) * w; ctx.drawImage(logo, (S - w) / 2, 80, w, h) } catch { /* no logo */ }
  ctx.textAlign = 'center'
  ctx.fillStyle = '#e0b13a'
  let size = 64
  ctx.font = `700 ${size}px Georgia, serif`
  while (ctx.measureText(title).width > S - 200 && size > 36) { size -= 2; ctx.font = `700 ${size}px Georgia, serif` }
  ctx.fillText(title, S / 2, 360)
  // body: shrink until it fits
  let fs = 38, lines: string[] = []
  for (; fs >= 22; fs -= 2) {
    ctx.font = `400 ${fs}px Arial, sans-serif`
    lines = wrapLines(ctx, text, S - 220)
    if (lines.length * fs * 1.4 < 560) break
  }
  ctx.fillStyle = '#ffffff'
  let y = 430
  for (const l of lines) { ctx.fillText(l, S / 2, y); y += fs * 1.4 }
  ctx.fillStyle = '#e0b13a'; ctx.font = '600 32px Arial, sans-serif'
  ctx.fillText('@Empire_Intl · empireinvestmentsintl.com', S / 2, S - 80)
  return await new Promise<Blob>((res, rej) => c.toBlob((b) => (b ? res(b) : rej(new Error('no picture'))), 'image/png'))
}
