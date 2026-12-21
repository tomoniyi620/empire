'use client'
import { useQuery } from '@tanstack/react-query'
import TabLauncher, { type Group } from '@/components/ops/TabLauncher'
import { getMeta, getReports, isAccounts, type ReportInfo } from '@/lib/ops'

/** Workbook report tabs this user can open (Receivables, VAT, Profitability, ...), in the look picked on Tabs. */
export default function ReportsPage() {
  const { data: reports, isLoading, isError } = useQuery({ queryKey: ['ops-reports'], queryFn: getReports })
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  if (isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (isError || !reports) return <p className="text-sm text-red-600">Could not load reports. Check your connection and try again.</p>

  if (reports.length === 0) {
    return (
      <div className="bg-white rounded-lg border p-4 text-sm text-gray-600">
        There are no reports for your department. Finance sees Receivables, Past due loans, the Repayment schedule and VAT;
        Profitability and the revenue reports are for admins.
      </div>
    )
  }

  // Automobile reports live in the Automobile app (/auto/); Accounts and Audit (both businesses) sees them here too
  const accountsStaff = !!meta && !meta.user.admin && isAccounts(meta)
  const groups = reports.filter((r) => accountsStaff || !r.id.startsWith('auto_')).reduce<Record<string, ReportInfo[]>>((acc, r) => {
    ;(acc[r.group] ||= []).push(r)
    return acc
  }, {})

  const launcher: Group[] = [
    ...(meta?.sheets.some((s) => s.name === 'Items') ? [{ label: 'Prices', apps: [{ key: 'Items', href: '/staff/items/', title: 'Items and prices' }] }] : []),
    ...Object.entries(groups).map(([label, list]) => ({
      label, apps: list.map((r) => ({ key: `report-${r.id}`, href: `/staff/report/?r=${r.id}`, title: r.title })),
    })),
  ]
  const name = ((meta?.user.username || '').split(/[._\s@]/)[0] || '').replace(/^./, (c) => c.toUpperCase())

  return (
    <div className="space-y-3">
      <p className="text-xs text-gray-500">
        Worked out live from the tabs, the same way as the report tabs in the operations workbook. Nothing to type here.
      </p>
      <TabLauncher groups={launcher} name={name} id="reports" noun="report" compact />
    </div>
  )
}
