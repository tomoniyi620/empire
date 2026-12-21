'use client'
import { useQuery } from '@tanstack/react-query'
import TabLauncher from '@/components/ops/TabLauncher'
import { getMeta, getReports } from '@/lib/ops'

/** Automobile reports: Dashboard, Profitability, VAT and the Loan schedule, in the look picked on Tabs. */
export default function AutoReportsPage() {
  const { data: reports, isLoading, isError } = useQuery({ queryKey: ['ops-reports'], queryFn: getReports })
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  if (isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (isError || !reports) return <p className="text-sm text-red-600">Could not load reports. Check your connection and try again.</p>
  const list = reports.filter((r) => r.id.startsWith('auto_'))
  const name = ((meta?.user.username || '').split(/[._\s@]/)[0] || '').replace(/^./, (c) => c.toUpperCase())

  return (
    <div className="space-y-3">
      <p className="text-xs text-gray-500">
        Worked out live from the Automobile tabs, the same way as the report tabs in the Empire Auto workbook.
      </p>
      <TabLauncher id="auto-reports" noun="report" name={name} compact
        groups={[{ label: 'Automobile reports', apps: list.map((r) => ({ key: `report-${r.id}`, href: `/auto/report/?r=${r.id}`, title: r.title })) }]} />
    </div>
  )
}
