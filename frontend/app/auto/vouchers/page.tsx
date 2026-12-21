'use client'
import { FileOutput } from 'lucide-react'
import DocList from '@/components/auto/DocList'

/** Payment vouchers for money paid out: to suppliers (PS-) and to fleet clients (PC-) and on fleet clients' behalf (PB-). One per payment, made automatically. */
export default function AutoVouchersPage() {
  return (
    <DocList title="Payment vouchers" doc="auto_voucher" icon={FileOutput}
      hint="One for each payment made, made automatically. Add payments in Supplier payments or Payments to clients."
      empty="No payments made yet."
      sources={[
        { sheet: 'Auto_Supplier_Payments', idKey: 'voucher_no', kind: 'Supplier', who: (r) => r.supplier_name, date: (r) => r.payment_date,
          amount: (r) => r.amount, detail: (r) => r.what_for || r.car_id },
        { sheet: 'Auto_Client_Payments', idKey: 'voucher_no', kind: 'Fleet client', who: (r) => r.client_owner, date: (r) => r.date_paid,
          amount: (r) => r.amount_paid_to_client, detail: (r) => r.fleet_car_id },
        { sheet: 'Auto_Client_Loans', idKey: 'loan_no', kind: "Paid on client's behalf", who: (r) => r.client, date: (r) => r.date_given,
          amount: (r) => r.amount, detail: (r) => [r.purpose, r.fleet_car_id].filter(Boolean).join(' · ') },
      ]} />
  )
}
