'use client'
import Greetings from '@/components/Greetings'
import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'
import TabLauncher, { type App, type Group } from '@/components/ops/TabLauncher'
import { getMeta, type OpsSheet } from '@/lib/ops'

const AUTO_GROUPS: { label: string; names: string[] }[] = [
  { label: 'Car trading', names: ['Auto_Leads', 'Auto_Customers', 'Auto_Vehicles', 'Auto_Sales', 'Auto_Buyer_Payments', 'Auto_Expenses', 'Auto_Suppliers', 'Auto_Supplier_Payments'] },
  { label: 'Quotes, invoices, receipts and vouchers', names: ['Auto_Quotations', 'Auto_Invoices'] },
  { label: 'Fleet management', names: ['Auto_Vendors', 'Auto_Clients', 'Auto_Fleet_Cars', 'Auto_Odometer', 'Auto_Vendor_Payments', 'Auto_Client_Payments',
    'Auto_Client_Loans', 'Auto_Client_Loan_Repayments'] },
  { label: 'Marketers', names: ['Auto_Marketers', 'Auto_Marketer_Referrals', 'Auto_Marketer_Payments'] },
  { label: 'Staff', names: ['Auto_Employees', 'Auto_Payroll'] },
  { label: 'Loans', names: ['Auto_Loans', 'Auto_Repayments'] },
]

/** The tabs of the Empire Auto workbook, in the look each person picks (Tiles, Cards or Launcher). */
export default function AutoTabsPage() {
  const { data: meta, isLoading } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })

  const groups = useMemo<Group[]>(() => {
    if (!meta) return []
    const byName = new Map<string, OpsSheet>(meta.sheets.map((s): [string, OpsSheet] => [s.name, s]))
    const out: Group[] = AUTO_GROUPS.map((g) => {
      const apps: App[] = g.names.filter((n) => byName.has(n)).map((n) => {
        const s = byName.get(n)!
        return { key: n, href: `/auto/sheet/?s=${n}`, title: s.title, view: !s.canEdit, note: s.canEdit ? undefined : 'View only' }
      })
      if (!apps.length) return { label: g.label, apps }
      if (g.label === 'Staff' && byName.has('Auto_Payroll')) apps.push({ key: 'payroll-report', href: '/auto/report/?r=payroll', title: 'Payroll report' })
      if (g.label.startsWith('Quotes')) apps.push(
        { key: 'receipts', href: '/auto/receipts/', title: 'Receipts', note: 'Money received' },
        { key: 'vouchers', href: '/auto/vouchers/', title: 'Payment vouchers', note: 'Money paid out' },
        { key: 'payment-documents', href: '/auto/payment-documents/', title: 'Payment documents', note: 'Uploaded receipts' })
      if (g.label === 'Fleet management') apps.push({ key: 'statements', href: '/auto/statements/', title: 'Client statements', note: 'Monthly' })
      if (g.label === 'Loans') apps.push({ key: 'loan-schedule', href: '/auto/loans/', title: 'Loan schedule' })
      return { label: g.label, apps }
    }).filter((g) => g.apps.length > 0)
    out.push({ label: 'More', apps: [{ key: 'claims', href: '/auto/claims/', title: 'Expense claims', note: 'Get paid back for receipts' }] })
    return out
  }, [meta])

  if (isLoading || !meta) return <p className="text-sm text-gray-500">Loading…</p>
  const name = ((meta.user.username || '').split(/[._\s@]/)[0] || '').replace(/^./, (c) => c.toUpperCase())
  return (
    <div className="space-y-3">
      <Greetings />
      <TabLauncher groups={groups} name={name} />
      <p className="text-xs text-gray-500">Grey fields in each form are worked out for you, as in the workbook.</p>
    </div>
  )
}
