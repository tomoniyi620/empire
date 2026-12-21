'use client'
import { useMemo, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Download, Plus, Search } from 'lucide-react'
import toast from 'react-hot-toast'
import {
  downloadCsv, errorMessage, fmtValue, getRows, idKey, statusTone,
  type OpsColumn, type OpsMeta, type OpsRow,
} from '@/lib/ops'
import RecordForm from '@/app/staff/sheet/RecordForm'
import { cn } from '@/lib/utils'

/**
 * One app tab as a table in the admin site (Automobile, Company performance). Click a row to see every
 * column and change it; calculated (grey) columns are worked out by the server, as in the workbook.
 */
export default function OpsSheetTable({ meta, sheetName, columns, note }: {
  meta: OpsMeta
  sheetName: string
  /** Column keys to show in the table (the form shows them all). */
  columns?: string[]
  note?: string
}) {
  const qc = useQueryClient()
  const sheet = meta.sheets.find((s) => s.name === sheetName)
  const { data: rows, isLoading, isError, error } = useQuery({
    queryKey: ['ops-rows', sheetName],
    queryFn: () => getRows(sheetName),
    enabled: !!sheet,
  })
  const [q, setQ] = useState('')
  const [editing, setEditing] = useState<OpsRow | 'new' | null>(null)

  const cols = useMemo<OpsColumn[]>(() => {
    if (!sheet) return []
    const byKey = new Map(sheet.columns.map((c): [string, OpsColumn] => [c.key, c]))
    const keys = columns?.filter((k) => byKey.has(k)) ?? sheet.columns.filter((c) => !c.hidden).slice(0, 8).map((c) => c.key)
    return keys.map((k) => byKey.get(k)!)
  }, [sheet, columns])

  const filtered = useMemo(() => {
    const needle = q.trim().toLowerCase()
    const list = needle
      ? (rows || []).filter((r) => Object.values(r).some((v) => v !== null && String(v).toLowerCase().includes(needle)))
      : rows || []
    return [...list].reverse() // newest first
  }, [rows, q])

  if (!sheet) return <p className="text-sm text-gray-500">This tab is not available.</p>
  const idk = idKey(sheet)
  const right = (c: OpsColumn) => c.type === 'money' || c.type === 'number' || c.type === 'percent'

  async function exportCsv() {
    try { await downloadCsv(sheetName) } catch (e) { toast.error(errorMessage(e, 'Download failed')) }
  }

  return (
    <div className="bg-white rounded-xl border border-gray-100 shadow-sm">
      <div className="flex flex-wrap items-center gap-2 justify-between px-4 py-3 border-b border-gray-100">
        <div>
          <h2 className="font-heading font-semibold text-empire-navy">{sheet.title}</h2>
          <p className="text-xs text-gray-500">{filtered.length} {filtered.length === 1 ? 'row' : 'rows'}{note ? ` · ${note}` : ''}</p>
        </div>
        <div className="flex items-center gap-2">
          <div className="relative">
            <Search size={14} className="absolute left-2.5 top-1/2 -translate-y-1/2 text-gray-400" />
            <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search"
              className="w-44 border border-gray-200 rounded-md pl-8 pr-2 py-1.5 text-sm focus:outline-none focus:border-empire-gold" />
          </div>
          <button onClick={exportCsv} className="flex items-center gap-1 text-xs text-gray-600 border border-gray-200 rounded-md px-2.5 py-1.5 hover:bg-gray-50">
            <Download size={14} /> Excel
          </button>
          {sheet.canEdit && (
            <button onClick={() => setEditing('new')}
              className="flex items-center gap-1 text-xs font-semibold bg-empire-gold text-empire-navy rounded-md px-3 py-1.5 hover:bg-empire-gold-light">
              <Plus size={14} /> Add
            </button>
          )}
        </div>
      </div>

      {isLoading && <p className="px-4 py-6 text-sm text-gray-500">Loading rows…</p>}
      {isError && <p className="px-4 py-6 text-sm text-red-600">{errorMessage(error, 'Could not load this tab')}</p>}
      {!isLoading && !isError && filtered.length === 0 && (
        <p className="px-4 py-6 text-sm text-gray-500">{q ? 'Nothing matches your search.' : 'No rows yet.'}</p>
      )}
      {filtered.length > 0 && (
        <div className="overflow-x-auto">
          <table className="min-w-full text-sm">
            <thead className="bg-empire-cream text-gray-600 text-xs">
              <tr>
                {cols.map((c) => (
                  <th key={c.key} className={cn('px-3 py-2 font-medium whitespace-nowrap', right(c) ? 'text-right' : 'text-left')}>
                    {c.label.replace(' (₦)', '')}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-100">
              {filtered.map((r) => (
                <tr key={r._key} onClick={() => setEditing(r)} className="cursor-pointer hover:bg-gray-50">
                  {cols.map((c) => {
                    const v = r[c.key]
                    const isStatus = c.key === 'status' && v
                    return (
                      <td key={c.key} className={cn('px-3 py-2 whitespace-nowrap', right(c) ? 'text-right tabular-nums' : 'text-left',
                        c.key === idk && 'font-mono text-xs text-gray-600', right(c) && Number(v) < 0 && 'text-red-600')}>
                        {isStatus
                          ? <span className={cn('text-[11px] border rounded-full px-2 py-0.5', statusTone(String(v)))}>{String(v)}</span>
                          : <span className="block max-w-[18rem] truncate">{fmtValue(c, v)}</span>}
                      </td>
                    )
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {editing && (
        <RecordForm
          meta={meta}
          sheet={sheet}
          row={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={() => {
            qc.invalidateQueries({ queryKey: ['ops-rows'] })
            qc.invalidateQueries({ queryKey: ['ops-report'] })
            setEditing(null)
          }}
        />
      )}
    </div>
  )
}
