'use client'
import { useRef, useState } from 'react'
import toast from 'react-hot-toast'
import { Camera, FileText, Paperclip, Trash2 } from 'lucide-react'
import ClearDate from '@/components/ClearDate'
import { errorMessage } from '@/lib/ops'
import { markPasswordChanged } from '@/lib/auth'
import { changePassword, deleteDoc, openDoc, uploadDoc, STATUS_LABEL, STATUS_TONE, type PortalDoc, type Submission } from '@/lib/portal'
import { confirmDelete } from '@/lib/confirm'

/* Small building blocks shared by every portal form */

export const inputCls =
  'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold disabled:bg-gray-50 disabled:text-gray-600'

export function Section({ title, hint, children }: { title: string; hint?: string; children: React.ReactNode }) {
  return (
    <section className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
      <div>
        <h2 className="text-sm font-semibold text-empire-navy">{title}</h2>
        {hint && <p className="text-[11px] text-gray-500 mt-0.5">{hint}</p>}
      </div>
      {children}
    </section>
  )
}

type FieldProps = {
  label: string
  name: string
  values: Record<string, any>
  set: (k: string, v: any) => void
  disabled?: boolean
  required?: boolean
  type?: 'text' | 'tel' | 'email' | 'date' | 'number' | 'textarea'
  options?: string[]
  placeholder?: string
  hint?: string
}

export function Field({ label, name, values, set, disabled, required, type = 'text', options, placeholder, hint }: FieldProps) {
  const v = values[name] ?? ''
  return (
    <label className="block">
      <span className="block text-xs font-medium text-gray-700 mb-1">{label}{required && <span className="text-red-500"> *</span>}</span>
      {options ? (
        <select value={v} onChange={(e) => set(name, e.target.value)} disabled={disabled} className={inputCls}>
          <option value="">—</option>
          {options.map((o) => <option key={o} value={o}>{o}</option>)}
        </select>
      ) : type === 'textarea' ? (
        <textarea rows={2} value={v} onChange={(e) => set(name, e.target.value)} disabled={disabled} className={inputCls} placeholder={placeholder} />
      ) : type === 'date' ? (
        <span className="flex items-stretch gap-1">
          <input type="date" value={v} onChange={(e) => set(name, e.target.value)} disabled={disabled} className={inputCls} />
          {!required && <ClearDate value={v} onClear={() => set(name, '')} disabled={disabled} />}
        </span>
      ) : (
        <input type={type === 'number' ? 'text' : type} inputMode={type === 'number' ? 'decimal' : type === 'tel' ? 'tel' : undefined}
          value={v} onChange={(e) => set(name, e.target.value)} disabled={disabled} className={inputCls} placeholder={placeholder} />
      )}
      {hint && <span className="block text-[11px] text-gray-500 mt-1">{hint}</span>}
    </label>
  )
}

export function Check({ label, name, values, set, disabled }: { label: React.ReactNode; name: string; values: Record<string, any>; set: (k: string, v: any) => void; disabled?: boolean }) {
  return (
    <label className="flex items-start gap-2 text-sm text-gray-700">
      <input type="checkbox" checked={values[name] === true || values[name] === 'true'} disabled={disabled}
        onChange={(e) => set(name, e.target.checked)} className="mt-0.5 w-4 h-4 accent-empire-gold shrink-0" />
      <span>{label}</span>
    </label>
  )
}

export function StatusBanner({ sub }: { sub?: Submission | null }) {
  if (!sub) return null
  return (
    <div className={`rounded-md border p-3 text-sm ${STATUS_TONE[sub.status]}`}>
      <div className="font-medium">{sub.type === 'FEEDBACK' ? 'Feedback received' : sub.type === 'ISSUE_REPORT' && sub.status === 'APPROVED' ? 'Empire is handling this' : STATUS_LABEL[sub.status]}</div>
      {sub.type === 'ISSUE_REPORT' && sub.resultNote && <div className="mt-1 text-xs">{sub.resultNote.replace('Logged as warranty claim', 'Reference:').replace(/^Acknowledged; follow it up on warranty claim/, 'Reference:')}</div>}
      {sub.status === 'REJECTED' && sub.reviewNote && <div className="mt-1">Empire says: {sub.reviewNote}</div>}
      {sub.status === 'DRAFT' && sub.reviewNote && <div className="mt-1">{sub.reviewNote}<div className="text-xs">Correct it and submit it again.</div></div>}
      {sub.status === 'APPROVED' && sub.type !== 'ISSUE_REPORT' && <div className="mt-1 text-xs">{sub.type === 'FEEDBACK' ? 'Received' : 'Approved'}{sub.reviewedAt ? ` on ${sub.reviewedAt.slice(0, 10)}` : ''}. Thank you.</div>}
      {sub.status === 'SUBMITTED' && <div className="mt-1 text-xs">Empire will review it and let you know.</div>}
    </div>
  )
}

/** Upload one kind of document; shows what is already uploaded. */
export function DocUpload({
  docType, label, docs, onChange, submissionId, disabled, required, accept = 'application/pdf,image/*', camera = false,
}: {
  docType: string; label: string; docs: PortalDoc[]; onChange: () => void; submissionId?: number | null; disabled?: boolean; required?: boolean; accept?: string
  /** Also a Take photo button: opens the camera on a phone or tablet (Upload still picks saved pictures). */
  camera?: boolean
}) {
  const ref = useRef<HTMLInputElement>(null)
  const cam = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const mine = docs.filter((d) => d.docType === docType)

  async function pick(e: React.ChangeEvent<HTMLInputElement>) {
    const files = Array.from(e.target.files || [])
    e.target.value = ''
    if (!files.length) return
    setBusy(true)
    try {
      for (const f of files) {
        if (f.size > 10 * 1024 * 1024) { toast.error(`${f.name} is larger than 10 MB`); continue }
        await uploadDoc(f, docType, submissionId)
      }
      toast.success('Uploaded')
      onChange()
    } catch (err) {
      toast.error(errorMessage(err, 'Upload failed'))
    } finally {
      setBusy(false)
    }
  }

  async function remove(id: number) {
    if (!(await confirmDelete('Remove this file?', { yes: 'Remove' }))) return
    try { await deleteDoc(id); onChange() } catch (err) { toast.error(errorMessage(err, 'Could not remove')) }
  }

  return (
    <div className="border border-gray-200 rounded-md p-2.5">
      <div className="flex items-center justify-between gap-2">
        <span className="text-xs font-medium text-gray-700">
          {label}{required && <span className="text-red-500"> *</span>}
          {mine.length > 0 && <span className="ml-1 text-green-700">✓</span>}
        </span>
        {!disabled && (
          <span className="flex items-center gap-1.5">
            {camera && (
              <>
                <button type="button" onClick={() => cam.current?.click()} disabled={busy}
                  className="flex items-center gap-1 text-xs border border-gray-300 rounded px-2 py-1 bg-white">
                  <Camera size={13} /> Take photo
                </button>
                <input ref={cam} type="file" accept="image/*" capture="environment" className="hidden" onChange={pick} />
              </>
            )}
            <button type="button" onClick={() => ref.current?.click()} disabled={busy}
              className="flex items-center gap-1 text-xs border border-gray-300 rounded px-2 py-1 bg-white">
              <Paperclip size={13} /> {busy ? 'Uploading…' : mine.length ? 'Add more' : 'Upload'}
            </button>
            <input ref={ref} type="file" accept={accept} multiple className="hidden" onChange={pick} />
          </span>
        )}
      </div>
      {mine.length > 0 && (
        <ul className="mt-2 space-y-1">
          {mine.map((d) => (
            <li key={d.id} className="flex items-center justify-between gap-2 text-xs">
              <button type="button" onClick={() => openDoc(d.id).catch(() => toast.error('Could not open'))}
                className="flex items-center gap-1 text-empire-navy underline truncate">
                <FileText size={13} /> {d.fileName}
              </button>
              {!disabled && (
                <button type="button" onClick={() => remove(d.id)} aria-label="Remove" className="text-gray-400"><Trash2 size={13} /></button>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

/** Save draft / Send buttons, fixed at the bottom of the screen. */
export function FormActions({ locked, saving, onSave, onSubmit, submitLabel = 'Send to Empire' }: {
  locked: boolean; saving: boolean; onSave?: () => void; onSubmit: () => void; submitLabel?: string
}) {
  if (locked) return null
  return (
    <div className="sticky bottom-0 -mx-3 px-3 py-3 bg-empire-cream/95 border-t border-gray-200 flex gap-2"
      style={{ paddingBottom: 'calc(0.75rem + env(safe-area-inset-bottom))' }}>
      {onSave && (
        <button type="button" onClick={onSave} disabled={saving} className="flex-1 border border-gray-300 bg-white rounded-md py-2.5 text-sm">
          Save draft
        </button>
      )}
      <button type="button" onClick={onSubmit} disabled={saving} className="flex-1 btn-gold py-2.5 text-sm">
        {saving ? 'Sending…' : submitLabel}
      </button>
    </div>
  )
}

/** needCurrent false: the first password after a temporary one (not asked again; they are signed in with it or the link). */
export function ChoosePassword({ onDone, needCurrent = true }: { onDone: () => void; needCurrent?: boolean }) {
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [again, setAgain] = useState('')
  const [busy, setBusy] = useState(false)

  async function save(e: React.FormEvent) {
    e.preventDefault()
    if (next !== again) { toast.error('The new passwords do not match'); return }
    setBusy(true)
    try {
      await changePassword(current, next)
      markPasswordChanged()
      toast.success('Password changed')
      onDone()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not change password'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={save} className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
      <h1 className="font-heading text-lg font-semibold text-empire-navy">Choose your password</h1>
      <p className="text-sm text-gray-600">
        {needCurrent ? 'Replace your current password.' : 'Welcome! Choose your own password to use from now on.'} Use at least 8 characters with letters and numbers.
      </p>
      {needCurrent && (
        <input type="password" autoComplete="current-password" placeholder="Current password" value={current} onChange={(e) => setCurrent(e.target.value)} className={inputCls} required />
      )}
      <input type="password" autoComplete="new-password" placeholder="New password" value={next} onChange={(e) => setNext(e.target.value)} className={inputCls} required />
      <input type="password" autoComplete="new-password" placeholder="New password again" value={again} onChange={(e) => setAgain(e.target.value)} className={inputCls} required />
      <button type="submit" disabled={busy} className="btn-gold w-full">{busy ? 'Saving…' : 'Save password'}</button>
    </form>
  )
}
