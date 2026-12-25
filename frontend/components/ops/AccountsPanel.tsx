'use client'
import { useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { AlertTriangle, BookLock, CheckCircle2, ChevronDown, ChevronRight, FileBarChart, FolderOpen, History, Landmark, Users } from 'lucide-react'
import { closeBooks, errorMessage, fmtDate, fmtMoney, getAccountsDashboard, getBooks, reopenBooks, reviewAuditCheck, getLegalChecks } from '@/lib/ops'

function Stat({ label, value, money, alert, href }: { label: string; value: number; money?: boolean; alert?: boolean; href?: string }) {
  const hot = alert && value > 0
  const inner = (
    <div className={`rounded-lg border p-3 h-full bg-white ${hot ? 'border-red-200' : 'border-gray-100'}`}>
      <div className="text-[11px] text-gray-500 leading-tight">{label}</div>
      <div className={`mt-1 text-lg font-semibold ${hot ? 'text-red-600' : 'text-empire-navy'}`}>
        {money ? fmtMoney(value) : Number(value || 0).toLocaleString('en-NG')}
      </div>
    </div>
  )
  return href ? <Link href={href}>{inner}</Link> : inner
}

function Badge({ status }: { status: string }) {
  const cls = status === 'Recorded' ? 'bg-green-50 text-green-700 border-green-200'
    : status === 'Overdue' ? 'bg-red-50 text-red-700 border-red-200' : 'bg-amber-50 text-amber-700 border-amber-200'
  return <span className={`text-[11px] font-medium border rounded-full px-2 py-0.5 ${cls}`}>{status}</span>
}

/** Close the books through a month (Accounts and Audit, admins); admins can also reopen. */
export function BooksCard() {
  const qc = useQueryClient()
  const { data: b } = useQuery({ queryKey: ['ops-books'], queryFn: getBooks })
  const [busy, setBusy] = useState(false)
  if (!b) return null

  async function run(kind: 'close' | 'reopen', month: string, label: string) {
    const msg = kind === 'close'
      ? `Close the books through ${label}?\n\nAfter this, nobody can add, delete, or change amounts or dates of entries dated in ${label} or earlier. Only an admin can reopen it.`
      : `Reopen ${label}? Entries dated in ${label} and later can be changed again.`
    if (!window.confirm(msg)) return
    setBusy(true)
    try {
      await (kind === 'close' ? closeBooks(month) : reopenBooks(month))
      await qc.invalidateQueries()
      toast.success(kind === 'close' ? `Books closed through ${label}` : `${label} reopened`)
    } catch (err) {
      toast.error(errorMessage(err, 'Could not change the closed month'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="bg-white rounded-lg border border-gray-100 p-3">
      <div className="flex items-start gap-2">
        <BookLock size={18} className="text-empire-gold-dark shrink-0 mt-0.5" />
        <div className="flex-1 min-w-0">
          <div className="text-sm font-semibold text-empire-navy">Month closing</div>
          <p className="text-xs text-gray-600 mt-0.5">
            {b.closedThrough
              ? <>Books closed through <b>{b.closedThroughName}</b>{b.closedBy && <> by {b.closedBy}</>}{b.closedOn && <> on {fmtDate(b.closedOn)}</>}.</>
              : 'No month has been closed yet.'}
          </p>
          <div className="mt-2 flex flex-wrap gap-2">
            {b.canClose && b.nextToClose && (
              <button type="button" disabled={busy} onClick={() => run('close', b.nextToClose, b.nextToCloseName)}
                className="text-xs font-medium bg-empire-navy text-white rounded-md px-3 py-1.5 disabled:opacity-50">
                Close {b.nextToCloseName}
              </button>
            )}
            {b.canReopen && b.closedThrough && (
              <button type="button" disabled={busy} onClick={() => run('reopen', b.closedThrough, b.closedThroughName)}
                className="text-xs font-medium border border-gray-300 text-gray-700 rounded-md px-3 py-1.5 disabled:opacity-50">
                Reopen {b.closedThroughName}
              </button>
            )}
          </div>
          {b.canClose && !b.nextToClose && <p className="text-[11px] text-gray-500 mt-1">Every month that has ended is closed.</p>}
        </div>
      </div>
    </div>
  )
}

type CheckItem = { sheet: string; key: string; text: string; sig: string; closedBy?: string; closedOn?: string; note?: string }
type CheckFlag = { id: string; label: string; hint: string; count: number; link?: string; items: CheckItem[]; closedCount?: number; closed?: CheckItem[] }

/** A list of checks (each with the rows behind it); a super admin closes each item after review, or reopens it. */
export function ChecksList({ title, data, queryKey }: { title: string; data: Record<string, any>; queryKey: string }) {
  const qc = useQueryClient()
  const [open, setOpen] = useState<string | null>(null)
  const [showClosed, setShowClosed] = useState<string | null>(null)
  const [busySig, setBusySig] = useState<string | null>(null)
  const flags = (data.flags || []) as CheckFlag[]
  const canClose = !!data.canCloseChecks
  const flagged = flags.filter((f) => f.count > 0).length

  async function review(it: CheckItem, label: string, action: 'close' | 'reopen') {
    let note = ''
    if (action === 'close') {
      const n = window.prompt(`Close this check after review?\n\n${it.text}\n\nNote (optional): what you checked or found`, '')
      if (n === null) return
      note = n
    } else if (!window.confirm(`Reopen this check?\n\n${it.text}`)) return
    setBusySig(it.sig)
    try {
      await reviewAuditCheck(it.sig, `${label}: ${it.text}`, action, note)
      await qc.invalidateQueries({ queryKey: [queryKey] })
      toast.success(action === 'close' ? 'Check closed' : 'Check reopened')
    } catch (err) {
      toast.error(errorMessage(err, 'Could not update the check'))
    } finally {
      setBusySig(null)
    }
  }

  return (
      <div>
        <h3 className="text-xs font-semibold uppercase tracking-wide text-empire-navy mb-1.5 flex items-center gap-1.5">
          {flagged ? <AlertTriangle size={13} className="text-red-600" /> : <CheckCircle2 size={13} className="text-green-600" />}
          {title} {flagged ? `· ${flagged} to look at` : '· all clear'}
        </h3>
        <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
          {flags.map((f) => (
            <div key={f.id}>
              <button type="button" onClick={() => setOpen(open === f.id ? null : f.id)} disabled={!f.count && !f.closedCount}
                className="w-full flex items-center justify-between gap-2 px-3 py-2.5 text-left">
                <span className="text-sm text-empire-navy">{f.label}</span>
                <span className="flex items-center gap-1 shrink-0">
                  <span className={`text-xs font-semibold rounded-full px-2 py-0.5 ${f.count ? 'bg-red-50 text-red-700' : 'bg-green-50 text-green-700'}`}>{f.count}</span>
                  {(f.count > 0 || !!f.closedCount) && (open === f.id ? <ChevronDown size={15} className="text-gray-400" /> : <ChevronRight size={15} className="text-gray-400" />)}
                </span>
              </button>
              {open === f.id && (
                <div className="px-3 pb-3 space-y-1">
                  <p className="text-[11px] text-gray-500">{f.hint}</p>
                  {f.items.map((it, i) => (
                    <div key={i} className="flex items-start justify-between gap-2">
                      <Link href={`/staff/sheet/?s=${it.sheet}&k=${encodeURIComponent(it.key)}`}
                        className="block text-xs text-gray-700 hover:text-empire-navy underline decoration-gray-300">{it.text}</Link>
                      {canClose && (
                        <button type="button" onClick={() => review(it, f.label, 'close')} disabled={busySig === it.sig}
                          className="shrink-0 text-[11px] font-medium border border-green-200 text-green-700 bg-green-50 rounded px-1.5 py-0.5 disabled:opacity-50">
                          Close
                        </button>
                      )}
                    </div>
                  ))}
                  {f.count > f.items.length && <p className="text-[11px] text-gray-500">and {f.count - f.items.length} more</p>}
                  {f.link && <Link href={f.link} className="inline-block text-xs underline text-empire-gold-dark mt-1">Open payment documents</Link>}
                  {!!f.closedCount && (
                    <div className="pt-1">
                      <button type="button" onClick={() => setShowClosed(showClosed === f.id ? null : f.id)} className="text-[11px] text-gray-500 underline">
                        {showClosed === f.id ? 'Hide' : 'Show'} {f.closedCount} closed after review
                      </button>
                      {showClosed === f.id && (f.closed || []).map((it, i) => (
                        <div key={i} className="mt-1 flex items-start justify-between gap-2 text-[11px] text-gray-500">
                          <span>
                            <span className="line-through">{it.text}</span>
                            <span className="block">Closed by {it.closedBy}{it.closedOn && <> on {fmtDate(String(it.closedOn).slice(0, 10))}</>}{it.note && <>: {it.note}</>}</span>
                          </span>
                          {canClose && (
                            <button type="button" onClick={() => review(it, f.label, 'reopen')} disabled={busySig === it.sig}
                              className="shrink-0 border border-gray-200 rounded px-1.5 py-0.5 text-gray-600 disabled:opacity-50">Reopen</button>
                          )}
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              )}
            </div>
          ))}
        </div>
      </div>
  )
}

/** Legal, HR and compliance checks, under the Legal and HR figures on the staff home screen. */
export function LegalChecks() {
  const { data } = useQuery({ queryKey: ['ops-legal-checks'], queryFn: getLegalChecks })
  if (!data) return null
  return <div className="mt-3"><ChecksList title="Legal, HR and compliance checks" data={data} queryKey="ops-legal-checks" /></div>
}

/** The Accounts and Audit dashboard on the staff home screen. */
export default function AccountsPanel({ admin }: { admin: boolean }) {
  const { data: a, isLoading, isError } = useQuery({ queryKey: ['ops-accounts'], queryFn: getAccountsDashboard })
  if (isLoading) return <p className="text-sm text-gray-500">Loading accounts…</p>
  if (isError || !a) return <p className="text-sm text-red-600">Could not load the accounts figures.</p>
  const m = a.money || {}

  return (
    <section className="space-y-3">
      <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy">Accounts and Audit · both businesses</h2>

      <div className="grid grid-cols-2 gap-2">
        <Stat label="Revenue this month (excl. VAT)" value={m.revenueThisMonth} money />
        <Stat label="Revenue this year (excl. VAT)" value={m.revenueThisYear} money />
        <Stat label="Money received this month" value={m.receivedThisMonth} money />
        <Stat label="Spent this month (every payment out)" value={m.spentThisMonth} money
          href={`/staff/report/?r=payments_out&period=${new Date().toLocaleDateString('en-CA', { timeZone: 'Africa/Lagos' }).slice(0, 7)}`} />
        <Stat label="Unpaid on invoices (solar and cars)" value={m.invoicesUnpaid} money />
        <Stat label="Overdue invoices" value={m.invoicesOverdue} alert />
      </div>

      {Array.isArray(m.spentByType) && m.spentByType.length > 0 && (
        <div className="bg-white rounded-lg border border-gray-100 p-3 text-xs">
          <div className="font-semibold text-empire-navy mb-1">Spent this month, by type</div>
          <ul className="grid grid-cols-2 gap-x-4 gap-y-0.5">
            {m.spentByType.map((t: { type: string; total: number }) => (
              <li key={t.type} className="flex justify-between gap-2"><span className="text-gray-600">{t.type}</span><span className="font-medium">{fmtMoney(t.total)}</span></li>
            ))}
          </ul>
          <p className="mt-1.5 text-[11px] text-gray-500">
            Marketers, technician fees and bonuses, {m.spentIncludesPayroll ? 'staff pay, ' : ''}suppliers, expenses (both businesses and company level), job costs, fleet client shares and payments on their behalf, assets bought, loan repayments and tax.
            {m.spentIncludesPayroll ? '' : ' Staff pay is left out because payroll is not open to you.'}{' '}
            <Link href={`/staff/report/?r=payments_out&period=${new Date().toLocaleDateString('en-CA', { timeZone: 'Africa/Lagos' }).slice(0, 7)}`} className="underline">See every payment</Link>
          </p>
        </div>
      )}

      <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
        <div className="p-3 flex items-start gap-2">
          <Landmark size={18} className="text-empire-gold-dark shrink-0 mt-0.5" />
          <div className="flex-1 min-w-0">
            <div className="flex items-center justify-between gap-2">
              <span className="text-sm font-semibold text-empire-navy">VAT return · {a.vat.monthName}</span>
              <Badge status={a.vat.status} />
            </div>
            <p className="text-xs text-gray-600 mt-0.5">
              Net VAT {fmtMoney(a.vat.net)} (solar {fmtMoney(a.vat.solarNet)}, cars {fmtMoney(a.vat.autoNet)}). File and pay by {fmtDate(a.vat.dueBy)}.
              {a.vat.recorded && <> Paid {fmtMoney(a.vat.paid)}.</>}
            </p>
            <div className="mt-1 flex gap-3 text-xs">
              <Link href="/staff/sheet/?s=Company_VAT_Payments" className="underline text-empire-gold-dark">Record the VAT payment</Link>
              <Link href="/staff/report/?r=vat_summary" className="underline text-empire-gold-dark">Solar VAT</Link>
              <Link href="/staff/report/?r=auto_vat" className="underline text-empire-gold-dark">Car VAT</Link>
            </div>
          </div>
        </div>
        <div className="p-3 flex items-start gap-2">
          <Landmark size={18} className="text-empire-gold-dark shrink-0 mt-0.5" />
          <div className="flex-1 min-w-0">
            <div className="flex items-center justify-between gap-2">
              <span className="text-sm font-semibold text-empire-navy">Company income tax · {a.tax.year}</span>
              <Badge status={a.tax.status} />
            </div>
            <p className="text-xs text-gray-600 mt-0.5">
              {a.tax.recorded ? <>Paid {fmtMoney(a.tax.paid)}.</> : <>Return due by {fmtDate(a.tax.dueBy)}.</>}
            </p>
            <div className="mt-1 flex gap-3 text-xs">
              <Link href="/staff/sheet/?s=Company_Tax_Payments" className="underline text-empire-gold-dark">Record the tax payment</Link>
              <Link href="/staff/report/?r=company_performance" className="underline text-empire-gold-dark">Company performance</Link>
            </div>
          </div>
        </div>
        {(a.payroll?.on || admin) && (
          <div className="p-3 flex items-start gap-2">
            <Users size={18} className="text-empire-gold-dark shrink-0 mt-0.5" />
            <div className="flex-1 min-w-0">
              <div className="text-sm font-semibold text-empire-navy">Payroll this month</div>
              <p className="text-xs text-gray-600 mt-0.5">
                {a.payroll.slipsThisMonth || 0} payslip{a.payroll.slipsThisMonth === 1 ? '' : 's'}, net {fmtMoney(a.payroll.netThisMonth || 0)}
                {a.payroll.unpaidThisMonth > 0 && <span className="text-red-600">; {a.payroll.unpaidThisMonth} not paid yet</span>}.
                {admin && !a.payroll.on && <> Payroll is with admins (Settings → Accounts and Audit to hand it over).</>}
              </p>
              <div className="mt-1 flex gap-3 text-xs">
                <Link href="/staff/report/?r=payroll" className="underline text-empire-gold-dark">Payroll report</Link>
                <Link href="/staff/sheet/?s=Payroll" className="underline text-empire-gold-dark">Green Energy payroll</Link>
                <Link href="/staff/sheet/?s=Auto_Payroll" className="underline text-empire-gold-dark">Automobile payroll</Link>
              </div>
            </div>
          </div>
        )}
      </div>

      <BooksCard />

      <ChecksList title="Audit checks" data={a} queryKey="ops-accounts" />

      <div className="grid grid-cols-3 gap-2">
        <Link href="/staff/audit/" className="bg-white rounded-lg border border-gray-100 p-3 text-center text-xs text-empire-navy">
          <History size={18} className="mx-auto mb-1 text-empire-gold-dark" /> Audit trail
        </Link>
        <Link href="/staff/payment-documents/" className="bg-white rounded-lg border border-gray-100 p-3 text-center text-xs text-empire-navy">
          <FolderOpen size={18} className="mx-auto mb-1 text-empire-gold-dark" /> Payment documents
        </Link>
        <Link href="/staff/reports/" className="bg-white rounded-lg border border-gray-100 p-3 text-center text-xs text-empire-navy">
          <FileBarChart size={18} className="mx-auto mb-1 text-empire-gold-dark" /> Reports
        </Link>
      </div>
    </section>
  )
}
