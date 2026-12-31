'use client'
import { useEffect, useMemo, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { ArrowLeft, Forward, Image as ImageIcon, Mail, Paperclip, PenSquare, RefreshCw, Reply, ReplyAll, Search, Signature as SignatureIcon, Star, Trash2, X } from 'lucide-react'
import {
  deleteMail, flagMail, getFolders, getMail, getMyMailboxes, moveMail, getSignature, openAttachment, readMail, saveSignature, sendMail,
  type MailItem, type MailMessage, type MyMailbox,
} from '@/lib/mail'
import { errorMessage } from '@/lib/ops'

const MAX_NEW_FILES = 14 * 1024 * 1024

type Draft = {
  to: string; cc: string; bcc: string; subject: string; text: string; files: File[]
  inReplyTo?: string; references?: string; forwardFolder?: string; forwardUid?: number; forwardNames?: string[]
}
const EMPTY: Draft = { to: '', cc: '', bcc: '', subject: '', text: '', files: [] }

/** The signature under what is written: at the bottom of a new email, above the quoted email in a reply or forward. */
const withSignature = (sig: string, rest = '') => (sig.trim() ? `\n\n${sig.trim()}` : '') + rest

function when(iso: string | null, long = false) {
  if (!iso) return ''
  const d = new Date(iso)
  const today = new Date()
  if (!long && d.toDateString() === today.toDateString()) return d.toLocaleTimeString('en-NG', { hour: '2-digit', minute: '2-digit' })
  return d.toLocaleString('en-NG', long ? { dateStyle: 'medium', timeStyle: 'short' } : { day: 'numeric', month: 'short' })
}

const nameOf = (who: string) => (who.split(',')[0] || '').replace(/<[^>]*>/, '').trim() || who
const size = (n: number) => (n >= 1048576 ? `${(n / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(n / 1024))} KB`)

/** The email's words, for quoting in a reply. */
function plainOf(m: MailMessage) {
  if (m.text.trim()) return m.text
  if (typeof window === 'undefined') return ''
  const doc = new DOMParser().parseFromString(m.html, 'text/html')
  return (doc.body.innerText || doc.body.textContent || '').replace(/\n{3,}/g, '\n\n')
}

/** The sanitised email shown in a sandbox: no scripts, no access to the app, links open in a new tab. */
function frameDoc(html: string, images: boolean) {
  const csp = `default-src 'none'; img-src data: ${images ? 'https: http:' : ''}; style-src 'unsafe-inline'; font-src data:;`
  return `<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="${csp}">
<base target="_blank"><style>body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;font-size:14px;color:#1f2937;margin:12px;word-wrap:break-word}img{max-width:100%;height:auto}table{max-width:100%}</style></head><body>${html}</body></html>`
}

export default function EmailPage() {
  const qc = useQueryClient()
  const boxesQ = useQuery({ queryKey: ['mail-boxes'], queryFn: getMyMailboxes, refetchInterval: 120_000 })
  const boxes = boxesQ.data || []
  const [boxId, setBoxId] = useState<number | null>(null)
  const [folder, setFolder] = useState('INBOX')
  const [page, setPage] = useState(0)
  const [q, setQ] = useState('')
  const [search, setSearch] = useState('')
  const [open, setOpen] = useState<number | null>(null)
  const [images, setImages] = useState(false)
  const [draft, setDraft] = useState<Draft | null>(null)
  const [editSig, setEditSig] = useState(false)
  const sigQ = useQuery({ queryKey: ['mail-signature'], queryFn: getSignature, staleTime: 300_000 })
  const sig = sigQ.data?.signature || ''
  const started = useRef(false)

  // a notice links to /staff/email/?m=<mailbox>&uid=<email>: open it
  useEffect(() => {
    if (started.current || !boxes.length) return
    started.current = true
    const p = new URLSearchParams(window.location.search)
    const m = Number(p.get('m')), uid = Number(p.get('uid'))
    const first = boxes.find((b) => b.id === m) || boxes[0]
    setBoxId(first.id)
    if (first.id === m && uid) setOpen(uid)
  }, [boxes])

  const box: MyMailbox | undefined = boxes.find((b) => b.id === boxId)
  const foldersQ = useQuery({ queryKey: ['mail-folders', boxId], queryFn: () => getFolders(boxId!), enabled: !!boxId, staleTime: 60_000 })
  const listQ = useQuery({ queryKey: ['mail-list', boxId, folder, page, search], queryFn: () => getMail(boxId!, folder, page, search),
    enabled: !!boxId, refetchInterval: 120_000, retry: false })
  const msgQ = useQuery({ queryKey: ['mail-msg', boxId, folder, open, images], queryFn: () => readMail(boxId!, folder, open!, images),
    enabled: !!boxId && open != null, retry: false, staleTime: 300_000 })

  useEffect(() => { if (msgQ.data) { qc.invalidateQueries({ queryKey: ['mail-boxes'] }); qc.invalidateQueries({ queryKey: ['mail-unread'] }) } }, [msgQ.data, qc])

  function pickBox(id: number) { setBoxId(id); setFolder('INBOX'); setPage(0); setSearch(''); setQ(''); setOpen(null) }
  function pickFolder(f: string) { setFolder(f); setPage(0); setOpen(null) }
  function refresh() { qc.invalidateQueries({ queryKey: ['mail-list', boxId] }); qc.invalidateQueries({ queryKey: ['mail-folders', boxId] }) }

  async function act(fn: () => Promise<unknown>, ok?: string) {
    try { const r = await fn(); toast.success(ok || (r as { message?: string })?.message || 'Done'); refresh() }
    catch (e) { toast.error(errorMessage(e, 'That did not work')) }
  }

  function reply(m: MailMessage, all: boolean) {
    const mine = (box?.address || '').toLowerCase()
    const others = all ? [m.to, m.cc].join(', ').split(',').map((s) => s.trim()).filter((s) => s && !s.toLowerCase().includes(mine)) : []
    const quoted = plainOf(m).split('\n').map((l) => '> ' + l).join('\n')
    setDraft({ ...EMPTY, to: m.replyTo || m.from, cc: others.join(', '),
      subject: /^re:/i.test(m.subject) ? m.subject : 'Re: ' + m.subject,
      text: withSignature(sig, `\n\nOn ${when(m.date, true)}, ${m.from} wrote:\n${quoted}`), inReplyTo: m.messageId, references: m.references })
  }
  function forward(m: MailMessage) {
    setDraft({ ...EMPTY, subject: /^fwd?:/i.test(m.subject) ? m.subject : 'Fwd: ' + m.subject,
      text: withSignature(sig, `\n\n---------- Forwarded message ----------\nFrom: ${m.from}\nDate: ${when(m.date, true)}\nSubject: ${m.subject}\nTo: ${m.to}\n\n${plainOf(m)}`),
      forwardFolder: folder, forwardUid: m.uid, forwardNames: m.attachments.map((a) => a.name) })
  }

  if (boxesQ.isLoading) return <p className="text-sm text-gray-500 p-4">Loading your email…</p>
  if (!boxes.length) {
    return (
      <div className="bg-white rounded-lg border border-gray-100 p-5 text-sm text-gray-600 space-y-2">
        <h1 className="font-heading font-semibold text-empire-navy flex items-center gap-2"><Mail size={18} /> Email</h1>
        <p>No mailbox is given to you yet. An admin adds company mailboxes (sales@, finance@, support@, info@ or your own) under Settings → Email and gives them to you.</p>
      </div>
    )
  }

  const list = listQ.data
  const m = msgQ.data
  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2 overflow-x-auto pb-1">
        {boxes.map((b) => (
          <button key={b.id} onClick={() => pickBox(b.id)}
            className={`shrink-0 rounded-full px-3 py-1.5 text-xs font-medium border ${b.id === boxId ? 'bg-empire-navy text-white border-empire-navy' : 'bg-white text-gray-700 border-gray-200'}`}>
            {b.label}{b.unread > 0 && <span className="ml-1.5 rounded-full bg-red-600 text-white px-1.5 text-[10px]">{b.unread}</span>}
          </button>
        ))}
        <button onClick={() => setEditSig(true)} className="ml-auto shrink-0 inline-flex items-center gap-1.5 rounded-md border border-gray-200 bg-white px-3 py-1.5 text-xs font-medium text-gray-700">
          <SignatureIcon size={14} /> Signature
        </button>
        <button onClick={() => setDraft({ ...EMPTY, text: withSignature(sig) })} className="shrink-0 inline-flex items-center gap-1.5 rounded-md bg-empire-gold px-3 py-1.5 text-xs font-semibold text-empire-navy">
          <PenSquare size={14} /> New email
        </button>
      </div>
      {box?.problem && <p className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-900">This mailbox could not be checked: {box.problem}. Ask an admin to check its password.</p>}

      <div className="grid gap-3 lg:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
        {/* the list (hidden on a phone while an email is open) */}
        <section className={`bg-white rounded-lg border border-gray-100 ${open != null ? 'hidden lg:block' : ''}`}>
          <div className="flex flex-wrap items-center gap-2 border-b border-gray-100 p-2">
            <select value={folder} onChange={(e) => pickFolder(e.target.value)} className="rounded border border-gray-200 px-2 py-1 text-sm">
              {(foldersQ.data || [{ name: 'INBOX', label: 'Inbox', unread: 0 }]).map((f) => (
                <option key={f.name} value={f.name}>{f.label}{f.unread ? ` (${f.unread})` : ''}</option>
              ))}
            </select>
            <form onSubmit={(e) => { e.preventDefault(); setSearch(q.trim()); setPage(0); setOpen(null) }} className="flex flex-1 min-w-[140px] items-center gap-1">
              <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search sender or subject" className="flex-1 min-w-0 rounded border border-gray-200 px-2 py-1 text-sm" />
              <button className="p-1.5 text-gray-500" aria-label="Search"><Search size={16} /></button>
              {search && <button type="button" onClick={() => { setQ(''); setSearch('') }} className="p-1.5 text-gray-500" aria-label="Clear search"><X size={16} /></button>}
            </form>
            <button onClick={refresh} className="p-1.5 text-gray-500" aria-label="Check for new email"><RefreshCw size={16} className={listQ.isFetching ? 'animate-spin' : ''} /></button>
          </div>
          {listQ.isError && <p className="p-3 text-sm text-red-700">{errorMessage(listQ.error, 'Could not read the mail')}</p>}
          {listQ.isLoading && <p className="p-3 text-sm text-gray-500">Loading…</p>}
          <ul className="divide-y divide-gray-100">
            {(list?.items || []).map((x: MailItem) => (
              <li key={x.uid}>
                <button onClick={() => { setOpen(x.uid); setImages(false) }}
                  className={`w-full text-left px-3 py-2.5 hover:bg-gray-50 ${open === x.uid ? 'bg-empire-cream' : ''}`}>
                  <div className="flex items-baseline gap-2">
                    <span className={`flex-1 truncate text-sm ${x.seen ? 'text-gray-700' : 'font-semibold text-empire-navy'}`}>
                      {nameOf(/^sent/i.test(folder.replace(/^INBOX\./i, '')) ? x.to : x.from)}
                    </span>
                    {x.flagged && <Star size={12} className="text-empire-gold fill-empire-gold" />}
                    {x.attachments && <Paperclip size={12} className="text-gray-400" />}
                    <span className="shrink-0 text-[11px] text-gray-500">{when(x.date)}</span>
                  </div>
                  <div className={`truncate text-xs ${x.seen ? 'text-gray-500' : 'text-gray-800'}`}>{x.subject}</div>
                </button>
              </li>
            ))}
            {list && list.items.length === 0 && <li className="p-4 text-sm text-gray-500">{search ? 'Nothing found.' : 'No email here.'}</li>}
          </ul>
          {list && list.pages > 1 && (
            <div className="flex items-center justify-between border-t border-gray-100 px-3 py-2 text-xs text-gray-600">
              <button disabled={page === 0} onClick={() => setPage(page - 1)} className="disabled:opacity-40">← Newer</button>
              <span>Page {page + 1} of {list.pages}</span>
              <button disabled={page + 1 >= list.pages} onClick={() => setPage(page + 1)} className="disabled:opacity-40">Older →</button>
            </div>
          )}
        </section>

        {/* the open email */}
        <section className={`bg-white rounded-lg border border-gray-100 min-h-[200px] ${open == null ? 'hidden lg:block' : ''}`}>
          {open == null && <p className="p-6 text-sm text-gray-500">Choose an email to read it.</p>}
          {open != null && msgQ.isLoading && <p className="p-4 text-sm text-gray-500">Opening…</p>}
          {open != null && msgQ.isError && <p className="p-4 text-sm text-red-700">{errorMessage(msgQ.error, 'Could not open the email')}</p>}
          {m && (
            <div>
              <div className="flex items-center gap-1 border-b border-gray-100 p-2">
                <button onClick={() => setOpen(null)} className="p-1.5 text-gray-600 lg:hidden" aria-label="Back to the list"><ArrowLeft size={18} /></button>
                <button onClick={() => reply(m, false)} className="inline-flex items-center gap-1 rounded px-2 py-1 text-xs text-gray-700 hover:bg-gray-100"><Reply size={14} /> Reply</button>
                <button onClick={() => reply(m, true)} className="inline-flex items-center gap-1 rounded px-2 py-1 text-xs text-gray-700 hover:bg-gray-100"><ReplyAll size={14} /> Reply all</button>
                <button onClick={() => forward(m)} className="inline-flex items-center gap-1 rounded px-2 py-1 text-xs text-gray-700 hover:bg-gray-100"><Forward size={14} /> Forward</button>
                <span className="flex-1" />
                <button onClick={() => act(() => flagMail(box!.id, folder, m.uid, 'seen', false), 'Marked as unread').then(() => setOpen(null))}
                  className="rounded px-2 py-1 text-xs text-gray-600 hover:bg-gray-100">Mark unread</button>
                {(foldersQ.data || []).length > 1 && (
                  <select value="" onChange={(e) => e.target.value && act(() => moveMail(box!.id, folder, m.uid, e.target.value)).then(() => setOpen(null))}
                    className="rounded border border-gray-200 px-1 py-1 text-xs text-gray-600" aria-label="Move to folder">
                    <option value="">Move to…</option>
                    {(foldersQ.data || []).filter((f) => f.name !== folder).map((f) => <option key={f.name} value={f.name}>{f.label}</option>)}
                  </select>
                )}
                <button onClick={() => { if (confirm('Delete this email? It goes to Trash.')) act(() => deleteMail(box!.id, folder, m.uid)).then(() => setOpen(null)) }}
                  className="p-1.5 text-red-700 hover:bg-red-50 rounded" aria-label="Delete"><Trash2 size={16} /></button>
              </div>
              <div className="px-4 py-3 space-y-1 border-b border-gray-100">
                <h2 className="font-heading font-semibold text-empire-navy">{m.subject}</h2>
                <p className="text-xs text-gray-700"><span className="text-gray-500">From</span> {m.from}</p>
                <p className="text-xs text-gray-700"><span className="text-gray-500">To</span> {m.to}{m.cc && <> · <span className="text-gray-500">Cc</span> {m.cc}</>}</p>
                <p className="text-[11px] text-gray-500">{when(m.date, true)}</p>
              </div>
              {m.remoteImagesBlocked && !images && (
                <button onClick={() => setImages(true)} className="m-3 inline-flex items-center gap-1.5 rounded bg-gray-100 px-2.5 py-1 text-xs text-gray-700">
                  <ImageIcon size={14} /> Pictures from the internet are hidden (they can tell the sender you opened it). Show them
                </button>
              )}
              {m.html
                ? <iframe title="Email" sandbox="allow-popups allow-popups-to-escape-sandbox" srcDoc={frameDoc(m.html, images)} className="w-full h-[60vh] border-0" />
                : <pre className="whitespace-pre-wrap break-words px-4 py-3 font-sans text-sm text-gray-800">{m.text}</pre>}
              {m.attachments.length > 0 && (
                <div className="border-t border-gray-100 p-3 flex flex-wrap gap-2">
                  {m.attachments.map((a) => (
                    <button key={a.index} onClick={() => openAttachment(box!.id, folder, m.uid, a).catch((e) => toast.error(errorMessage(e, 'Could not open it')))}
                      className="inline-flex items-center gap-1.5 rounded border border-gray-200 px-2 py-1 text-xs text-gray-700 hover:bg-gray-50">
                      <Paperclip size={12} /> {a.name} <span className="text-gray-400">{a.size ? size(a.size) : ''}</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </section>
      </div>

      {editSig && <SignatureEditor onClose={() => setEditSig(false)} />}
      {draft && box && <Compose box={box} boxes={boxes} draft={draft} onClose={() => setDraft(null)} onSent={() => { setDraft(null); refresh() }} />}
    </div>
  )
}

function Compose({ box, boxes, draft, onClose, onSent }: { box: MyMailbox; boxes: MyMailbox[]; draft: Draft; onClose: () => void; onSent: () => void }) {
  const [d, setD] = useState<Draft>(draft)
  const [fromId, setFromId] = useState(box.id)
  const [showBcc, setShowBcc] = useState(!!draft.bcc)
  const [sending, setSending] = useState(false)
  const newBytes = useMemo(() => d.files.reduce((n, f) => n + f.size, 0), [d.files])
  const set = (k: keyof Draft) => (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setD((x) => ({ ...x, [k]: e.target.value }))
  const replying = !!draft.inReplyTo || draft.forwardUid != null
  // start typing above the signature (a reply: also above the quoted email)
  const body = useRef<HTMLTextAreaElement>(null)
  useEffect(() => {
    const t = body.current
    if (!t) return
    if (draft.to) { t.focus(); t.setSelectionRange(0, 0); t.scrollTop = 0 }
  }, [draft.to])  // eslint-disable-line react-hooks/exhaustive-deps

  async function send() {
    if (!(d.to + d.cc + d.bcc).trim()) { toast.error('Add who it is to'); return }
    if (newBytes > MAX_NEW_FILES) { toast.error('Attachments come to more than 14 MB: send fewer, or share a link'); return }
    if (!d.subject.trim() && !confirm('Send with no subject?')) return
    setSending(true)
    try {
      await sendMail(fromId, d)
      toast.success('Sent')
      onSent()
    } catch (e) {
      toast.error(errorMessage(e, 'The email was not sent'), { duration: 8000 })
    } finally {
      setSending(false)
    }
  }

  const field = 'w-full min-w-0 rounded border border-gray-200 px-2 py-1.5 text-sm'
  return (
    <div className="fixed inset-0 z-40 flex items-end sm:items-center justify-center bg-black/40 p-0 sm:p-4" role="dialog" aria-modal="true">
      <div className="w-full sm:max-w-2xl max-h-[92vh] overflow-y-auto rounded-t-xl sm:rounded-xl bg-white p-4 space-y-2">
        <div className="flex items-center justify-between">
          <h2 className="font-heading font-semibold text-empire-navy">{draft.inReplyTo ? 'Reply' : draft.forwardUid != null ? 'Forward' : 'New email'}</h2>
          <button onClick={onClose} className="p-1 text-gray-500" aria-label="Close"><X size={18} /></button>
        </div>
        <label className="flex items-center gap-2 text-sm">
          <span className="w-12 shrink-0 text-xs text-gray-500">From</span>
          <select value={fromId} onChange={(e) => setFromId(Number(e.target.value))} disabled={replying} className={field}>
            {boxes.map((b) => <option key={b.id} value={b.id}>{b.label === b.address ? b.address : `${b.label} <${b.address}>`}</option>)}
          </select>
        </label>
        <label className="flex items-center gap-2"><span className="w-12 shrink-0 text-xs text-gray-500">To</span><input value={d.to} onChange={set('to')} className={field} placeholder="name@example.com, …" autoFocus={!draft.to} /></label>
        <label className="flex items-center gap-2"><span className="w-12 shrink-0 text-xs text-gray-500">Cc</span><input value={d.cc} onChange={set('cc')} className={field} />
          {!showBcc && <button type="button" onClick={() => setShowBcc(true)} className="text-xs text-gray-500 shrink-0">Bcc</button>}</label>
        {showBcc && <label className="flex items-center gap-2"><span className="w-12 shrink-0 text-xs text-gray-500">Bcc</span><input value={d.bcc} onChange={set('bcc')} className={field} /></label>}
        <label className="flex items-center gap-2"><span className="w-12 shrink-0 text-xs text-gray-500">Subject</span><input value={d.subject} onChange={set('subject')} className={field} /></label>
        <textarea ref={body} value={d.text} onChange={set('text')} rows={12} className={`${field} font-sans`} />
        {d.forwardNames && d.forwardNames.length > 0 && <p className="text-xs text-gray-600">Forwarded with: {d.forwardNames.join(', ')}</p>}
        <div className="flex flex-wrap items-center gap-2">
          <label className="inline-flex cursor-pointer items-center gap-1.5 rounded border border-gray-200 px-2.5 py-1.5 text-xs text-gray-700">
            <Paperclip size={14} /> Attach files
            <input type="file" multiple className="hidden" onChange={(e) => { const fs = Array.from(e.target.files || []); setD((x) => ({ ...x, files: [...x.files, ...fs] })); e.target.value = '' }} />
          </label>
          {d.files.map((f, i) => (
            <span key={i} className="inline-flex items-center gap-1 rounded bg-gray-100 px-2 py-1 text-xs text-gray-700">
              {f.name} <span className="text-gray-400">{size(f.size)}</span>
              <button onClick={() => setD((x) => ({ ...x, files: x.files.filter((_, j) => j !== i) }))} aria-label={`Remove ${f.name}`}><X size={12} /></button>
            </span>
          ))}
          {newBytes > MAX_NEW_FILES && <span className="text-xs text-red-700">More than 14 MB</span>}
        </div>
        <div className="flex justify-end gap-2 pt-1">
          <button onClick={onClose} className="rounded px-3 py-1.5 text-sm text-gray-600">Cancel</button>
          <button onClick={send} disabled={sending} className="rounded bg-empire-navy px-4 py-1.5 text-sm font-semibold text-white disabled:opacity-50">{sending ? 'Sending…' : 'Send'}</button>
        </div>
      </div>
    </div>
  )
}

function SignatureEditor({ onClose }: { onClose: () => void }) {
  const qc = useQueryClient()
  const q = useQuery({ queryKey: ['mail-signature'], queryFn: getSignature })
  const [text, setText] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const value = text ?? q.data?.signature ?? ''

  async function save() {
    setSaving(true)
    try {
      const r = await saveSignature(value)
      qc.setQueryData(['mail-signature'], r)
      toast.success(r.signature ? 'Signature saved' : 'Signature turned off')
      onClose()
    } catch (e) {
      toast.error(errorMessage(e, 'The signature was not saved'))
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="fixed inset-0 z-40 flex items-end sm:items-center justify-center bg-black/40 p-0 sm:p-4" role="dialog" aria-modal="true">
      <div className="w-full sm:max-w-lg rounded-t-xl sm:rounded-xl bg-white p-4 space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="font-heading font-semibold text-empire-navy">Your email signature</h2>
          <button onClick={onClose} className="p-1 text-gray-500" aria-label="Close"><X size={18} /></button>
        </div>
        <p className="text-xs text-gray-600">
          It goes at the bottom of every new email you write here, and under your words in a reply or forward. You can still change or remove it in any one email.
          Leave it empty for no signature.
        </p>
        {q.isLoading ? <p className="text-sm text-gray-500">Loading…</p> : (
          <textarea value={value} onChange={(e) => setText(e.target.value)} rows={7} maxLength={2000} aria-label="Signature"
            className="w-full rounded border border-gray-200 px-2 py-1.5 text-sm font-sans" />
        )}
        <div className="flex flex-wrap items-center gap-2">
          {q.data && value !== q.data.suggested && (
            <button onClick={() => setText(q.data!.suggested)} className="text-xs text-empire-navy underline">Use the suggested signature</button>
          )}
          <span className="flex-1" />
          <button onClick={onClose} className="rounded px-3 py-1.5 text-sm text-gray-600">Cancel</button>
          <button onClick={save} disabled={saving || q.isLoading} className="rounded bg-empire-navy px-4 py-1.5 text-sm font-semibold text-white disabled:opacity-50">{saving ? 'Saving…' : 'Save'}</button>
        </div>
      </div>
    </div>
  )
}
