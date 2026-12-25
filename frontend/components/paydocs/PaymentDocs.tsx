'use client'
import { useMemo, useRef, useState } from 'react'
import MoneyInput from '@/components/MoneyInput'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import {
  Upload, FileText, Image as ImageIcon, Link2, Wand2, PlusCircle, Unlink, Trash2, Download, Search, CheckCircle2, AlertTriangle, X, Save, FolderOpen,
} from 'lucide-react'
import {
  BUSINESS_LABEL, PayDoc, RecordView, autoMatchDocs, newPaymentFor, deletePayDoc, downloadMonthZip, getMissing, getSuggestions, linkPayDoc, listDocs, openPayDoc,
  unlinkPayDoc, updatePayDoc, uploadPayDoc,
} from '@/lib/paydocs'
import { fmtDate, fmtMoney } from '@/lib/ops'
import { getAuthUser } from '@/lib/auth'
import BackButton from '@/components/BackButton'
import { confirmDelete } from '@/lib/confirm'

const err = (e: any, d: string) => e?.response?.data?.message || e?.response?.data?.error || d
const thisMonth = () => new Date().toISOString().slice(0, 7)
const monthName = (m: string) => {
  const [y, mo] = m.split('-').map(Number)
  return y && mo ? new Date(y, mo - 1, 1).toLocaleDateString('en-GB', { month: 'long', year: 'numeric' }) : m
}
/** A customer's or car buyer's payment that has no record yet: the new-record form, filled in from the document. */
function recordHref(doc: PayDoc): string | null {
  if (doc.direction === 'OUT' || doc.origin === 'CLAIM') return null
  const solar = doc.business === 'SOLAR'
  if (!solar && doc.business !== 'AUTOMOBILE') return null
  const pf: Record<string, string> = solar
    ? { date: doc.date || '', amount: doc.amount != null ? String(doc.amount) : '', reference_receipt_no: doc.transactionRef || '', method: 'Bank transfer',
        notes: `Proof: payment document #${doc.id}${doc.party ? ` (from ${doc.party})` : ''}` }
    : { payment_date: doc.date || '', amount_received: doc.amount != null ? String(doc.amount) : '', reference_receipt: doc.transactionRef || '',
        notes: `Proof: payment document #${doc.id}${doc.party ? ` (from ${doc.party})` : ''}` }
  const clean = Object.fromEntries(Object.entries(pf).filter(([, v]) => v))
  const sheet = solar ? 'Payments' : 'Auto_Buyer_Payments'
  return `${solar ? '/staff' : '/auto'}/sheet/?s=${sheet}&new=1&paydoc=${doc.id}&pf=${encodeURIComponent(JSON.stringify(clean))}`
}
const dirLabel = (d?: string | null) => (d === 'IN' ? 'Money in' : d === 'OUT' ? 'Money out' : 'Not sorted')

/**
 * Payment documents: upload receipts and transfer slips, have the date, amount, transaction ID and payer read
 * from PDFs, sort them by business, month and direction, and match each one to its payment record. Linking fills in
 * the record's transaction ID and date where those are blank.
 */
export default function PaymentDocs({ business: fixed }: { business?: 'SOLAR' | 'AUTOMOBILE' }) {
  const qc = useQueryClient()
  const me = getAuthUser()
  const admin = me?.role === 'ADMIN' || me?.role === 'SUPER_ADMIN'
  const [view, setView] = useState<'docs' | 'missing'>('docs')
  const [business, setBusiness] = useState<string>(fixed ?? '')
  const [month, setMonth] = useState('')
  const [direction, setDirection] = useState('')
  const [status, setStatus] = useState('')
  const [q, setQ] = useState('')
  const [uploadBiz, setUploadBiz] = useState<string>(fixed ?? '')
  const [busy, setBusy] = useState(false)
  const [open, setOpen] = useState<PayDoc | null>(null)
  const fileRef = useRef<HTMLInputElement>(null)

  const filters = { business: business || undefined, month: month || undefined, direction: direction || undefined, status: status || undefined, q: q.trim() || undefined }
  const { data, isLoading, isError } = useQuery({ queryKey: ['paydocs', filters], queryFn: () => listDocs(filters) })
  const businesses = data?.businesses ?? []
  const months = Object.keys(data?.months ?? {})
  const missingMonth = month || thisMonth()
  const { data: missing = [], isLoading: missingLoading } = useQuery({
    queryKey: ['paydocs-missing', missingMonth, business], queryFn: () => getMissing(missingMonth, business || undefined), enabled: view === 'missing',
  })

  const grouped = useMemo(() => {
    const g = new Map<string, PayDoc[]>()
    for (const d of data?.docs ?? []) g.set(d.month, [...(g.get(d.month) ?? []), d])
    return Array.from(g.entries())
  }, [data])

  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['paydocs'] })
    qc.invalidateQueries({ queryKey: ['paydocs-missing'] })
    qc.invalidateQueries({ queryKey: ['ops-rows'] })
  }

  const [matching, setMatching] = useState(false)
  async function matchAll() {
    setMatching(true)
    try {
      const r = await autoMatchDocs(business || undefined)
      refresh()
      const parts = [`${r.linked.length} matched`]
      if (r.unsure) parts.push(`${r.unsure} need you to choose`)
      if (r.noRecord) parts.push(`${r.noRecord} have no payment record yet: open one and press Record this payment`)
      toast.success(parts.join(' · '), { duration: 9000 })
      if (r.unsure || r.noRecord) setStatus('unmatched')
    } catch (e) { toast.error(err(e, 'Could not match')) } finally { setMatching(false) }
  }

  async function onFiles(files: FileList | null) {
    if (!files?.length) return
    const biz = uploadBiz || fixed || businesses[0]
    if (!biz) return toast.error('Choose the business first')
    setBusy(true)
    let last: PayDoc | null = null
    for (const f of Array.from(files)) {
      try {
        const d = await uploadPayDoc(f, biz)
        last = d
        toast.success(d.read ? `${f.name}: details read from the PDF` : `${f.name}: filed. Type in its details.`)
      } catch (e) {
        toast.error(`${f.name}: ${err(e, 'upload failed')}`)
      }
    }
    setBusy(false)
    if (fileRef.current) fileRef.current.value = ''
    refresh()
    if (last && files.length === 1) setOpen(last)
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <div className="mb-2"><BackButton fallback={fixed === 'AUTOMOBILE' ? '/auto/tabs/' : fixed === 'SOLAR' ? '/staff/tabs/' : '/admin/'} /></div>
          <h1 className="text-xl font-semibold text-empire-navy flex items-center gap-2"><FolderOpen size={20} /> Payment documents</h1>
          <p className="text-sm text-gray-500 max-w-2xl">
            Upload receipts and transfer slips. PDFs are read for the date, amount, transaction ID and payer; check them, then link
            each document to its payment record. Linking fills in the record&apos;s transaction ID and date where they are blank.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {!fixed && businesses.length > 1 && (
            <select value={uploadBiz} onChange={(e) => setUploadBiz(e.target.value)} className="border rounded-md px-2 py-2 text-sm" aria-label="Business for upload">
              <option value="">File under…</option>
              {businesses.map((b) => <option key={b} value={b}>{BUSINESS_LABEL[b]}</option>)}
            </select>
          )}
          <input ref={fileRef} type="file" multiple accept="application/pdf,image/jpeg,image/png,image/webp,image/heic,image/heif"
            className="hidden" onChange={(e) => onFiles(e.target.files)} />
          <button disabled={busy} onClick={() => {
            if (!fixed && businesses.length > 1 && !uploadBiz) return toast.error('Choose which business the documents are for')
            fileRef.current?.click()
          }} className="btn-gold text-sm disabled:opacity-50">
            <Upload size={16} /> {busy ? 'Uploading…' : 'Upload documents'}
          </button>
          <button disabled={matching} onClick={matchAll} title="Link every document that has one sure payment record (same transaction ID, or same amount and payer a few days apart)"
            className="flex items-center gap-1 text-sm border border-empire-navy text-empire-navy rounded-md px-3 py-2 disabled:opacity-50">
            <Wand2 size={16} /> {matching ? 'Matching…' : 'Match all'}
          </button>
        </div>
      </div>

      <div className="flex flex-wrap gap-2 items-center bg-white border border-gray-100 rounded-lg p-3">
        <div className="flex gap-1 bg-gray-100 rounded-lg p-1">
          {(['docs', 'missing'] as const).map((t) => (
            <button key={t} onClick={() => setView(t)}
              className={`px-3 py-1.5 rounded-md text-sm font-medium ${view === t ? 'bg-white shadow-sm text-empire-navy' : 'text-gray-500'}`}>
              {t === 'docs' ? 'Documents' : 'Payments with no receipt'}
            </button>
          ))}
        </div>
        {!fixed && businesses.length > 1 && (
          <select value={business} onChange={(e) => setBusiness(e.target.value)} className="border rounded-md px-2 py-1.5 text-sm" aria-label="Business">
            <option value="">All businesses</option>
            {businesses.map((b) => <option key={b} value={b}>{BUSINESS_LABEL[b]}</option>)}
          </select>
        )}
        <input type="month" value={month} onChange={(e) => setMonth(e.target.value)} className="border rounded-md px-2 py-1.5 text-sm" aria-label="Month" />
        {month && <button onClick={() => setMonth('')} className="text-xs text-gray-500 underline">All months</button>}
        {view === 'docs' && (
          <>
            <select value={direction} onChange={(e) => setDirection(e.target.value)} className="border rounded-md px-2 py-1.5 text-sm" aria-label="Direction">
              <option value="">In and out</option>
              <option value="IN">Money in</option>
              <option value="OUT">Money out</option>
            </select>
            <select value={status} onChange={(e) => setStatus(e.target.value)} className="border rounded-md px-2 py-1.5 text-sm" aria-label="Matched">
              <option value="">Matched or not</option>
              <option value="unmatched">Not matched yet</option>
              <option value="matched">Matched</option>
              <option value="portal">Sent from portals</option>
              <option value="claims">Expense claims</option>
            </select>
            <label className="flex items-center gap-1 border rounded-md px-2 py-1.5 text-sm flex-1 min-w-[10rem]">
              <Search size={14} className="text-gray-400" />
              <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Payer, transaction ID, amount…" className="outline-none w-full" />
            </label>
          </>
        )}
        {month && (
          <button onClick={() => downloadMonthZip(month, business || undefined).catch((e) => toast.error(err(e, 'No documents to download')))}
            className="flex items-center gap-1 text-sm text-empire-navy border rounded-md px-2 py-1.5 hover:bg-gray-50">
            <Download size={14} /> Download {monthName(month)} (zip)
          </button>
        )}
      </div>

      {view === 'docs' && (
        <>
          {months.length > 0 && !month && (
            <div className="flex flex-wrap gap-2">
              {months.map((m) => (
                <button key={m} onClick={() => setMonth(m)} className="text-xs bg-white border border-gray-200 rounded-full px-3 py-1 hover:border-empire-gold">
                  {monthName(m)} <span className="text-gray-400">({data!.months[m]})</span>
                </button>
              ))}
            </div>
          )}
          {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
          {isError && <p className="text-sm text-red-600">Could not load the documents.</p>}
          {!isLoading && !grouped.length && <p className="text-sm text-gray-500">No documents here yet.</p>}
          {grouped.map(([m, docs]) => (
            <section key={m}>
              <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">{monthName(m)}</h2>
              <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
                {docs.map((d) => (
                  <button key={d.id} onClick={() => setOpen(d)} className="w-full text-left px-4 py-3 flex items-center gap-3 hover:bg-gray-50">
                    {d.contentType === 'application/pdf' ? <FileText size={18} className="text-empire-gold-dark shrink-0" /> : <ImageIcon size={18} className="text-empire-gold-dark shrink-0" />}
                    <div className="flex-1 min-w-0">
                      <div className="text-sm text-empire-navy font-medium truncate">{d.party || d.fileName}</div>
                      <div className="text-xs text-gray-500 truncate">
                        {fmtDate(d.date) || 'No date'} · {d.transactionRef || 'no transaction ID'} · {dirLabel(d.direction)}
                        {!fixed && ` · ${BUSINESS_LABEL[d.business]}`}
                      </div>
                    </div>
                    <div className="text-right shrink-0">
                      <div className="text-sm font-semibold text-empire-navy">{d.amount != null ? fmtMoney(d.amount) : '—'}</div>
                      {d.linkedKey
                        ? <div className="text-xs text-green-700 flex items-center gap-1 justify-end"><CheckCircle2 size={12} /> {d.linkedKey}</div>
                        : <div className="text-xs text-amber-700">Not matched</div>}
                    </div>
                  </button>
                ))}
              </div>
            </section>
          ))}
        </>
      )}

      {view === 'missing' && (
        <section>
          <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Payments in {monthName(missingMonth)} with no document</h2>
          {missingLoading && <p className="text-sm text-gray-500">Loading…</p>}
          {!missingLoading && !missing.length && <p className="text-sm text-gray-500">Every payment this month has a document.</p>}
          {!!missing.length && (
            <div className="bg-white rounded-lg border border-gray-100 overflow-x-auto">
              <table className="w-full text-sm">
                <thead className="bg-gray-50 text-xs text-gray-500 uppercase">
                  <tr>{['Date', 'Record', 'Kind', 'Paid by / to', 'Amount', 'Reference'].map((h) => <th key={h} className="text-left px-3 py-2">{h}</th>)}</tr>
                </thead>
                <tbody className="divide-y divide-gray-50">
                  {missing.map((r) => (
                    <tr key={r.sheet + r.key}>
                      <td className="px-3 py-2 whitespace-nowrap">{fmtDate(r.date)}</td>
                      <td className="px-3 py-2 whitespace-nowrap">{r.key}</td>
                      <td className="px-3 py-2">{r.kind}{!fixed && r.business ? ` (${BUSINESS_LABEL[r.business]})` : ''}</td>
                      <td className="px-3 py-2">{r.party}</td>
                      <td className="px-3 py-2 whitespace-nowrap">{fmtMoney(r.amount)}</td>
                      <td className="px-3 py-2">{r.reference || <span className="text-gray-400">blank</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {open && <DocPanel doc={open} admin={admin} businesses={fixed ? [] : businesses} onClose={() => setOpen(null)}
        onChanged={(d) => { setOpen(d); refresh() }} onDeleted={() => { setOpen(null); refresh() }} />}
    </div>
  )
}

function DocPanel({ doc, admin, businesses, onClose, onChanged, onDeleted }: {
  doc: PayDoc; admin: boolean; businesses: string[]; onClose: () => void; onChanged: (d: PayDoc) => void; onDeleted: () => void
}) {
  const [f, setF] = useState({
    business: doc.business, direction: doc.direction ?? '', date: doc.date ?? '', amount: doc.amount != null ? String(doc.amount) : '',
    party: doc.party ?? '', transactionRef: doc.transactionRef ?? '', notes: doc.notes ?? '',
  })
  const [fill, setFill] = useState(true)
  const [saving, setSaving] = useState(false)
  const [messages, setMessages] = useState<string[]>([...(doc.warnings ?? []), ...(doc.linkNotes ?? [])])
  const dirty = f.business !== doc.business || f.direction !== (doc.direction ?? '') || f.date !== (doc.date ?? '')
    || f.amount !== (doc.amount != null ? String(doc.amount) : '') || f.party !== (doc.party ?? '')
    || f.transactionRef !== (doc.transactionRef ?? '') || f.notes !== (doc.notes ?? '')

  const { data: suggestions = [], isLoading, refetch } = useQuery({
    queryKey: ['paydoc-suggest', doc.id, doc.date, doc.amount, doc.party, doc.transactionRef, doc.direction],
    queryFn: () => getSuggestions(doc.id), enabled: !doc.linkedKey, initialData: doc.suggestions,
  })

  async function save() {
    setSaving(true)
    try {
      const d = await updatePayDoc(doc.id, f)
      setMessages(d.warnings ?? [])
      onChanged(d)
      refetch()
      toast.success('Saved')
    } catch (e) { toast.error(err(e, 'Could not save')) } finally { setSaving(false) }
  }

  async function link(r: RecordView) {
    if (dirty) return toast.error('Save your changes first')
    try {
      const d = await linkPayDoc(doc.id, r.sheet, r.key, fill)
      setMessages(d.linkNotes ?? [])
      onChanged(d)
      toast.success(d.filledNow?.length ? `Linked to ${r.key}; filled in the ${d.filledNow.join(' and ')}` : `Linked to ${r.key}`)
    } catch (e) { toast.error(err(e, 'Could not link')) }
  }

  async function unlink() {
    try { onChanged(await unlinkPayDoc(doc.id)); setMessages([]); toast.success('Unlinked') } catch (e) { toast.error(err(e, 'Could not unlink')) }
  }

  async function remove() {
    if (!(await confirmDelete('Delete this document? It will no longer appear in the list.', {}))) return
    try { await deletePayDoc(doc.id); toast.success('Deleted'); onDeleted() } catch (e) { toast.error(err(e, 'Could not delete')) }
  }

  const input = 'w-full border rounded-md px-2 py-1.5 text-sm'
  return (
    <div className="fixed inset-0 z-50 bg-black/40 flex justify-end" onClick={onClose}>
      <div className="bg-white w-full max-w-xl h-full overflow-y-auto p-5 space-y-4" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-start justify-between gap-2">
          <div className="min-w-0">
            <h2 className="font-semibold text-empire-navy">Document #{doc.id}</h2>
            <p className="text-xs text-gray-500 break-all">{doc.fileName} · uploaded by {doc.uploadedBy} on {fmtDate(doc.uploadedAt)} · {doc.readFrom}
              {doc.origin === 'PORTAL' && ' · sent from the portal'}
              {doc.origin === 'CLAIM' && ` · expense claim (${(doc.claimStatus || '').toLowerCase()})`}</p>
          </div>
          <button onClick={onClose} aria-label="Close" className="p-1 text-gray-500"><X size={18} /></button>
        </div>
        <button onClick={() => openPayDoc(doc).catch((e) => toast.error(err(e, 'Could not open')))}
          className="flex items-center gap-1 text-sm text-empire-navy underline"><FileText size={14} /> Open the document</button>

        {(doc.sender || doc.beneficiary) && (
          <p className="text-xs text-gray-600 bg-gray-50 rounded p-2">Read from the PDF: sender <b>{doc.sender || '—'}</b>, beneficiary <b>{doc.beneficiary || '—'}</b></p>
        )}

        <div className="grid grid-cols-2 gap-3">
          {businesses.length > 1 && (
            <label className="text-xs text-gray-600 col-span-2">Business
              <select value={f.business} onChange={(e) => setF({ ...f, business: e.target.value as any })} className={input}>
                {businesses.map((b) => <option key={b} value={b}>{BUSINESS_LABEL[b]}</option>)}
              </select>
            </label>
          )}
          <label className="text-xs text-gray-600">Money
            <select value={f.direction} onChange={(e) => setF({ ...f, direction: e.target.value })} className={input}>
              <option value="">Not sorted</option>
              <option value="IN">In (paid to Empire)</option>
              <option value="OUT">Out (paid by Empire)</option>
            </select>
          </label>
          <label className="text-xs text-gray-600">Date
            <input type="date" value={f.date} onChange={(e) => setF({ ...f, date: e.target.value })} className={input} />
          </label>
          <label className="text-xs text-gray-600">Amount (₦)
            <MoneyInput value={f.amount} onChange={(v) => setF({ ...f, amount: v })} className={input} />
          </label>
          <label className="text-xs text-gray-600">Transaction ID
            <input value={f.transactionRef} onChange={(e) => setF({ ...f, transactionRef: e.target.value })} className={input} />
          </label>
          <label className="text-xs text-gray-600 col-span-2">Payer / payee
            <input value={f.party} onChange={(e) => setF({ ...f, party: e.target.value })} className={input} />
          </label>
          <label className="text-xs text-gray-600 col-span-2">Notes
            <textarea value={f.notes} onChange={(e) => setF({ ...f, notes: e.target.value })} rows={2} className={input} />
          </label>
        </div>
        <div className="flex items-center gap-2">
          <button disabled={!dirty || saving} onClick={save} className="btn-gold text-sm disabled:opacity-50"><Save size={14} /> Save details</button>
          {admin && <button onClick={remove} className="ml-auto flex items-center gap-1 text-sm text-red-600"><Trash2 size={14} /> Delete</button>}
        </div>

        {!!messages.length && (
          <div className="space-y-1">
            {messages.map((m, i) => <p key={i} className="text-xs text-amber-800 bg-amber-50 rounded p-2 flex gap-1"><AlertTriangle size={12} className="shrink-0 mt-0.5" /> {m}</p>)}
          </div>
        )}

        <div className="border-t pt-4 space-y-2">
          <h3 className="text-sm font-semibold text-empire-navy">Payment record</h3>
          {doc.linkedKey ? (
            <div className="bg-green-50 rounded p-3 text-sm space-y-1">
              <div className="flex items-center gap-1 text-green-800 font-medium"><CheckCircle2 size={14} /> Linked to {doc.linkedKey} ({doc.linked?.title || doc.linkedSheet})</div>
              {doc.linked && <div className="text-xs text-gray-700">{fmtDate(doc.linked.date)} · {doc.linked.party} · {fmtMoney(doc.linked.amount)} · ref {doc.linked.reference || 'blank'}</div>}
              {doc.filled && <div className="text-xs text-gray-600">Filled in on the record: {doc.filled}</div>}
              <button onClick={unlink} className="flex items-center gap-1 text-xs text-gray-600 underline"><Unlink size={12} /> Unlink</button>
            </div>
          ) : (
            <>
              <label className="flex items-center gap-2 text-xs text-gray-600">
                <input type="checkbox" checked={fill} onChange={(e) => setFill(e.target.checked)} />
                Fill in the record&apos;s transaction ID and date if they are blank
              </label>
              {isLoading && <p className="text-xs text-gray-500">Looking for matching payments…</p>}
              {!isLoading && !suggestions?.length && (
                <p className="text-xs text-gray-500">No payment record matches yet. Check the amount, date, payer and whether it is money in or out, then save; or record the payment first.</p>
              )}
              {!isLoading && recordHref(doc) && (
                <button type="button" onClick={async () => {
                  if (dirty) return toast.error('Save your changes first')
                  let href = recordHref(doc)!
                  // solar: the payer's open sale and the payment type (full payment, deposit + VAT, VAT, deposit, instalment) are filled in too
                  if (doc.business === 'SOLAR') {
                    try {
                      const pf = await newPaymentFor(doc.id)
                      href = `/staff/sheet/?s=Payments&new=1&paydoc=${doc.id}&pf=${encodeURIComponent(JSON.stringify(pf))}`
                    } catch { /* the document's own details only */ }
                  }
                  window.location.href = href
                }}
                  className="flex items-center gap-1 text-xs text-empire-navy underline text-left">
                  <PlusCircle size={12} /> {suggestions?.length ? 'None of these: record this payment' : 'Record this payment'} (its details are filled in and this document is linked when you save)
                </button>
              )}
              {suggestions?.map((r) => (
                <div key={r.sheet + r.key} className="border rounded p-3 text-sm flex items-start gap-3">
                  <div className="flex-1 min-w-0">
                    <div className="font-medium text-empire-navy">{r.key} · {r.kind}</div>
                    <div className="text-xs text-gray-600">{fmtDate(r.date) || 'no date'} · {r.party || '—'} · {fmtMoney(r.amount)} · ref {r.reference || 'blank'}</div>
                    {r.why && <div className="text-xs text-gray-500 mt-0.5">{r.why}</div>}
                    {r.linkedToDoc && <div className="text-xs text-amber-700">Already has document #{r.linkedToDoc}</div>}
                  </div>
                  <button disabled={!!r.linkedToDoc} onClick={() => link(r)} className="flex items-center gap-1 text-xs bg-empire-navy text-white rounded px-2 py-1 disabled:opacity-40">
                    <Link2 size={12} /> Link
                  </button>
                </div>
              ))}
            </>
          )}
        </div>
      </div>
    </div>
  )
}
