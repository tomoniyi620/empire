'use client'
import { Receipt } from 'lucide-react'
import DocList from '@/components/auto/DocList'

/** Receipts for money received: car buyers (RB-) and fleet vendors (RF-) and fleet clients repaying payments made on their behalf (PBR-). One per payment, made automatically. */
export default function AutoReceiptsPage() {
  return (
    <DocList title="Receipts" doc="auto_receipt" icon={Receipt}
      hint="One for each payment received, made automatically. Add payments in Buyer payments or Payments from vendors."
      empty="No payments received yet."
      sources={[
        { sheet: 'Auto_Buyer_Payments', idKey: 'receipt_no', kind: 'Car buyer', who: (r) => r.buyer_name, date: (r) => r.payment_date,
          amount: (r) => r.amount_received, detail: (r) => r.car_id },
        { sheet: 'Auto_Vendor_Payments', idKey: 'receipt_no', kind: 'Fleet vendor', who: (r) => r.vendor_operator, date: (r) => r.date_received,
          amount: (r) => r.amount_received, detail: (r) => r.fleet_car_id },
        { sheet: 'Auto_Client_Loan_Repayments', idKey: 'repayment_no', kind: 'Fleet client repayment', who: (r) => r.client, date: (r) => r.date_paid,
          amount: (r) => r.amount, detail: (r) => r.loan_no },
      ]} />
  )
}
