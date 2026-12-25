'use client'
import { linkPayDoc } from '@/lib/paydocs'
import { Suspense, useEffect, useMemo, useState } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Download, Eye, Plus, Search } from 'lucide-react'
import toast from 'react-hot-toast'
import {
  getMeta, getRows, updateRow, downloadCsv, errorMessage, fmtValue, idKey, summaryKeys, titleKey, statusTone,
  type OpsColumn, type OpsRow,
} from '@/lib/ops'
import RecordForm from './RecordForm'
import NextStep, { nextSteps, type LinkBack, type Saved } from './NextStep'
import { useAppBase } from '@/lib/appBase'
import MileageImport from './MileageImport'
import PriceListImport from '@/components/ops/PriceListImport'

export default function SheetPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <SheetView />
    </Suspense>
  )
}

const STATUS_KEYS = ['status', 'payment_status', 'validity', 'line_status', 'warranty_status', 'receipt_status', 'visit_status', 'alert', 'check', 'deposit_status']

function SheetView() {
  const base = useAppBase()
  const params = useSearchParams()
  const name = params.get('s') || ''
  const parentFilter = params.get('parent') || ''
  const qc = useQueryClient()
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const sheet = meta?.sheets.find((s) => s.name === name)
  const { data: rows, isLoading, isError, error } = useQuery({
    queryKey: ['ops-rows', name],
    queryFn: () => getRows(name),
    enabled: !!sheet,
  })
  const [q, setQ] = useState('')
  const [editing, setEditing] = useState<OpsRow | 'new' | null>(null)
  // just saved an entry: offer the next step in the workflow (e.g. customer -> site assessment or quotation)
  const [next, setNext] = useState<Saved | null>(null)

  // Opened from the loan simulator: start a new entry with its figures filled in
  const prefill = useMemo<Record<string, any>>(() => {
    try { return JSON.parse(params.get('pf') || '{}') } catch { return {} }
  }, [params])
  const wantsNew = params.get('new') === '1'
  const pfRaw = params.get('pf') || ''
  // Opened from a workflow step: once the new entry is saved, write its number back where it came from
  // (e.g. a sale made from a quotation marks the quotation accepted and links the sale)
  const linkRaw = params.get('link') || ''
  const [linkDone, setLinkDone] = useState('')
  const [payDocDone, setPayDocDone] = useState(0)
  const link = useMemo<LinkBack | null>(() => {
    try { const l = JSON.parse(linkRaw); return l && l.s && l.k && l.set ? l : null } catch { return null }
  }, [linkRaw])
  useEffect(() => {
    if (wantsNew && sheet?.canEdit) setEditing('new')
  }, [wantsNew, sheet?.canEdit, name, pfRaw])
  // Opened from a notification: show that record (once)
  const wantKey = params.get('k') || ''
  const [openedKey, setOpenedKey] = useState('')
  useEffect(() => {
    if (!wantKey || openedKey === wantKey || !sheet || !rows) return
    const k = idKey(sheet)
    const hit = rows.find((r) => r._key === wantKey) || (k ? rows.find((r) => String(r[k] ?? '') === wantKey) : undefined)
    if (hit) setEditing(hit)
    setOpenedKey(wantKey)
  }, [wantKey, openedKey, sheet, rows])

  const colByKey = useMemo(() => new Map<string, OpsColumn>((sheet?.columns || []).map((c): [string, OpsColumn] => [c.key, c])), [sheet])
  const parentKey = sheet?.parent?.[1]

  const filtered = useMemo(() => {
    let list = rows || []
    if (parentFilter && parentKey) list = list.filter((r) => String(r[parentKey] ?? '').toLowerCase() === parentFilter.toLowerCase())
    const needle = q.trim().toLowerCase()
    if (needle) list = list.filter((r) => Object.values(r).some((v) => v !== null && String(v).toLowerCase().includes(needle)))
    return [...list].reverse() // newest first
  }, [rows, q, parentFilter, parentKey])

  if (!meta) return <p className="text-sm text-gray-500">Loading…</p>
  if (!sheet) {
    return (
      <div className="bg-white rounded-lg border p-4 text-sm text-gray-600">
        This tab is not available to your department. <Link href={`${base}/tabs/`} className="text-empire-gold-dark underline">See your tabs</Link>
      </div>
    )
  }

  const idk = idKey(sheet)
  const tk = titleKey(sheet)
  // a tab titled by a number (an invoice by its sale ID, a payment, a work order ...): the customer's name leads, so it is easy to follow
  const whoKey = tk && /(_id|_no)$/.test(tk) ? ['customer', 'customer_name', 'buyer_name', 'bill_to', 'client_name'].find((k) => k !== tk && sheet.columns.some((c) => c.key === k)) : undefined
  const sums = summaryKeys(sheet).filter((k) => k !== tk && k !== idk && k !== whoKey && !STATUS_KEYS.includes(k))
  const statusKey = STATUS_KEYS.find((k) => colByKey.has(k))
  const parentSheet = sheet.parent ? meta.sheets.find((s) => s.name === sheet.parent![0]) : undefined

  async function exportCsv() {
    try { await downloadCsv(name) } catch (e) { toast.error(errorMessage(e, 'Download failed')) }
  }

  return (
    <div>
      <div className="flex items-center justify-between mb-3">
        <div className="flex items-center gap-2 min-w-0">
          <Link href={parentFilter && parentSheet ? `${base}/sheet/?s=${parentSheet.name}` : `${base}/tabs/`} aria-label="Back" className="p-1 -ml-1 text-gray-500">
            <ArrowLeft size={20} />
          </Link>
          <div className="min-w-0">
            <h1 className="font-heading text-lg font-semibold text-empire-navy truncate">{sheet.title}</h1>
            <p className="text-[11px] text-gray-500">
              {parentFilter ? `Lines on ${parentFilter} · ` : ''}{filtered.length} {filtered.length === 1 ? 'row' : 'rows'}
              {!sheet.canEdit && <span className="inline-flex items-center gap-1 ml-2"><Eye size={11} /> view only</span>}
            </p>
          </div>
        </div>
        <button onClick={exportCsv} className="flex items-center gap-1 text-xs text-gray-600 border border-gray-200 bg-white rounded px-2.5 py-1.5">
          <Download size={14} /> Excel
        </button>
      </div>

      {name === 'Auto_Odometer' && sheet.canEdit && <MileageImport />}
      {name === 'Supplier_Prices' && sheet.canEdit && <PriceListImport />}
      {name === 'Purchase_Orders' && (
        <p className="mb-3 text-xs text-gray-600">PO lines take the supplier&apos;s latest price list, else the Items cost.{' '}
          <Link href={`${base}/sheet/?s=Supplier_Prices`} className="text-empire-navy underline">Supplier price lists</Link></p>
      )}

      <div className="relative mb-3">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search"
          className="w-full bg-white border border-gray-200 rounded-lg pl-9 pr-3 py-2.5 text-sm focus:outline-none focus:border-empire-gold" />
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading rows…</p>}
      {isError && <p className="text-sm text-red-600">{errorMessage(error, 'Could not load this tab')}</p>}
      {!isLoading && filtered.length === 0 && (
        <div className="bg-white rounded-lg border border-dashed border-gray-300 p-6 text-center text-sm text-gray-500">
          {q ? 'Nothing matches your search.' : 'No rows yet.'}
        </div>
      )}

      <ul className="grid gap-2 lg:grid-cols-2 2xl:grid-cols-3">
        {filtered.map((r) => (
          <li key={r._key}>
            <button onClick={() => setEditing(r)} className="w-full h-full text-left bg-white rounded-lg border border-gray-100 p-3 active:bg-gray-50 hover:border-empire-gold/50">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  {idk && <div className="text-[11px] font-mono text-gray-500">{r[idk] || r._key}</div>}
                  <div className="text-sm font-medium text-empire-navy truncate">
                    {whoKey && r[whoKey] ? String(r[whoKey]) : tk ? fmtValue(colByKey.get(tk), r[tk]) : r._key}
                  </div>
                  {whoKey && r[whoKey] && tk && r[tk] && (
                    <div className="text-[11px] text-gray-500 truncate">{colByKey.get(tk)?.label}: {fmtValue(colByKey.get(tk), r[tk])}</div>
                  )}
                </div>
                {statusKey && r[statusKey] && (
                  <span className={`shrink-0 text-[11px] border rounded-full px-2 py-0.5 ${statusTone(String(r[statusKey]))}`}>
                    {String(r[statusKey])}
                  </span>
                )}
              </div>
              {sums.length > 0 && (
                <div className="mt-2 grid grid-cols-2 gap-x-3 gap-y-1">
                  {sums.map((k) => (
                    <div key={k} className="min-w-0">
                      <div className="text-[10px] text-gray-400 truncate">{colByKey.get(k)?.label}</div>
                      <div className="text-xs text-gray-700 truncate">{fmtValue(colByKey.get(k), r[k])}</div>
                    </div>
                  ))}
                </div>
              )}
            </button>
          </li>
        ))}
      </ul>

      {sheet.canEdit && (
        <button onClick={() => setEditing('new')}
          className="fixed right-4 z-20 w-14 h-14 rounded-full bg-empire-gold text-empire-navy shadow-lg flex items-center justify-center"
          style={{ bottom: 'calc(5.5rem + env(safe-area-inset-bottom))' }} aria-label={`Add to ${sheet.title}`}>
          <Plus size={26} />
        </button>
      )}

      {editing && (
        <RecordForm
          key={`${sheet.name}:${editing === 'new' ? `new:${params.get('pf') || ''}` : editing._key}`}
          meta={meta}
          sheet={sheet}
          row={editing === 'new' ? null : editing}
          defaults={editing === 'new'
            ? { ...(wantsNew ? prefill : {}), ...(parentFilter && parentKey ? { [parentKey]: parentFilter } : {}) }
            : {}}
          onClose={() => setEditing(null)}
          onSaved={async (saved) => {
            const before = editing === 'new' ? null : editing
            setEditing(null)
            if (saved?.isNew && saved.key && wantsNew && link && linkDone !== linkRaw) {
              setLinkDone(linkRaw)
              const set = Object.fromEntries(Object.entries(link.set).map(([k, val]) => [k, val === '$key' ? saved.key : val]))
              try {
                await updateRow(link.s, link.k, set)
                toast.success(`${link.k} updated: linked to ${saved.key}`)
              } catch (err) {
                toast.error(`Saved ${saved.key}, but ${link.k} was not linked to it: ${errorMessage(err, 'try again')}. Open ${link.k} and add it.`, { duration: 9000 })
              }
            }
            // recorded from a payment document (proof of payment): link that document to the new record
            const paydoc = Number(params.get('paydoc') || 0)
            if (saved?.isNew && saved.key && wantsNew && paydoc && payDocDone !== paydoc) {
              setPayDocDone(paydoc)
              try {
                await linkPayDoc(paydoc, sheet.name, saved.key, true)
                qc.invalidateQueries({ queryKey: ['paydocs'] })
                toast.success(`Proof of payment #${paydoc} linked to ${saved.key}`)
              } catch (err) {
                toast.error(`Saved ${saved.key}, but proof #${paydoc} was not linked: ${errorMessage(err, 'link it from Payment documents')}`, { duration: 9000 })
              }
            }
            qc.invalidateQueries({ queryKey: ['ops-rows'] })
            qc.invalidateQueries({ queryKey: ['ops-dashboard'] })
            if (!saved?.key) return
            // the row as stored now: what the app filled in itself counts too (e.g. the sale made from an accepted quote)
            let values = saved.values
            try {
              const fresh = (await getRows(sheet.name)).find((r) => r._key === saved.key)
              if (fresh) values = { ...saved.values, ...Object.fromEntries(Object.entries(fresh).filter(([, x]) => x !== '' && x !== null && x !== undefined)) }
            } catch { /* show the steps from what was typed */ }
            // a lead or customer that already has a site assessment (same lead ID or name): offer that one, not a second booking
            if (sheet.name === 'Leads' || sheet.name === 'Customers') {
              try {
                const same = (a: any, b: any) => !!String(a ?? '').trim() && String(a).trim().toLowerCase() === String(b ?? '').trim().toLowerCase()
                const lead = sheet.name === 'Leads' ? saved.key : values.lead_id_if_from_a_lead
                const name = sheet.name === 'Leads' ? values.lead_name : values.full_name
                const hit = (await getRows('Site_Assessments')).find((a) => !/cancel/i.test(String(a.status || ''))
                  && (same(a.lead_id, lead) || same(a.customer_name, name)))
                if (hit) values = { ...values, _assessment: String(hit.assessment_id || hit._key), _assessmentStatus: String(hit.status || '') }
              } catch { /* no access to assessments: the usual steps */ }
            }
            const s: Saved = { sheet: sheet.name, key: saved.key, values, isNew: saved.isNew, before }
            if (nextSteps(base, s).length) setNext(s)
          }}
        />
      )}

      {next && <NextStep base={base} saved={next} onClose={() => setNext(null)} />}

      {/* back at the bottom too, so a long list need not be scrolled up */}
      <div className="mt-6 mb-20 flex justify-center">
        <Link href={parentFilter && parentSheet ? `${base}/sheet/?s=${parentSheet.name}` : `${base}/tabs/`}
          className="inline-flex items-center gap-1.5 rounded-lg border border-gray-300 bg-white px-4 py-2 text-sm text-gray-700">
          <ArrowLeft size={16} /> Back to {parentFilter && parentSheet ? parentSheet.title : 'tabs'}
        </Link>
      </div>
    </div>
  )
}
