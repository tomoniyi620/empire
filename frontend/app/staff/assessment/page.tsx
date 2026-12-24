'use client'
import { Suspense, useMemo, useState } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Calculator, ChevronRight, ClipboardList, Pencil, Plus, Printer, RotateCcw, Search } from 'lucide-react'
import { fmtDate, getMeta, getRows, type OpsRow } from '@/lib/ops'
import FormView from '@/app/portal/form/FormView'
import { getAuthUser } from '@/lib/auth'
import { auditLines } from '@/lib/solarAudit'
import { LabelReads } from '@/components/LabelPhoto'
import { reopenAssessment } from '@/lib/portal'

/**
 * Site assessments: booked from a lead, filled in on site (by Sales or Operations staff here, or by the technician in
 * their portal), then turned into a custom quote. A custom quote needs a finished assessment.
 */
export default function AssessmentPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <Screen />
    </Suspense>
  )
}

function Screen() {
  const p = useSearchParams()
  if (p.get('sa')) return <FormView field />
  const id = p.get('id')
  return id ? <Detail id={id} /> : <List />
}

const TONE: Record<string, string> = {
  Booked: 'bg-sky-50 text-sky-800 border-sky-200', Done: 'bg-emerald-50 text-emerald-800 border-emerald-200',
  Cancelled: 'bg-gray-50 text-gray-500 border-gray-200', 'No-show': 'bg-red-50 text-red-700 border-red-200',
}

function List() {
  const { data: rows = [], isLoading, isError } = useQuery({ queryKey: ['ops-rows', 'Site_Assessments'], queryFn: () => getRows('Site_Assessments') })
  const [q, setQ] = useState('')
  const [all, setAll] = useState(false)
  const list = useMemo(() => {
    const t = q.trim().toLowerCase()
    return rows
      .filter((a) => all || (a.status !== 'Cancelled' && a.status !== 'No-show' && !(a.status === 'Done' && a.quote_no)))
      .filter((a) => !t || [a.assessment_id, a.customer_name, a.site_address, a.assessor_staff, a.assessor_technician, a.lead_id]
        .some((v) => String(v ?? '').toLowerCase().includes(t)))
      .sort((a, b) => String(b.booked_for ?? '').localeCompare(String(a.booked_for ?? '')))
  }, [rows, q, all])

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href="/staff/tabs/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div className="flex-1">
          <h1 className="font-semibold text-empire-navy">Site assessments</h1>
          <p className="text-[11px] text-gray-500">Free for the customer. Needed before a custom quote.</p>
        </div>
        <Link href="/staff/sheet/?s=Site_Assessments&new=1" className="btn-gold px-3 py-2 text-xs"><Plus size={14} /> Book</Link>
      </div>
      <label className="relative block">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search customer, address, assessor or lead"
          className="w-full rounded-md border border-gray-200 bg-white py-2.5 pl-9 pr-3 text-sm focus:border-empire-gold focus:outline-none" />
      </label>
      <label className="flex items-center gap-2 text-xs text-gray-600">
        <input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} /> Include quoted, cancelled and no-shows
      </label>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the site assessments.</p>}
      {!isLoading && !isError && list.length === 0 && (
        <p className="rounded-lg border border-gray-100 bg-white p-4 text-sm text-gray-500">Nothing waiting. Book one from a lead, or tap Book.</p>
      )}
      <div className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {list.map((a) => (
          <Link key={a._key} href={`/staff/assessment/?id=${encodeURIComponent(a.assessment_id)}`} className="flex items-center gap-3 px-4 py-3">
            <ClipboardList size={18} className="shrink-0 text-empire-gold-dark" />
            <span className="min-w-0 flex-1">
              <span className="block text-sm font-medium text-empire-navy">{a.assessment_id} · {a.customer_name}</span>
              <span className="block truncate text-[11px] text-gray-500">
                {[a.booked_for && fmtDate(a.booked_for), a.booked_time, a.assessor_staff || a.assessor_technician, a.site_address, a.quote_no && `quote ${a.quote_no}`]
                  .filter(Boolean).join(' · ')}
              </span>
              {a.check && a.check !== 'OK' && <span className="block truncate text-[11px] text-amber-700">{a.check}</span>}
            </span>
            <span className={`text-[11px] border rounded-full px-2 py-0.5 shrink-0 ${TONE[a.status] || TONE.Booked}`}>{a.status || 'Booked'}</span>
          </Link>
        ))}
      </div>
    </div>
  )
}

/** Super admin only: send a finished assessment back to draft, then correct it here (or the technician corrects it). */
function Reopen({ id }: { id: string }) {
  const qc = useQueryClient()
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState('')
  if (getAuthUser()?.role !== 'SUPER_ADMIN') return null
  const edit = `/staff/assessment/?sa=${encodeURIComponent(id)}`
  async function go() {
    const reason = window.prompt(`Reopen ${id} for correction. What needs correcting?`)
    if (reason === null) return
    if (!reason.trim()) { setErr('Give a reason so the assessor knows what to correct.'); return }
    setBusy(true); setErr('')
    try {
      await reopenAssessment(id, reason.trim())
      await qc.invalidateQueries({ queryKey: ['ops-rows', 'Site_Assessments'] })
      window.location.href = `/staff/assessment/?sa=${encodeURIComponent(id)}`
    } catch (e: any) {
      setErr(e?.response?.data?.message || e?.response?.data?.error || 'Could not reopen it.')
    } finally { setBusy(false) }
  }
  return (
    <div>
      <div className="grid grid-cols-2 gap-2">
        <Link href={edit} className="flex items-center justify-center gap-1.5 rounded-md border border-amber-300 bg-amber-50 px-3 py-2.5 text-sm text-amber-800">
          <Pencil size={16} /> Edit it (super admin)
        </Link>
        <button type="button" onClick={go} disabled={busy} title="Back to draft, for the assessor to correct and finish again"
          className="flex items-center justify-center gap-1.5 rounded-md border border-amber-300 bg-white px-3 py-2.5 text-sm text-amber-800 disabled:opacity-60">
          <RotateCcw size={16} /> {busy ? 'Reopening…' : 'Send back to assessor'}
        </button>
      </div>
      {err && <p className="mt-1 text-xs text-red-600">{err}</p>}
    </div>
  )
}

function Detail({ id }: { id: string }) {
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const { data: rows = [], isLoading } = useQuery({ queryKey: ['ops-rows', 'Site_Assessments'], queryFn: () => getRows('Site_Assessments') })
  const a: OpsRow | undefined = rows.find((r) => String(r.assessment_id).toUpperCase() === id.toUpperCase())
  if (isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (!a) return <p className="text-sm text-red-600">{id} not found.</p>
  const done = a.status === 'Done'
  const canQuote = !!meta?.sheets.some((s) => s.name === 'Quotations' && s.canEdit)
  let loads: any[] = []
  try { loads = a.load_list ? JSON.parse(a.load_list) : [] } catch { loads = [] }
  const row = (k: string, v: any) => (v === undefined || v === null || v === '' ? null
    : <div className="flex justify-between gap-3 py-1.5 text-sm"><dt className="text-gray-500">{k}</dt><dd className="text-right text-empire-navy">{String(v)}</dd></div>)

  return (
    <div className="space-y-3 pb-6">
      <div className="flex items-center gap-2">
        <Link href="/staff/assessment/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={18} /></Link>
        <div className="min-w-0 flex-1">
          <h1 className="font-semibold text-empire-navy truncate">{a.assessment_id} · {a.customer_name}</h1>
          <p className="text-[11px] text-gray-500">{[a.phone, a.site_address].filter(Boolean).join(' · ')}</p>
        </div>
        <span className={`text-[11px] border rounded-full px-2 py-0.5 shrink-0 ${TONE[a.status] || TONE.Booked}`}>{a.status || 'Booked'}</span>
      </div>
      {a.check && a.check !== 'OK' && <p className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">{a.check}</p>}

      <div className="space-y-2">
        {!done && a.status !== 'Cancelled' && (
          <Link href={`/staff/assessment/?sa=${encodeURIComponent(a.assessment_id)}`} className="flex items-center justify-between bg-empire-navy text-white rounded-lg px-4 py-3">
            <span className="flex items-center gap-2 text-sm"><ClipboardList size={18} className="text-empire-gold" /> Fill in the assessment on site</span>
            <ChevronRight size={16} className="text-gray-300" />
          </Link>
        )}
        {done && canQuote && (
          <Link href={`/staff/quote-builder/?assessment=${encodeURIComponent(a.assessment_id)}`} className="flex items-center justify-between bg-empire-navy text-white rounded-lg px-4 py-3">
            <span className="flex items-center gap-2 text-sm"><Calculator size={18} className="text-empire-gold" /> {a.quote_no ? `Make another quote (last: ${a.quote_no})` : 'Make the quote'}</span>
            <ChevronRight size={16} className="text-gray-300" />
          </Link>
        )}
        {done && <Reopen id={a.assessment_id} />}
        <div className="grid grid-cols-2 gap-2">
          <Link href={`/staff/print/?doc=assessment&id=${encodeURIComponent(a.assessment_id)}`}
            className="flex items-center justify-center gap-1.5 bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
            <Printer size={16} /> Print report
          </Link>
          <Link href={`/staff/sheet/?s=Site_Assessments&k=${encodeURIComponent(a._key)}`}
            className="flex items-center justify-center gap-1.5 bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
            <Pencil size={16} /> Booking and details
          </Link>
        </div>
      </div>

      <section className="bg-white rounded-lg border border-gray-100 px-3 py-2">
        <h2 className="text-sm font-semibold text-empire-navy py-1">Booking</h2>
        <dl className="divide-y divide-gray-100">
          {row('Lead', a.lead_id)}
          {row('Contact on site', [a.site_contact_name, a.site_contact_phone].filter(Boolean).join(', '))}
          {row('Booked for', a.booked_for ? `${fmtDate(a.booked_for)}${a.booked_time ? ` at ${a.booked_time}` : ''}` : '')}
          {row('Assessor', a.assessor_staff || a.assessor_technician)}
          {row('Done on', a.date_done ? fmtDate(a.date_done) : '')}
          {row('Quotation', a.quote_no)}
        </dl>
      </section>

      {(done || a.roof_type) && (
        <section className="bg-white rounded-lg border border-gray-100 px-3 py-2">
          <h2 className="text-sm font-semibold text-empire-navy py-1">Site</h2>
          <dl className="divide-y divide-gray-100">
            {row('Property', a.property_type)}
            {row('Roof', [a.roof_type, a.roof_direction && `faces ${a.roof_direction}`].filter(Boolean).join(', '))}
            {row('Shading', a.shading)}
            {row('Usable roof space', a.usable_roof_m2 ? `${a.usable_roof_m2} m² (about ${a.panels_that_fit || 0} panels)` : '')}
            {row('Cable run', a.cable_run_m ? `${a.cable_run_m} m` : '')}
            {row('Earthing', a.earthing)}
            {row('Grid power', a.grid_hours_day !== '' && a.grid_hours_day !== undefined ? `${a.grid_hours_day} h a day` : '')}
            {row('Generator', Number(a.generator_kva) > 0 ? `${a.generator_kva} kVA` : '')}
            {row('Customer already has', [Number(a.existing_inverter_kva) > 0 && `${a.existing_inverter_kva} kVA inverter`,
              Number(a.existing_battery_kwh) > 0 && `${a.existing_battery_kwh} kWh battery`, Number(a.existing_panels) > 0 && `${a.existing_panels} panels`,
              a.existing_condition && a.existing_condition !== 'No equipment' && `(${String(a.existing_condition).toLowerCase()})`].filter(Boolean).join(', '))}
            {row('Notes', a.notes)}
          </dl>
        </section>
      )}

      {(a.visit_type || a.audit_json || a.audit_verdict) && (
        <section className="bg-white rounded-lg border border-gray-100 px-3 py-2">
          <h2 className="text-sm font-semibold text-empire-navy py-1">Existing system audit</h2>
          <dl className="divide-y divide-gray-100">
            {row('Visit type', a.visit_type)}
            {auditLines(a.audit_json).map(([k, v]) => <div key={k}>{row(k, v)}</div>)}
            {row('What to do', a.audit_verdict)}
          </dl>
          {a.audit_findings && (
            <ul className="mt-1 mb-1 rounded-md bg-empire-cream px-3 py-2 text-xs space-y-0.5">
              {String(a.audit_findings).split('\n').map((f, i) => <li key={i} className={f.startsWith('Unsafe') || /too small|too few|replace|low|end of their life/i.test(f) ? 'text-red-700' : ''}>{f}</li>)}
            </ul>
          )}
        </section>
      )}

      <LabelReads assessment={a.assessment_id} />

      {loads.length > 0 && (
        <section className="bg-white rounded-lg border border-gray-100 px-3 py-2">
          <h2 className="text-sm font-semibold text-empire-navy py-1">Power needs</h2>
          <ul className="divide-y divide-gray-100">
            {loads.filter((l) => l && l.watts).map((l, i) => (
              <li key={i} className="flex justify-between gap-3 py-1.5 text-sm">
                <span className="text-gray-700">{l.item || 'Appliance'}</span>
                <span className="text-empire-navy">{l.qty || 1} × {l.watts} W · {l.hours || 0} h</span>
              </li>
            ))}
          </ul>
          <dl className="divide-y divide-gray-100 border-t border-gray-100">
            {row('Peak load', a.peak_load_w !== '' ? `${Number(a.peak_load_w).toLocaleString('en-NG')} W` : '')}
            {row('Energy used a day', a.daily_kwh !== '' ? `${a.daily_kwh} kWh` : '')}
          </dl>
        </section>
      )}

      {(a.suggested_inverter || a.suggested_battery || a.suggested_panels) && (
        <section className="bg-white rounded-lg border border-gray-100 px-3 py-2">
          <h2 className="text-sm font-semibold text-empire-navy py-1">Suggested system</h2>
          <dl className="divide-y divide-gray-100">
            {row('Inverter', a.suggested_inverter)}
            {row('Battery', a.suggested_battery)}
            {row('Panels', a.suggested_panels)}
          </dl>
          <p className="text-[11px] text-gray-500 py-1">The quote builder starts from this; change anything there.</p>
        </section>
      )}
    </div>
  )
}
