'use client'
import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, Trash2 } from 'lucide-react'
import toast from 'react-hot-toast'
import { deleteTestAccount, errorMessage, getTestAccounts, previewTestAccount } from '@/lib/ops'
import { confirmDelete } from '@/lib/confirm'

/*
 * Pick a test account and delete it, with one press, together with everything linked to it:
 * its lead, quotes, sale, invoices, payments, work and purchase orders, stock, warranties, shutdown box ...
 * Only accounts marked "Test account" are listed, and only their rows are ever deleted.
 */
export default function DeleteTestDataPage() {
  const qc = useQueryClient()
  const accounts = useQuery({ queryKey: ['test-accounts'], queryFn: getTestAccounts })
  const [pick, setPick] = useState('')
  const [busy, setBusy] = useState(false)
  const chosen = accounts.data?.find((a) => a.sheet + '|' + a.key === pick)
  const preview = useQuery({
    queryKey: ['test-account-preview', pick],
    queryFn: () => previewTestAccount(chosen!.sheet, chosen!.key),
    enabled: !!chosen,
  })

  async function remove() {
    if (!chosen || !preview.data) return
    if (!(await confirmDelete(`Delete test account "${chosen.name}" and all ${preview.data.total} linked row(s), from its lead to its work and purchase orders? This cannot be undone.`, {}))) return
    setBusy(true)
    try {
      const r = await deleteTestAccount(chosen.sheet, chosen.key)
      toast.success(`Deleted ${r.name}: ${r.rowsDeleted} row(s)`)
      setPick('')
      qc.invalidateQueries({ queryKey: ['test-accounts'] })
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
      qc.invalidateQueries({ queryKey: ['ops-report'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not delete'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6 max-w-3xl">
      <div>
        <h1 className="font-heading text-2xl font-bold text-empire-navy flex items-center gap-2"><Trash2 className="text-empire-gold" /> Delete Test Data</h1>
        <p className="text-sm text-gray-500">Choose a test account to delete it together with everything linked to it, from its lead to its work and purchase orders.</p>
      </div>
      <div className="flex gap-3 bg-amber-50 border border-amber-200 text-amber-900 rounded-lg p-3 text-sm">
        <AlertTriangle size={18} className="shrink-0 mt-0.5" />
        <p>Only accounts marked <b>Test account</b> are listed. Real customers, suppliers, staff and their records are never touched. Deleting cannot be undone.</p>
      </div>

      {accounts.isLoading && <p className="text-sm text-gray-500">Loading test accounts…</p>}
      {accounts.error && <p className="text-sm text-red-600">{errorMessage(accounts.error, 'Could not load test accounts')}</p>}

      {accounts.data && (accounts.data.length === 0 ? (
        <p className="text-sm text-gray-500">There are no test accounts.</p>
      ) : (
        <section className="bg-white rounded-xl border border-gray-100 shadow-sm p-4 space-y-4">
          <label className="block text-sm font-medium text-gray-700">
            Test account
            <select value={pick} onChange={(e) => setPick(e.target.value)}
              className="mt-1 block w-full rounded-md border border-gray-300 px-3 py-2 text-sm">
              <option value="">Choose a test name…</option>
              {accounts.data.map((a) => (
                <option key={a.sheet + '|' + a.key} value={a.sheet + '|' + a.key}>{a.name} ({a.tab})</option>
              ))}
            </select>
          </label>

          {chosen && preview.isLoading && <p className="text-sm text-gray-500">Finding linked records…</p>}
          {chosen && preview.error && <p className="text-sm text-red-600">{errorMessage(preview.error, 'Could not find linked records')}</p>}
          {chosen && preview.data && (
            <>
              <div>
                <p className="text-sm font-medium text-empire-navy mb-2">{preview.data.total} row(s) will be deleted:</p>
                <ul className="divide-y divide-gray-100 border border-gray-100 rounded-md text-sm">
                  {preview.data.tabs.map((t) => (
                    <li key={t.sheet} className="px-3 py-2 flex gap-3">
                      <span className="w-48 shrink-0 font-medium">{t.tab} <span className="text-gray-500">({t.keys.length})</span></span>
                      <span className="text-gray-600 font-mono text-xs break-all">{t.keys.join(', ')}</span>
                    </li>
                  ))}
                </ul>
              </div>
              <button onClick={remove} disabled={busy}
                className="inline-flex items-center gap-2 rounded-md bg-red-600 px-4 py-2 text-sm font-semibold text-white hover:bg-red-700 disabled:opacity-50">
                <Trash2 size={16} /> {busy ? 'Deleting…' : `Delete ${chosen.name} and everything linked`}
              </button>
            </>
          )}
        </section>
      ))}
    </div>
  )
}
