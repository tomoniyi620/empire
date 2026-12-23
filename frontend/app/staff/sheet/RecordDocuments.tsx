'use client'
import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { FileText, Paperclip, Trash2, Upload, X } from 'lucide-react'
import toast from 'react-hot-toast'
import { deleteRecordDoc, listRecordDocs, openRecordDoc, uploadRecordDoc } from '@/lib/recordDocs'
import { errorMessage } from '@/lib/ops'
import { confirmDelete } from '@/lib/confirm'

/* Documents on a Legal or HR record: contracts, licences, permits, certificates, letters. Several per record.
   Saved record: each file is uploaded at once. New record: the files are kept and uploaded right after saving. */

const ACCEPT = '.pdf,.jpg,.jpeg,.png,.webp,.heic,.doc,.docx,.xls,.xlsx,.txt,image/*,application/pdf'
const MAX = 10 * 1024 * 1024

const kb = (n: number) => (n >= 1024 * 1024 ? `${(n / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(n / 1024))} KB`)

/** Upload files kept on a new record once it has been saved; returns how many went up and which failed. */
export async function uploadPendingDocs(files: File[], sheet: string, key: string) {
  const failed: string[] = []
  for (const f of files) {
    try { await uploadRecordDoc(f, sheet, key) } catch (err) { failed.push(`${f.name} (${errorMessage(err, 'upload failed')})`) }
  }
  return { sent: files.length - failed.length, failed }
}

export default function RecordDocuments({ sheet, rowKey, editable, pending, onPending }: {
  sheet: string
  /** null for a new record */
  rowKey: string | null
  editable: boolean
  pending: File[]
  onPending: (f: File[]) => void
}) {
  const qc = useQueryClient()
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const q = useQuery({
    queryKey: ['record-docs', sheet, rowKey || ''],
    queryFn: () => listRecordDocs(sheet, rowKey || '__new__'),
    retry: false,
    staleTime: 30_000,
  })
  if (q.isLoading || q.isError || !q.data) return null
  const docs = rowKey ? q.data.docs : []
  const canAdd = editable && q.data.canUpload

  async function chosen(list: FileList | null) {
    const files = Array.from(list || [])
    if (input.current) input.current.value = ''
    const big = files.filter((f) => f.size > MAX)
    if (big.length) toast.error(`Over 10 MB, not added: ${big.map((f) => f.name).join(', ')}`)
    const ok = files.filter((f) => f.size <= MAX)
    if (!ok.length) return
    if (!rowKey) { onPending([...pending, ...ok]); return }
    setBusy(true)
    const out = await uploadPendingDocs(ok, sheet, rowKey)
    setBusy(false)
    if (out.sent) toast.success(out.sent === 1 ? 'Document added' : `${out.sent} documents added`)
    if (out.failed.length) toast.error(`Not added: ${out.failed.join('; ')}`, { duration: 8000 })
    qc.invalidateQueries({ queryKey: ['record-docs', sheet, rowKey] })
  }

  async function remove(id: number, name: string) {
    if (!(await confirmDelete(`Remove ${name} from this record?`, { yes: 'Remove' }))) return
    try {
      await deleteRecordDoc(id)
      toast.success('Document removed')
      qc.invalidateQueries({ queryKey: ['record-docs', sheet, rowKey] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not remove the document'))
    }
  }

  async function open(d: (typeof docs)[number]) {
    try { await openRecordDoc(d) } catch (err) { toast.error(errorMessage(err, 'Could not open the document')) }
  }

  return (
    <div className="bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm">
      <div className="flex items-center justify-between gap-2">
        <span className="flex items-center gap-2 text-empire-navy font-medium">
          <Paperclip size={15} /> Documents{docs.length + pending.length ? ` (${docs.length + pending.length})` : ''}
        </span>
        {canAdd && (
          <button type="button" onClick={() => input.current?.click()} disabled={busy}
            className="flex items-center gap-1.5 text-xs font-medium text-empire-gold-dark border border-empire-gold/60 rounded px-2 py-1 disabled:opacity-50">
            <Upload size={13} /> {busy ? 'Uploading…' : 'Add documents'}
          </button>
        )}
        <input ref={input} type="file" accept={ACCEPT} multiple className="hidden" onChange={(e) => chosen(e.target.files)} />
      </div>

      {docs.length === 0 && pending.length === 0 && (
        <p className="text-xs text-gray-500 mt-1.5">
          {canAdd ? 'Attach the contract, licence, certificate, letter or receipt: PDF, photo, Word or Excel, up to 10 MB each.' : 'No documents yet.'}
        </p>
      )}

      {(docs.length > 0 || pending.length > 0) && (
        <ul className="mt-2 divide-y divide-gray-100">
          {docs.map((d) => (
            <li key={d.id} className="flex items-center gap-2 py-1.5">
              <FileText size={15} className="text-gray-400 shrink-0" />
              <button type="button" onClick={() => open(d)} className="flex-1 min-w-0 text-left">
                <span className="block truncate text-empire-navy underline decoration-gray-300">{d.fileName}</span>
                <span className="block text-[11px] text-gray-500">{kb(d.size)} · {d.uploadedBy} · {(d.uploadedAt || '').slice(0, 10)}</span>
              </button>
              {canAdd && (
                <button type="button" onClick={() => remove(d.id, d.fileName)} aria-label={`Remove ${d.fileName}`} className="p-1 text-gray-400 hover:text-red-600">
                  <Trash2 size={14} />
                </button>
              )}
            </li>
          ))}
          {pending.map((f, i) => (
            <li key={`p${i}`} className="flex items-center gap-2 py-1.5">
              <FileText size={15} className="text-gray-400 shrink-0" />
              <span className="flex-1 min-w-0">
                <span className="block truncate">{f.name}</span>
                <span className="block text-[11px] text-amber-700">{kb(f.size)} · uploads when you save</span>
              </span>
              <button type="button" onClick={() => onPending(pending.filter((_, j) => j !== i))} aria-label={`Remove ${f.name}`} className="p-1 text-gray-400 hover:text-red-600">
                <X size={14} />
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
