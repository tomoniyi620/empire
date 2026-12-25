'use client'
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Wallet } from 'lucide-react'
import api from '@/lib/api'
import { fmtDate, fmtMoney } from '@/lib/ops'

type Slip = Record<string, any>

/** My account: my own payslips (both businesses), newest first; open one to see the breakdown. */
export default function MyPayslips() {
  const { data, isLoading } = useQuery({ queryKey: ['my-payslips'], queryFn: () => api.get<{ name: string; payslips: Slip[] }>('/account/payslips').then((r) => r.data) })
  const [open, setOpen] = useState('')
  const slips = data?.payslips || []
  const month = (v: any) => v ? new Date(String(v).slice(0, 10)).toLocaleDateString('en-GB', { month: 'long', year: 'numeric' }) : ''
  const row = (l: string, v: any, minus = false) => (Number(v) ? <div className="flex justify-between"><span className="text-gray-600">{l}</span><span>{minus ? '−' : ''}{fmtMoney(v)}</span></div> : null)
  return (
    <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
      <h2 className="font-semibold text-empire-navy flex items-center gap-1.5"><Wallet size={16} /> My payslips</h2>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {!isLoading && !data?.name && <p className="text-sm text-gray-500">Your full name is not on your login yet, so your payslips cannot be found. Ask an admin to add it.</p>}
      {!isLoading && data?.name && !slips.length && <p className="text-sm text-gray-500">No payslip for {data.name} yet.</p>}
      <ul className="divide-y divide-gray-100">
        {slips.map((s) => (
          <li key={s.payslip_no + s.business} className="py-2 text-sm">
            <button onClick={() => setOpen(open === s.payslip_no ? '' : s.payslip_no)} className="w-full flex items-center justify-between gap-2 text-left">
              <span><span className="text-empire-navy font-medium">{month(s.pay_month_any_date_in_month)}</span>
                <span className="block text-[11px] text-gray-500">{s.payslip_no} · {s.business} · {s.status || 'Not paid'}{s.date_paid ? `, paid ${fmtDate(s.date_paid)}` : ''}</span></span>
              <span className="font-semibold text-empire-navy">{fmtMoney(s.net_pay)}</span>
            </button>
            {open === s.payslip_no && (
              <div className="mt-2 rounded bg-gray-50 p-3 text-xs space-y-1">
                {row('Basic salary', s.basic_salary_used)}
                {row('Allowances', s.allowances)}
                {row('Overtime', s.overtime)}
                {row(`Bonus${s.bonus_reason ? ` (${s.bonus_reason})` : ''}`, s.bonus)}
                <div className="flex justify-between font-medium border-t pt-1"><span>Gross pay</span><span>{fmtMoney(s.gross_pay)}</span></div>
                {row('PAYE tax', s.paye_tax, true)}
                {row('Pension (your part)', s.employee_pension, true)}
                {row('Other deductions', s.other_deductions, true)}
                <div className="flex justify-between font-semibold border-t pt-1 text-empire-navy"><span>Net pay</span><span>{fmtMoney(s.net_pay)}</span></div>
                {s.payment_method && <p className="text-gray-500">Paid by {s.payment_method}</p>}
              </div>
            )}
          </li>
        ))}
      </ul>
    </section>
  )
}
