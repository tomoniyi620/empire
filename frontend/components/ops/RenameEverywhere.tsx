'use client'
import { useEffect, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { errorMessage } from '@/lib/ops'
import { getAuthUser, isAdmin } from '@/lib/auth'

type Result = {
  from: string; to: string; applied: boolean
  records: { sheet: string; title: string; key: string; column: string; label: string }[]
  bySheet: Record<string, number>; logins: string[]
  portalForms: number; messages: number; documents: number; paymentDocs: number; newNameAlreadyUsed: number
}

const rename = (from: string, to: string, apply: boolean) =>
  api.post<Result>('/ops/rename', { from, to, apply }).then((r) => r.data)

/**
 * Admins: change a person's name everywhere at once. Names link the records (a sale's customer, a work order's
 * technician, a portal login), so the name is changed in every tab of both businesses and on the portal logins,
 * forms, messages and documents. Preview first; nothing changes until "Rename everywhere" is pressed.
 */
export default function RenameEverywhere() {
  const qc = useQueryClient()
  const [admin, setAdmin] = useState(false)
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [preview, setPreview] = useState<Result | null>(null)
  const [busy, setBusy] = useState(false)
  useEffect(() => setAdmin(isAdmin(getAuthUser())), [])
  useEffect(() => setPreview(null), [from, to])
  if (!admin) return null

  async function run(apply: boolean) {
    setBusy(true)
    try {
      const r = await rename(from, to, apply)
      if (apply) {
        toast.success(`Renamed to ${r.to} in ${r.records.length} records${r.logins.length ? ` and ${r.logins.length} login${r.logins.length === 1 ? '' : 's'}` : ''}`)
        setPreview(null); setFrom(''); setTo('')
        qc.invalidateQueries()
      } else setPreview(r)
    } catch (e) {
      toast.error(errorMessage(e, 'Could not rename'))
    } finally {
      setBusy(false)
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold'
  const total = preview ? preview.records.length + preview.logins.length + preview.portalForms + preview.messages + preview.documents + preview.paymentDocs : 0
  return (
    <section className="mt-6">
      <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Rename a person everywhere</h2>
      <div className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
        <p className="text-xs text-gray-600">
          Names link the records: a sale&apos;s customer, a work order&apos;s technician, a portal login. This changes a name in every tab of
          Solar and Automobile, on portal logins, forms, messages and payment documents. Usernames and passwords stay the same.
          Preview first: nothing changes until you press Rename everywhere.
        </p>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <label className="block"><span className="block text-xs font-medium text-gray-700 mb-1">Current name (exactly as it is now)</span>
            <input value={from} onChange={(e) => setFrom(e.target.value)} className={field} placeholder="e.g. Omotoye Omoniyi" />
          </label>
          <label className="block"><span className="block text-xs font-medium text-gray-700 mb-1">New name</span>
            <input value={to} onChange={(e) => setTo(e.target.value)} className={field} />
          </label>
        </div>
        <button type="button" disabled={busy || !from.trim() || !to.trim()} onClick={() => run(false)}
          className="w-full border border-empire-navy text-empire-navy rounded-md py-2 text-sm font-semibold disabled:opacity-50">
          {busy && !preview ? 'Looking…' : 'Preview the changes'}
        </button>
        {preview && (
          <div className="space-y-2 text-sm">
            {total === 0 ? (
              <p className="text-amber-700">Nothing is named &quot;{preview.from}&quot;. Check the spelling.</p>
            ) : (
              <>
                <p className="font-medium text-empire-navy">&quot;{preview.from}&quot; → &quot;{preview.to}&quot; in:</p>
                <ul className="text-xs text-gray-700 list-disc pl-5 space-y-0.5">
                  {Object.entries(preview.bySheet).map(([t, n]) => <li key={t}>{t}: {n} record{n === 1 ? '' : 's'}</li>)}
                  {preview.logins.length > 0 && <li>Portal logins: {preview.logins.join(', ')}</li>}
                  {preview.portalForms > 0 && <li>Portal forms: {preview.portalForms}</li>}
                  {preview.messages > 0 && <li>Portal messages: {preview.messages}</li>}
                  {preview.documents > 0 && <li>Portal documents: {preview.documents}</li>}
                  {preview.paymentDocs > 0 && <li>Payment documents: {preview.paymentDocs}</li>}
                </ul>
                <details className="text-xs text-gray-600">
                  <summary className="cursor-pointer">Every record ({preview.records.length})</summary>
                  <ul className="mt-1 space-y-0.5">
                    {preview.records.map((r, i) => <li key={i}>{r.title} {r.key}: {r.label}</li>)}
                  </ul>
                </details>
                {preview.newNameAlreadyUsed > 0 && (
                  <p className="text-xs text-red-700 font-semibold">
                    &quot;{preview.to}&quot; is already used in {preview.newNameAlreadyUsed} place{preview.newNameAlreadyUsed === 1 ? '' : 's'}. Renaming joins the two into one
                    person. Only do this if they are the same person.
                  </p>
                )}
                <button type="button" disabled={busy} onClick={() => {
                  if (!window.confirm(`Rename "${preview.from}" to "${preview.to}" everywhere listed? This is recorded in the audit log.`)) return
                  run(true)
                }} className="btn-gold w-full">{busy ? 'Renaming…' : 'Rename everywhere'}</button>
              </>
            )}
          </div>
        )}
      </div>
    </section>
  )
}
