'use client'
import TrainingVideos from '@/components/TrainingVideos'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { Calculator, ChevronRight, Download } from 'lucide-react'
import ShareButtons from '@/components/share/ShareButtons'
import { appInviteText } from '@/lib/share'
import { getDashboard, getMeta, fmtDate, fmtMoney, DEPT_ORDER, isAccounts, myTabs, type OpsSheet } from '@/lib/ops'
import AccountsPanel, { LegalChecks } from '@/components/ops/AccountsPanel'
import { INLINE_LINE_SHEETS } from './sheet/LinesEditor'

type Kpi = { label: string; key: string; money?: boolean; alert?: boolean; sheet?: string }

const KPIS: Record<string, Kpi[]> = {
  SALES: [
    { label: 'Sales this year (excl. VAT)', key: 'salesThisYear', money: true, sheet: 'Sales' },
    { label: 'Sales this month', key: 'salesThisMonth', money: true, sheet: 'Sales' },
    { label: 'Open quotes', key: 'openQuotes', sheet: 'Quotations' },
    { label: 'Open quotes value (incl. VAT)', key: 'openQuoteValue', money: true, sheet: 'Quotations' },
    { label: 'Lead follow-ups due', key: 'followUpsDue', alert: true, sheet: 'Leads' },
  ],
  FINANCE: [
    { label: 'Unpaid on invoices', key: 'invoicesUnpaid', money: true, sheet: 'Invoices' },
    { label: 'Overdue invoices', key: 'invoicesOverdue', alert: true, sheet: 'Invoices' },
    { label: 'Collected this month', key: 'collectedThisMonth', money: true, sheet: 'Payments' },
    { label: 'Expenses this month', key: 'expensesThisMonth', money: true, sheet: 'Expenses' },
    { label: 'Cheques to present', key: 'chequeAlerts', alert: true, sheet: 'PDC_Register' },
    { label: 'Marketer commission owed', key: 'commissionOwed', money: true, sheet: 'Marketers' },
  ],
  OPERATIONS: [
    { label: 'Active work orders', key: 'activeWorkOrders', sheet: 'Work_Orders' },
    { label: 'Open purchase orders', key: 'openPurchaseOrders', sheet: 'Purchase_Orders' },
    { label: 'Owed to suppliers', key: 'owedToSuppliers', money: true, sheet: 'Purchase_Orders' },
    { label: 'Serialised units in stock', key: 'unitsInStock', sheet: 'Inventory' },
    { label: 'Maintenance alerts', key: 'maintenanceAlerts', alert: true, sheet: 'Maintenance' },
    { label: 'Open warranty claims', key: 'openWarrantyClaims', alert: true, sheet: 'Warranty_Claims' },
    { label: 'Duplicate serial numbers', key: 'duplicateSerials', alert: true, sheet: 'Inventory' },
  ],
  LEGAL_HR: [
    { label: 'Compliance deadlines overdue', key: 'complianceOverdue', alert: true, sheet: 'Compliance_Register' },
    { label: 'Due in the next 30 days', key: 'complianceDueSoon', sheet: 'Compliance_Register' },
    { label: 'Contracts needing action', key: 'contractsNeedingAction', alert: true, sheet: 'Legal_Contracts' },
    { label: 'Open legal matters', key: 'openMatters', sheet: 'Legal_Matters' },
    { label: 'Staff on leave today', key: 'staffOnLeaveToday', sheet: 'HR_Leave' },
    { label: 'Certificates expired or expiring', key: 'certificatesExpiring', alert: true, sheet: 'HR_Training' },
    { label: 'Open safety incidents', key: 'openIncidents', alert: true, sheet: 'HSE_Incidents' },
    { label: 'Open data protection items', key: 'openDataRequests', alert: true, sheet: 'Data_Protection_Log' },
  ],
  SAFETY: [
    { label: 'Inspections failed: work stopped', key: 'stopWork', alert: true, sheet: 'Safety_Inspections' },
    { label: 'Inspection actions open', key: 'inspectionActions', alert: true, sheet: 'Safety_Inspections' },
    { label: 'Open safety incidents', key: 'openIncidents', alert: true, sheet: 'HSE_Incidents' },
    { label: 'Permits to work open', key: 'openPermits', sheet: 'Permits_To_Work' },
    { label: 'Permits expired, not closed', key: 'permitsExpired', alert: true, sheet: 'Permits_To_Work' },
    { label: 'PPE to replace', key: 'ppeToReplace', alert: true, sheet: 'PPE_Register' },
    { label: 'Fire and safety kit due or faulty', key: 'equipmentDue', alert: true, sheet: 'Safety_Equipment' },
    { label: 'Toolbox talks this month', key: 'toolboxTalksThisMonth', sheet: 'Toolbox_Talks' },
    { label: 'Pre-task checks this month', key: 'preTasksThisMonth', sheet: 'Pre_Task_Assessments' },
    { label: 'Not safe to start (last 7 days)', key: 'preTasksNotSafe', alert: true, sheet: 'Pre_Task_Assessments' },
  ],
  COMPANY: [
    { label: 'Solar operation loans owed', key: 'loansOwed', money: true, sheet: 'Loans' },
    { label: 'Loan repayments behind', key: 'loanArrears', money: true, alert: true, sheet: 'Loans' },
  ],
}

export default function StaffHome() {
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const { data: dash, isLoading, isError } = useQuery({ queryKey: ['ops-dashboard'], queryFn: getDashboard })

  const depts = [...DEPT_ORDER, 'COMPANY'].filter((d) => dash && dash[d])
  const sheetsByName = new Map<string, OpsSheet>((meta?.sheets || []).map((s): [string, OpsSheet] => [s.name, s]))

  return (
    <div className="space-y-5">
      {isLoading && <p className="text-sm text-gray-500">Loading figures…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the dashboard. Check your connection and pull to refresh.</p>}

      {meta && !meta.user.admin && isAccounts(meta) && <AccountsPanel admin={false} />}

      {depts.map((d) => (
        <section key={d}>
          <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">
            {d === 'COMPANY' ? (meta?.user.admin ? 'Solar operation loans (admins only)' : 'Solar operation loans') : meta?.departments[d]?.label || d}
          </h2>
          <div className="grid grid-cols-2 gap-2">
            {KPIS[d].filter((k) => !dash?.[d] || k.key in dash[d]).map((k) => { /* a figure kept from this user is left out */
              const v = dash?.[d]?.[k.key] ?? 0
              const hot = k.alert && Number(v) > 0
              const inner = (
                <div className={`rounded-lg border p-3 h-full bg-white ${hot ? 'border-red-200' : 'border-gray-100'}`}>
                  <div className="text-[11px] text-gray-500 leading-tight">{k.label}</div>
                  <div className={`mt-1 text-lg font-semibold ${hot ? 'text-red-600' : 'text-empire-navy'}`}>
                    {k.money ? fmtMoney(v) : Number(v).toLocaleString('en-NG')}
                  </div>
                </div>
              )
              return k.sheet && sheetsByName.has(k.sheet)
                ? <Link key={k.key} href={`/staff/sheet/?s=${k.sheet}`}>{inner}</Link>
                : <div key={k.key}>{inner}</div>
            })}
          </div>
          {d === 'LEGAL_HR' && <LegalChecks />}
          {d === 'SAFETY' && (
            <Link href="/staff/toolbox-talks/" className="mt-2 flex items-center justify-between rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-900">
              <span>Toolbox talk material and pre-task checklists (read or print)</span><ChevronRight size={16} />
            </Link>
          )}
          {d === 'COMPANY' && dash?.COMPANY?.nextLoanRepayment && (
            <p className="mt-2 text-xs text-gray-600">Next loan repayment due {fmtDate(dash.COMPANY.nextLoanRepayment)}</p>
          )}
          {d === 'SALES' && dash?.SALES?.leadsByStatus && Object.keys(dash.SALES.leadsByStatus).length > 0 && (
            <div className="mt-2 flex flex-wrap gap-1.5">
              {Object.entries(dash.SALES.leadsByStatus as Record<string, number>).map(([s, n]) => (
                <span key={s} className="text-xs bg-white border border-gray-200 rounded-full px-2.5 py-1">{s}: <b>{n}</b></span>
              ))}
            </div>
          )}
        </section>
      ))}

      {meta?.user.admin && <AccountsPanel admin />}

      <TrainingVideos />

      <section className="bg-white rounded-lg border border-gray-100 p-3 space-y-2">
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold text-empire-navy">Invite people to the app</h2>
          <a href="/get-app" target="_blank" rel="noreferrer" className="text-xs underline text-empire-gold-dark">Open page</a>
        </div>
        <p className="text-[11px] text-gray-500">Sends the Get the app page. Their login comes separately from Portals, Logins.</p>
        <ShareButtons text={appInviteText()} subject="Get the Empire International Limited app" compact />
      </section>

      <Link href="/staff/simulator/" className="flex items-center justify-between bg-empire-navy text-white rounded-lg px-4 py-3">
        <span className="flex items-center gap-2 text-sm"><Calculator size={18} className="text-empire-gold" /> Tools: solar energy audit and loan simulator</span>
        <ChevronRight size={16} className="text-gray-300" />
      </Link>

      {meta && (
        <section>
          <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">
            {meta.user.admin ? 'Quick entry' : 'Your tabs'}
          </h2>
          <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
            {(meta.user.admin
              ? ['Leads', 'Sales', 'Payments', 'Work_Orders', 'Expenses', 'Inventory', 'Payroll', 'Compliance_Register']
              : myTabs(meta, 'edit')
            ).filter((n) => sheetsByName.has(n) && !INLINE_LINE_SHEETS.includes(n)).map((n) => (
              <Link key={n} href={`/staff/sheet/?s=${n}`} className="flex items-center justify-between px-4 py-3">
                <span className="text-sm text-empire-navy">{sheetsByName.get(n)!.title}</span>
                <ChevronRight size={16} className="text-gray-400" />
              </Link>
            ))}
          </div>
          <p className="text-xs text-gray-500 mt-2 flex items-center gap-1">
            <Download size={12} /> Each tab can be downloaded for Excel from its page.
          </p>
        </section>
      )}
    </div>
  )
}
