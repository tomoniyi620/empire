'use client'
import Greetings from '@/components/Greetings'
import { useMemo } from 'react'
import { useQuery } from '@tanstack/react-query'
import TabLauncher, { type App, type Group } from '@/components/ops/TabLauncher'
import { INLINE_LINE_SHEETS } from '../sheet/LinesEditor'
import { getDashboard, getMeta, DEPT_ORDER, isAccounts, myDepts, myTabs, type OpsSheet } from '@/lib/ops'

/** The two businesses keep their own payroll and staff tabs with the same titles: say which is which. */
const TITLES: Record<string, string> = {
  Payroll: 'Payroll · Green Energy', Auto_Payroll: 'Payroll · Automobile',
  Employees: 'Employees · Green Energy', Auto_Employees: 'Employees · Automobile',
}

/** Things that need attention, from the dashboard: shown as a red badge on the tab. */
const BADGES: Record<string, [string, string, string]> = {
  Leads: ['SALES', 'followUpsDue', 'follow-ups due'], Invoices: ['FINANCE', 'invoicesOverdue', 'overdue'], PDC_Register: ['FINANCE', 'chequeAlerts', 'cheques due'],
  Maintenance: ['OPERATIONS', 'maintenanceAlerts', 'visits due'], Warranty_Claims: ['OPERATIONS', 'openWarrantyClaims', 'open claims'],
  Inventory: ['OPERATIONS', 'duplicateSerials', 'duplicate serials'],
}

/** Tabs used to look things up, not day-to-day sales work: listed under Reference. */
const REFERENCE = ['Competitor_Prices']

export default function TabsPage() {
  const { data: meta, isLoading } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const { data: dash } = useQuery({ queryKey: ['ops-dashboard'], queryFn: getDashboard, staleTime: 60_000 })

  const groups = useMemo<Group[]>(() => {
    if (!meta) return []
    const byName = new Map<string, OpsSheet>(meta.sheets.map((s): [string, OpsSheet] => [s.name, s]))
    const raw: { label: string; names: string[] }[] = meta.user.admin
      ? DEPT_ORDER.map((d) => ({ label: meta.departments[d].label, names: meta.departments[d].edit.filter((n) => !['Lessons_Learnt', ...REFERENCE].includes(n)) }))
          .concat([
            { label: 'Learning from what went wrong', names: ['Lessons_Learnt'] },
            { label: 'Buying from suppliers (admins only)', names: ['RFQs'] },
            { label: 'Payroll and company (admins only)', names: ['Payroll', 'Employees', 'Loans', 'Loan_Payments'] },
            { label: 'Reference', names: ['Items', 'Package_BOM', 'Employees', ...REFERENCE] },
          ])
      : isAccounts(meta)
      ? [
          { label: 'Company accounts (you can add and change)', names: myTabs(meta, 'edit').filter((n) => byName.get(n)?.book === 'company') },
          { label: 'Payroll', names: ['Payroll', 'Auto_Payroll', 'Employees', 'Auto_Employees'] },
          { label: 'Green Energy (view only)', names: myTabs(meta, 'view').filter((n) => !byName.get(n)?.book && !byName.get(n)?.canEdit && !['Payroll', 'Employees'].includes(n)) },
          { label: 'Automobile (view only)', names: myTabs(meta, 'view').filter((n) => byName.get(n)?.book === 'auto' && !['Auto_Payroll', 'Auto_Employees'].includes(n)) },
          { label: 'Your other tabs', names: myTabs(meta, 'edit').filter((n) => !byName.get(n)?.book && !['Payroll'].includes(n)) },
        ]
      : [
          { label: 'You can add and change', names: myTabs(meta, 'edit').filter((n) => !REFERENCE.includes(n)) },
          { label: 'View only (from other departments)', names: myTabs(meta, 'view').filter((n) => !myTabs(meta, 'edit').includes(n) && !REFERENCE.includes(n)) },
          { label: 'Reference', names: myTabs(meta, 'view').filter((n) => REFERENCE.includes(n)) },
        ]

    const badge = (name: string) => {
      const b = BADGES[name]
      const v = b && dash ? Number(dash[b[0]]?.[b[1]] || 0) : 0
      return v > 0 ? v : undefined
    }
    const tab = (name: string): App => {
      const t = byName.get(name)!
      const n = badge(name)
      return { key: name, href: name === 'Items' ? '/staff/items/' : `/staff/sheet/?s=${name}`, title: name === 'Items' ? 'Items and prices' : TITLES[name] || t.title,
        view: !t.canEdit, badge: n, note: n ? `${n} ${BADGES[name][2]}` : !t.canEdit ? 'View only' : undefined }
    }
    const out: Group[] = raw.map((g) => {
      const names = g.names.filter((n) => byName.has(n) && !INLINE_LINE_SHEETS.includes(n))
      // in Sales, site assessments sit right after the Custom quote builder (an assessment comes before a custom quote)
      const saWithQuotes = names.includes('Site_Assessments') && names.includes('Quotations') && !!byName.get('Quotations')?.canEdit
      // built only where Site Assessments is in the list (Finance, Legal and Accounts do not have it)
      const assessments = (): App[] => [tab('Site_Assessments'), { key: 'assessments', href: '/staff/assessment/', title: 'Site assessments (on site)' }]
      const apps = names.flatMap((n): App[] => {
        const s = byName.get(n)!
        if (n === 'Site_Assessments') return saWithQuotes ? [] : assessments()
        if (n === 'Quotations' && s.canEdit) return [tab(n), { key: 'quote-builder', href: '/staff/quote-builder/', title: 'Custom quote builder' }, ...(saWithQuotes ? assessments() : [])]
        if (n === 'Work_Orders' && (meta.user.admin || myDepts(meta).includes('OPERATIONS'))) return [tab(n), { key: 'qaqc', href: '/staff/qaqc/', title: 'QA/QC checklist' }, { key: 'site-photos', href: '/staff/site-photos/', title: 'Before and after photos' }]
        if (n === (byName.has('Auto_Payroll') && isAccounts(meta) && !meta.user.admin ? 'Auto_Payroll' : 'Payroll'))
          return [tab(n), { key: 'payroll-report', href: '/staff/report/?r=payroll', title: 'Payroll report' }]
        if (n === 'Technicians' && (meta.user.admin || byName.has('Technician_Bonuses'))) return [tab(n), { key: 'technician-bonus', href: '/staff/technician-bonus/', title: 'Technician performance and bonuses' }]
        if (n === 'Lessons_Learnt') return [tab(n), { key: 'report-lessons_learnt', href: '/staff/report/?r=lessons_learnt', title: 'Lessons learnt report' }]
        if (n === 'Payments') return [tab(n), { key: 'receipts', href: '/staff/receipts/', title: 'Receipts' }, { key: 'payment-documents', href: '/staff/payment-documents/', title: 'Payment documents' }]
        return [tab(n)]
      })
      return { label: g.label, apps }
    }).filter((g) => g.apps.length > 0)
    // everyone: expense claims; Accounts: the audit trail; no Payments tab: uploading payment documents
    const more: App[] = [{ key: 'talk', href: '/staff/talk/', title: 'Walkie-talkie' }, { key: 'claims', href: '/staff/claims/', title: 'Expense claims' }]
    if (byName.has('Referral_Payments')) more.push({ key: 'marketer-payouts', href: '/staff/marketer-payouts/', title: 'Marketers owed money (pay with proof)' })
    if (!meta.user.admin && myDepts(meta).includes('SALES') && !myDepts(meta).includes('OPERATIONS'))
      more.push({ key: 'site-photos', href: '/staff/site-photos/', title: 'Before and after photos' })
    if (meta.user.admin || byName.has('Technician_Bonuses')) more.push({ key: 'technician-bonus', href: '/staff/technician-bonus/', title: 'Technician performance and bonuses' })
    if (meta.user.admin || myDepts(meta).some((d) => ['SALES', 'AUTO_SALES', 'AUTOMOBILE'].includes(d)))
      more.push({ key: 'marketing-materials', href: '/staff/marketing/', title: 'Marketing materials (for marketers)' })
    if (isAccounts(meta)) more.push({ key: 'audit', href: '/staff/audit/', title: 'Audit trail' })
    if (isAccounts(meta) || myDepts(meta).includes('FINANCE')) more.push({ key: 'bank-charges', href: '/staff/bank-charges/', title: 'Bank charges and statements' })
    if (!byName.has('Payments')) more.push({ key: 'payment-documents', href: '/staff/payment-documents/', title: 'Payment documents' })
    out.push({ label: 'More', apps: more })
    return out
  }, [meta, dash])

  if (isLoading || !meta) return <p className="text-sm text-gray-500">Loading…</p>
  if (meta.sheets.length === 0) {
    return (
      <div className="bg-white rounded-lg border p-4 text-sm text-gray-600">
        Your account has no department yet. Ask a Super Admin to set your department under Admin → Users.
      </div>
    )
  }

  const name = ((meta.user.username || '').split(/[._\s@]/)[0] || '').replace(/^./, (c) => c.toUpperCase())
  return <div className="space-y-4"><Greetings /><TabLauncher groups={groups} name={name} /></div>
}
