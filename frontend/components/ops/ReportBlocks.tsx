'use client'
import { useMemo, useState } from 'react'
import { ArrowDown, ArrowUp, ArrowUpDown, Search } from 'lucide-react'
import { cn } from '@/lib/utils'
import { fmtReport, type ReportBlock, type ReportColType } from '@/lib/ops'

/* Draws a server-built report (key figures and tables), shared by the staff app and the admin site. */

const STATUS_STYLE: Record<string, string> = {
  OVERDUE: 'bg-red-50 text-red-700', Default: 'bg-red-50 text-red-700', 'Loss-making': 'bg-red-50 text-red-700',
  'Past Due': 'bg-amber-50 text-amber-800', Upcoming: 'bg-gray-100 text-gray-700',
  Paid: 'bg-green-50 text-green-700', Settled: 'bg-green-50 text-green-700', Current: 'bg-green-50 text-green-700', OK: 'bg-green-50 text-green-700',
  Output: 'bg-blue-50 text-blue-700', Input: 'bg-amber-50 text-amber-800',
  Overdue: 'bg-red-50 text-red-700', 'Paid Off': 'bg-green-50 text-green-700', Due: 'bg-amber-50 text-amber-800',
  'Nil / Credit': 'bg-gray-100 text-gray-700', Nil: 'bg-gray-100 text-gray-700', 'Year in progress': 'bg-blue-50 text-blue-700', 'No sale price yet': 'bg-amber-50 text-amber-800',
  Recovered: 'bg-green-50 text-green-700', Behind: 'bg-red-50 text-red-700',
  Active: 'bg-green-50 text-green-700', 'No login': 'bg-red-50 text-red-700', 'Never signed in': 'bg-amber-50 text-amber-800',
  'Setup not finished': 'bg-amber-50 text-amber-800', Inactive: 'bg-gray-100 text-gray-700',
  Watched: 'bg-green-50 text-green-700', 'All watched': 'bg-green-50 text-green-700', Started: 'bg-amber-50 text-amber-800',
  'In progress': 'bg-amber-50 text-amber-800', 'Not started': 'bg-red-50 text-red-700',
  'Not yet': 'bg-amber-50 text-amber-800', Yes: 'bg-green-50 text-green-700', Expired: 'bg-amber-50 text-amber-800', Rejected: 'bg-red-50 text-red-700',
  Open: 'bg-amber-50 text-amber-800', Done: 'bg-green-50 text-green-700', New: 'bg-blue-50 text-blue-700',
  Owed: 'bg-amber-50 text-amber-800', 'Part paid': 'bg-amber-50 text-amber-800', Overpaid: 'bg-red-50 text-red-700',
  Act: 'bg-red-50 text-red-700', Focus: 'bg-green-50 text-green-700', Watch: 'bg-amber-50 text-amber-800', Info: 'bg-gray-100 text-gray-700',
}

function Cell({ type, v, bold }: { type: ReportColType; v: any; bold?: boolean }) {
  const text = fmtReport(type, v)
  if (type === 'status' && text) {
    return <span className={cn('inline-block rounded px-1.5 py-0.5 text-[11px] font-medium', STATUS_STYLE[text] || 'bg-gray-100 text-gray-700')}>{text}</span>
  }
  const neg = (type === 'money' || type === 'percent') && Number(v) < 0
  return <span className={cn(neg && 'text-red-600', bold && 'font-semibold')}>{text}</span>
}

export function Block({ block }: { block: ReportBlock }) {
  if (block.type === 'kv') return <KvBlock block={block} />
  return <TableBlock block={block} />
}

function KvBlock({ block }: { block: Extract<ReportBlock, { type: 'kv' }> }) {
    return (
      <section className="bg-white rounded-lg border border-gray-100 p-3 break-inside-avoid">
        {block.title && <h2 className="text-xs font-semibold uppercase tracking-wide text-empire-navy mb-2">{block.title}</h2>}
        <dl className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-x-4 gap-y-2">
          {block.items.map((it) => it.type === 'note' ? (
            <p key={it.label} className="col-span-full text-[11px] text-gray-600">{it.label}{it.value ? `: ${it.value}` : ''}</p>
          ) : (
            <div key={it.label} className="min-w-0">
              <dt className="text-[11px] text-gray-500">{it.label}</dt>
              <dd className="text-sm font-semibold text-empire-navy break-words"><Cell type={it.type} v={it.value} /></dd>
            </div>
          ))}
        </dl>
      </section>
    )
}

const NUMERIC = (t: ReportColType) => t === 'money' || t === 'number' || t === 'percent'

function TableBlock({ block }: { block: Extract<ReportBlock, { type: 'table' }> }) {
  const { columns, rows: allRows, total } = block
  const right = NUMERIC
  // tables with section headings keep their order; the rest sort on a tap of a column heading
  const sortable = allRows.length > 1 && !allRows.some((r) => r._heading)
  const [sort, setSort] = useState<{ key: string; dir: 1 | -1 } | null>(null)
  const [q, setQ] = useState('')
  const rows = useMemo(() => {
    let out = allRows
    const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean)
    if (words.length) out = out.filter((r) => {
      const hay = columns.map((c) => String(r[c.key] ?? '')).join(' ').toLowerCase()
      return words.every((w) => hay.includes(w))
    })
    if (sort) {
      const col = columns.find((c) => c.key === sort.key)
      const num = col && NUMERIC(col.type)
      out = [...out].sort((a, b) => {
        const x = a[sort.key], y = b[sort.key]
        const ex = x === null || x === undefined || x === '', ey = y === null || y === undefined || y === ''
        if (ex !== ey) return ex ? 1 : -1 // blanks always last
        if (num) return (Number(x) - Number(y)) * sort.dir
        return String(x).localeCompare(String(y), undefined, { numeric: true, sensitivity: 'base' }) * sort.dir
      })
    }
    return out
  }, [allRows, columns, q, sort])
  function tap(key: string, type: ReportColType) {
    if (!sortable) return
    setSort((s) => s && s.key === key ? (s.dir === (NUMERIC(type) ? -1 : 1) ? { key, dir: (s.dir * -1) as 1 | -1 } : null)
      : { key, dir: NUMERIC(type) || type === 'date' ? -1 : 1 })
  }
  return (
    <section className="bg-white rounded-lg border border-gray-100">
      <h2 className="text-xs font-semibold uppercase tracking-wide text-empire-navy px-3 pt-3 pb-2">
        {block.title} <span className="text-gray-400 normal-case font-normal">· {q ? `${rows.length} of ${allRows.length}` : rows.length} {allRows.length === 1 ? 'row' : 'rows'}</span>
      </h2>
      {allRows.length > 12 && (
        <label className="mx-3 mb-2 flex items-center gap-2 border border-gray-200 rounded-md px-2 py-1.5 print:hidden" data-html2canvas-ignore>
          <Search size={14} className="text-gray-400 shrink-0" />
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search this table" className="flex-1 min-w-0 text-sm outline-none bg-transparent" />
        </label>
      )}
      {block.note && <p className="px-3 pb-2 text-[11px] text-gray-500">{block.note}</p>}
      {rows.length === 0 ? (
        <p className="px-3 pb-3 text-sm text-gray-500">{q ? 'Nothing matches your search.' : 'Nothing to show yet.'}</p>
      ) : (
        <div className="overflow-x-auto print:overflow-visible">
          <table className="min-w-full text-xs">
            <thead className="bg-empire-cream text-gray-600">
              <tr>
                {columns.map((c, ci) => (
                  <th key={c.key} className={cn('px-2.5 py-2 font-medium whitespace-nowrap', right(c.type) ? 'text-right' : 'text-left',
                    ci === 0 && 'sticky left-0 bg-empire-cream')} aria-sort={sort?.key === c.key ? (sort.dir === 1 ? 'ascending' : 'descending') : undefined}>
                    {sortable ? (
                      <button type="button" onClick={() => tap(c.key, c.type)} className={cn('tap inline-flex items-center gap-1 hover:text-empire-navy', sort?.key === c.key && 'text-empire-navy font-semibold')}
                        title="Tap to sort">
                        {c.label}
                        {sort?.key === c.key ? (sort.dir === 1 ? <ArrowUp size={12} /> : <ArrowDown size={12} />) : <ArrowUpDown size={11} className="opacity-40 print:hidden" />}
                      </button>
                    ) : c.label}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-100">
              {rows.map((r, ri) => {
                if (r._heading) {
                  return <tr key={ri}><td colSpan={columns.length} className="px-2.5 pt-3 pb-1 font-semibold text-empire-navy">{r[columns[0].key]}</td></tr>
                }
                return (
                  <tr key={ri} className={cn(r._bold && 'bg-gray-50')}>
                    {columns.map((c, ci) => {
                      const t: ReportColType = ci > 0 && r._type ? r._type : c.type
                      return (
                        <td key={c.key} className={cn('px-2.5 py-1.5', t === 'longtext' ? 'whitespace-normal min-w-[16rem] max-w-xl' : 'whitespace-nowrap', right(t) ? 'text-right tabular-nums' : 'text-left',
                          ci === 0 && 'sticky left-0 bg-white font-medium text-empire-navy')}>
                          <Cell type={t} v={r[c.key]} bold={r._bold} />
                        </td>
                      )
                    })}
                  </tr>
                )
              })}
            </tbody>
            {total && (
              <tfoot className="border-t-2 border-empire-navy/20 bg-gray-50">
                <tr>
                  {columns.map((c, ci) => (
                    <td key={c.key} className={cn('px-2.5 py-2 whitespace-nowrap font-semibold', right(c.type) ? 'text-right tabular-nums' : 'text-left',
                      ci === 0 && 'sticky left-0 bg-gray-50')}>
                      {c.type === 'status' ? fmtReport('text', total[c.key]) : <Cell type={c.type} v={total[c.key]} />}
                    </td>
                  ))}
                </tr>
              </tfoot>
            )}
          </table>
        </div>
      )}
    </section>
  )
}
